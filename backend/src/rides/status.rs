//! A ride moves in one direction: scheduled, then live, then ended.
//! A scheduled ride can also be cancelled.

use super::view::{self, Ride};
use crate::app::AppState;
use crate::auth::access::CurrentUser;
use crate::error::{ApiError, PathPart};
use crate::live::Live;
use crate::push::{Kind, Notification, Opens, To};
use axum::Json;
use axum::extract::State;
use sqlx::PgConnection;
use uuid::Uuid;

/// `POST /rides/{id}/start`
pub async fn start(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart(ride_id): PathPart<Uuid>,
) -> Result<Json<Ride>, ApiError> {
    change(&state, ride_id, user.user_id, "scheduled", "live").await
}

/// `POST /rides/{id}/end`
pub async fn end(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart(ride_id): PathPart<Uuid>,
) -> Result<Json<Ride>, ApiError> {
    change(&state, ride_id, user.user_id, "live", "ended").await
}

/// `POST /rides/{id}/cancel`
pub async fn cancel(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart(ride_id): PathPart<Uuid>,
) -> Result<Json<Ride>, ApiError> {
    change(&state, ride_id, user.user_id, "scheduled", "cancelled").await
}

/// Asking for a status the ride already has is fine. A phone with bad signal may ask
/// twice, because it never got the first reply.
async fn change(
    state: &AppState,
    ride_id: Uuid,
    user_id: Uuid,
    from: &str,
    to: &str,
) -> Result<Json<Ride>, ApiError> {
    let mut transaction = state.database.begin().await?;
    let (status, _) = lock_as_host(&mut transaction, ride_id, user_id).await?;
    if status != to {
        if status != from {
            return Err(ApiError::WrongRideState);
        }
        sqlx::query(
            "UPDATE rides SET status = $2,
                 started_at = CASE WHEN $2 = 'live' THEN now() ELSE started_at END,
                 ended_at = CASE WHEN $2 = 'ended' THEN now() ELSE ended_at END
             WHERE id = $1",
        )
        .bind(ride_id)
        .bind(to)
        .execute(&mut *transaction)
        .await?;
    }
    transaction.commit().await?;
    if to == "ended" {
        state.live.end(ride_id);
    }
    let ride = view::load(&state.database, ride_id, user_id).await?;
    let news = match to {
        "live" => Some("The ride has started"),
        "cancelled" => Some("The ride is cancelled"),
        _ => None,
    };
    if let Some(news) = news.filter(|_| status != to) {
        let notification = Notification {
            opens: Opens::Ride(ride_id),
            kind: Kind::RideNews,
            title: news.to_owned(),
            body: ride.title().to_owned(),
            id: Uuid::new_v4(),
        };
        let to = To::Group {
            ride_id,
            except: user_id,
        };
        state.push.send(&state.database, to, notification);
    }
    Ok(Json(ride))
}

/// Returns the ride's status and its limit of riders, and makes other changes to the ride wait until the
/// transaction ends. For anyone but the host, the ride is "not found".
pub async fn lock_as_host(
    connection: &mut PgConnection,
    ride_id: Uuid,
    user_id: Uuid,
) -> Result<(String, i32), ApiError> {
    sqlx::query_as("SELECT status, max_riders FROM rides WHERE id = $1 AND host_id = $2 FOR UPDATE")
        .bind(ride_id)
        .bind(user_id)
        .fetch_optional(connection)
        .await?
        .ok_or(ApiError::NotFound)
}

/// Ends rides the host forgot about, so location sharing always stops, and cancels
/// rides that never started.
pub async fn close_old_rides(state: &AppState) -> sqlx::Result<()> {
    let ended: Vec<Uuid> = sqlx::query_scalar(
        "UPDATE rides SET status = 'ended', ended_at = now()
         WHERE status = 'live' AND started_at <= now() - interval '12 hours'
         RETURNING id",
    )
    .fetch_all(&state.database)
    .await?;
    for ride_id in ended {
        state.live.end(ride_id);
    }
    sqlx::query(
        "UPDATE rides SET status = 'cancelled'
         WHERE status = 'scheduled' AND starts_at <= now() - interval '12 hours'",
    )
    .execute(&state.database)
    .await?;
    Ok(())
}

/// The rides that changed when someone deleted their account. The live map has to be
/// told, but only after the transaction is committed.
pub struct LeftRides {
    ended: Vec<Uuid>,
    left: Vec<Uuid>,
}

impl LeftRides {
    pub fn tell(self, live: &Live, user_id: Uuid) {
        for ride_id in self.ended {
            live.end(ride_id);
        }
        for ride_id in self.left {
            live.remove(ride_id, user_id);
        }
    }
}

/// Part of deleting an account: closes the rides this person hosts and takes them out
/// of the others. Past rides stay as they were, without the locations of help signals.
pub async fn leave_everything(
    connection: &mut PgConnection,
    user_id: Uuid,
) -> sqlx::Result<LeftRides> {
    for sql in [
        "UPDATE rides SET status = 'cancelled' WHERE host_id = $1 AND status = 'scheduled'",
        "UPDATE ride_signals SET location = NULL WHERE user_id = $1",
        "UPDATE ride_members SET answers = NULL WHERE answers IS NOT NULL
             AND (user_id = $1 OR ride_id IN (SELECT id FROM rides WHERE host_id = $1))",
    ] {
        sqlx::query(sql)
            .bind(user_id)
            .execute(&mut *connection)
            .await?;
    }
    let ended = sqlx::query_scalar(
        "UPDATE rides SET status = 'ended', ended_at = now()
         WHERE host_id = $1 AND status = 'live' RETURNING id",
    )
    .bind(user_id)
    .fetch_all(&mut *connection)
    .await?;
    let left = sqlx::query_scalar(
        "UPDATE ride_members m SET status = 'left', role = 'rider' FROM rides r
         WHERE r.id = m.ride_id AND m.user_id = $1 AND m.role <> 'host'
           AND m.status IN ('requested', 'approved') AND r.status IN ('scheduled', 'live')
         RETURNING m.ride_id",
    )
    .bind(user_id)
    .fetch_all(connection)
    .await?;
    Ok(LeftRides { ended, left })
}
