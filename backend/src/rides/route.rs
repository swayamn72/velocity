//! The planned road of a ride. It is made once and saved, so that everyone follows the same
//! road, and a group of 20 costs as much as one rider.

use crate::app::AppState;
use crate::auth::access::CurrentUser;
use crate::error::{ApiError, PathPart};
use crate::maps::{Point, Route};
use axum::Json;
use axum::extract::State;
use sqlx::types::Json as DbJson;
use std::sync::Arc;
use uuid::Uuid;

/// `GET /rides/{id}/route`: only for approved riders, because it goes through the exact places.
pub async fn show(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart(ride_id): PathPart<Uuid>,
) -> Result<Json<Arc<Route>>, ApiError> {
    let places: Vec<(f64, f64)> = sqlx::query_as(
        "SELECT ST_Y(point::geometry), ST_X(point::geometry) FROM (
             SELECT 0 AS position, start_point AS point FROM rides WHERE id = $1
             UNION ALL SELECT position, point FROM ride_stops WHERE ride_id = $1
             UNION ALL SELECT 1000, end_point FROM rides WHERE id = $1
         ) AS places
         WHERE EXISTS (SELECT FROM ride_members
             WHERE ride_id = $1 AND user_id = $2 AND status = 'approved')
         ORDER BY position",
    )
    .bind(ride_id)
    .bind(user.user_id)
    .fetch_all(&state.database)
    .await?;
    if places.is_empty() {
        return Err(ApiError::NotFound);
    }
    let numbers: Vec<f64> = places.iter().flat_map(|&(lat, lng)| [lat, lng]).collect();

    let saved: Option<DbJson<Route>> =
        sqlx::query_scalar("SELECT route FROM ride_routes WHERE ride_id = $1 AND places = $2")
            .bind(ride_id)
            .bind(&numbers)
            .fetch_optional(&state.database)
            .await?;
    if let Some(DbJson(route)) = saved {
        return Ok(Json(Arc::new(route)));
    }

    let places: Vec<_> = places
        .into_iter()
        .map(|(lat, lng)| Point { lat, lng })
        .collect();
    let route = state.maps.route(user.user_id, &places).await?;
    sqlx::query(
        "INSERT INTO ride_routes (ride_id, places, route) VALUES ($1, $2, $3)
         ON CONFLICT (ride_id) DO UPDATE SET places = EXCLUDED.places, route = EXCLUDED.route",
    )
    .bind(ride_id)
    .bind(&numbers)
    .bind(DbJson(&*route))
    .execute(&state.database)
    .await?;
    Ok(Json(route))
}
