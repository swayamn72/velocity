use crate::app::AppState;
use crate::auth::access::CurrentUser;
use crate::error::ApiError;
use axum::Json;
use axum::extract::State;
use serde::Serialize;

/// Everything a rider did in finished rides.
#[derive(Serialize, sqlx::FromRow)]
pub struct Totals {
    rides: i64,
    hosted: i64,
    distance_m: i64,
    longest_m: i32,
}

/// `GET /me/totals`: counted from the rides themselves, so it can never be out of step.
pub async fn show(
    State(state): State<AppState>,
    user: CurrentUser,
) -> Result<Json<Totals>, ApiError> {
    let totals = sqlx::query_as(
        "SELECT count(*) AS rides,
             count(*) FILTER (WHERE m.role = 'host') AS hosted,
             COALESCE(sum(m.distance_m), 0) AS distance_m,
             COALESCE(max(m.distance_m), 0) AS longest_m
         FROM ride_members m JOIN rides r ON r.id = m.ride_id
         WHERE m.user_id = $1 AND m.status = 'approved' AND r.status = 'ended'",
    )
    .bind(user.user_id)
    .fetch_one(&state.database)
    .await?;
    Ok(Json(totals))
}
