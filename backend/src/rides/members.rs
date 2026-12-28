use super::check_bike;
use super::view::{self, Ride, Summary};
use crate::app::AppState;
use crate::auth::access::CurrentUser;
use crate::error::{ApiError, JsonBody, PathPart};
use crate::profile;
use axum::Json;
use axum::extract::State;
use axum::http::StatusCode;
use serde::Deserialize;
use sqlx::PgConnection;
use uuid::Uuid;

#[derive(Deserialize)]
pub struct Join {
    bike_id: Option<Uuid>,
}

/// `GET /invites/{code}`: what someone sees after opening a link, before they join.
pub async fn show_invite(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart(code): PathPart<String>,
) -> Result<Json<Summary>, ApiError> {
    let summary = view::load_by_invite(&state.database, &code, user.user_id).await?;
    Ok(Json(summary))
}

/// `POST /invites/{code}/join`: joins at once, without the host's approval.
/// Joining a second time changes nothing.
pub async fn join_by_invite(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart(code): PathPart<String>,
    JsonBody(join): JsonBody<Join>,
) -> Result<Json<Ride>, ApiError> {
    let mut transaction = state.database.begin().await?;
    profile::require_adult(&mut transaction, user.user_id).await?;
    check_bike(&mut transaction, user.user_id, join.bike_id).await?;

    // The lock makes people who join at the same moment take turns, so the last
    // place can't be given away twice.
    let ride: Option<(Uuid, String, i32)> = sqlx::query_as(
        "SELECT id, status, max_riders FROM rides WHERE invite_code = $1 FOR UPDATE",
    )
    .bind(code)
    .fetch_optional(&mut *transaction)
    .await?;
    let (ride_id, ride_status, max_riders) = ride.ok_or(ApiError::NotFound)?;

    let my_status: Option<String> =
        sqlx::query_scalar("SELECT status FROM ride_members WHERE ride_id = $1 AND user_id = $2")
            .bind(ride_id)
            .bind(user.user_id)
            .fetch_optional(&mut *transaction)
            .await?;

    match my_status.as_deref() {
        Some("approved") => {}
        // The host said no to this person, and a link must not get around that.
        Some("declined" | "removed") => return Err(ApiError::CannotJoin),
        _ => {
            if ride_status != "scheduled" && ride_status != "live" {
                return Err(ApiError::WrongRideState);
            }
            if count(&mut transaction, ride_id).await? >= i64::from(max_riders) {
                return Err(ApiError::RideFull);
            }
            sqlx::query(
                "INSERT INTO ride_members (ride_id, user_id, bike_id, status, joined_at)
                 VALUES ($1, $2, $3, 'approved', now())
                 ON CONFLICT (ride_id, user_id) DO UPDATE SET
                     bike_id = excluded.bike_id, status = 'approved', joined_at = now()",
            )
            .bind(ride_id)
            .bind(user.user_id)
            .bind(join.bike_id)
            .execute(&mut *transaction)
            .await?;
        }
    }
    transaction.commit().await?;

    let ride = view::load(&state.database, ride_id, user.user_id).await?;
    Ok(Json(ride))
}

/// `POST /rides/{id}/leave`: also takes back a request to join.
pub async fn leave(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart(ride_id): PathPart<Uuid>,
) -> Result<StatusCode, ApiError> {
    let mut transaction = state.database.begin().await?;
    let row: Option<(String, String)> = sqlx::query_as(
        "SELECT r.status, m.role FROM rides r JOIN ride_members m ON m.ride_id = r.id
         WHERE r.id = $1 AND m.user_id = $2 AND m.status IN ('requested', 'approved')
         FOR UPDATE",
    )
    .bind(ride_id)
    .bind(user.user_id)
    .fetch_optional(&mut *transaction)
    .await?;
    let (ride_status, role) = row.ok_or(ApiError::NotFound)?;

    if role == "host" {
        return Err(ApiError::HostCannotLeave);
    }
    if ride_status != "scheduled" && ride_status != "live" {
        return Err(ApiError::WrongRideState);
    }
    sqlx::query(
        "UPDATE ride_members SET status = 'left', role = 'rider'
         WHERE ride_id = $1 AND user_id = $2",
    )
    .bind(ride_id)
    .bind(user.user_id)
    .execute(&mut *transaction)
    .await?;
    transaction.commit().await?;
    Ok(StatusCode::NO_CONTENT)
}

/// How many riders are in, including the host.
pub async fn count(connection: &mut PgConnection, ride_id: Uuid) -> sqlx::Result<i64> {
    sqlx::query_scalar(
        "SELECT count(*) FROM ride_members WHERE ride_id = $1 AND status = 'approved'",
    )
    .bind(ride_id)
    .fetch_one(connection)
    .await
}

/// Ten random characters, without ones that look alike, such as 0 and O.
/// There are far too many combinations to guess one.
pub fn new_invite_code() -> String {
    const LETTERS: &[u8] = b"23456789ABCDEFGHJKLMNPQRSTUVWXYZ";
    (0..10)
        .map(|_| char::from(LETTERS[rand::random_range(0..LETTERS.len())]))
        .collect()
}
