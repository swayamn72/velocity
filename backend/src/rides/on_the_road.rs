//! What riders do during a ride, apart from the live map: a point to regroup, and the
//! distance each of them rode.

use super::Place;
use super::view::{self, Ride};
use crate::app::AppState;
use crate::auth::access::CurrentUser;
use crate::error::{ApiError, JsonBody, PathPart};
use axum::Json;
use axum::extract::State;
use axum::http::StatusCode;
use serde::Deserialize;
use uuid::Uuid;

/// A ride ends after 12 hours at the latest, so nobody gets further than this.
const MAX_DISTANCE_M: i32 = 2_000_000;

#[derive(Deserialize)]
pub struct Distance {
    distance_m: i32,
}

/// `PUT /rides/{id}/regroup`: the host or lead picks where the group meets.
pub async fn set_regroup(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart(ride_id): PathPart<Uuid>,
    JsonBody(place): JsonBody<Place>,
) -> Result<Json<Ride>, ApiError> {
    change_regroup(&state, ride_id, user.user_id, Some(place.check()?)).await
}

/// `DELETE /rides/{id}/regroup`
pub async fn clear_regroup(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart(ride_id): PathPart<Uuid>,
) -> Result<Json<Ride>, ApiError> {
    change_regroup(&state, ride_id, user.user_id, None).await
}

async fn change_regroup(
    state: &AppState,
    ride_id: Uuid,
    user_id: Uuid,
    place: Option<Place>,
) -> Result<Json<Ride>, ApiError> {
    let status: Option<String> = sqlx::query_scalar(
        "SELECT r.status FROM rides r JOIN ride_members m ON m.ride_id = r.id
         WHERE r.id = $1 AND m.user_id = $2 AND m.status = 'approved'
           AND m.role IN ('host', 'lead')",
    )
    .bind(ride_id)
    .bind(user_id)
    .fetch_optional(&state.database)
    .await?;
    status.ok_or(ApiError::NotFound)?;

    // The status is checked here, so the ride can't end in between.
    let changed = sqlx::query(
        "UPDATE rides SET
             regroup_point = ST_SetSRID(ST_MakePoint($2, $3), 4326)::geography,
             regroup_name = $4
         WHERE id = $1 AND status = 'live'",
    )
    .bind(ride_id)
    .bind(place.as_ref().map(|place| place.lng))
    .bind(place.as_ref().map(|place| place.lat))
    .bind(place.as_ref().map(|place| &place.name))
    .execute(&state.database)
    .await?;
    if changed.rows_affected() == 0 {
        return Err(ApiError::WrongRideState);
    }
    state.live.members_changed(ride_id);
    Ok(Json(view::load(&state.database, ride_id, user_id).await?))
}

/// `PUT /rides/{id}/my-distance`: the phone measures it, because the server doesn't keep
/// locations. It can be sent again, and up to a week later if there was no signal.
pub async fn save_distance(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart(ride_id): PathPart<Uuid>,
    JsonBody(distance): JsonBody<Distance>,
) -> Result<StatusCode, ApiError> {
    if !(0..=MAX_DISTANCE_M).contains(&distance.distance_m) {
        return Err(ApiError::InvalidRequest);
    }
    let is_open: Option<bool> = sqlx::query_scalar(
        "SELECT r.status = 'live'
             OR (r.status = 'ended' AND r.ended_at > now() - interval '7 days')
         FROM rides r JOIN ride_members m ON m.ride_id = r.id
         WHERE r.id = $1 AND m.user_id = $2 AND m.status = 'approved'",
    )
    .bind(ride_id)
    .bind(user.user_id)
    .fetch_optional(&state.database)
    .await?;
    if !is_open.ok_or(ApiError::NotFound)? {
        return Err(ApiError::WrongRideState);
    }
    sqlx::query("UPDATE ride_members SET distance_m = $3 WHERE ride_id = $1 AND user_id = $2")
        .bind(ride_id)
        .bind(user.user_id)
        .bind(distance.distance_m)
        .execute(&state.database)
        .await?;
    Ok(StatusCode::NO_CONTENT)
}
