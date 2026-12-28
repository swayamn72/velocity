//! A ride moves in one direction: scheduled, then live, then ended.
//! A scheduled ride can also be cancelled.

use super::view::{self, Ride};
use crate::app::AppState;
use crate::auth::access::CurrentUser;
use crate::error::{ApiError, PathPart};
use axum::Json;
use axum::extract::State;
use sqlx::{PgConnection, PgPool};
use uuid::Uuid;

/// `POST /rides/{id}/start`
pub async fn start(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart(ride_id): PathPart<Uuid>,
) -> Result<Json<Ride>, ApiError> {
    change(&state.database, ride_id, user.user_id, "scheduled", "live").await
}

/// `POST /rides/{id}/end`
pub async fn end(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart(ride_id): PathPart<Uuid>,
) -> Result<Json<Ride>, ApiError> {
    change(&state.database, ride_id, user.user_id, "live", "ended").await
}

/// `POST /rides/{id}/cancel`
pub async fn cancel(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart(ride_id): PathPart<Uuid>,
) -> Result<Json<Ride>, ApiError> {
    change(
        &state.database,
        ride_id,
        user.user_id,
        "scheduled",
        "cancelled",
    )
    .await
}

/// Asking for a status the ride already has is fine. A phone with bad signal may ask
/// twice, because it never got the first reply.
async fn change(
    database: &PgPool,
    ride_id: Uuid,
    user_id: Uuid,
    from: &str,
    to: &str,
) -> Result<Json<Ride>, ApiError> {
    let mut transaction = database.begin().await?;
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
    Ok(Json(view::load(database, ride_id, user_id).await?))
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
pub async fn close_old_rides(database: &PgPool) -> sqlx::Result<()> {
    sqlx::query(
        "UPDATE rides SET status = 'ended', ended_at = now()
         WHERE status = 'live' AND started_at <= now() - interval '12 hours'",
    )
    .execute(database)
    .await?;
    sqlx::query(
        "UPDATE rides SET status = 'cancelled'
         WHERE status = 'scheduled' AND starts_at <= now() - interval '12 hours'",
    )
    .execute(database)
    .await?;
    Ok(())
}

/// Part of deleting an account: closes the rides this person hosts and takes them out
/// of the others. Past rides stay as they were, without the locations of help signals.
pub async fn leave_everything(connection: &mut PgConnection, user_id: Uuid) -> sqlx::Result<()> {
    for sql in [
        "UPDATE rides SET status = 'cancelled' WHERE host_id = $1 AND status = 'scheduled'",
        "UPDATE rides SET status = 'ended', ended_at = now()
         WHERE host_id = $1 AND status = 'live'",
        "UPDATE ride_members m SET status = 'left', role = 'rider' FROM rides r
         WHERE r.id = m.ride_id AND m.user_id = $1 AND m.role <> 'host'
           AND m.status IN ('requested', 'approved') AND r.status IN ('scheduled', 'live')",
        "UPDATE ride_signals SET location = NULL WHERE user_id = $1",
    ] {
        sqlx::query(sql)
            .bind(user_id)
            .execute(&mut *connection)
            .await?;
    }
    Ok(())
}
