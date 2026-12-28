//! Planned stops between the start and the destination.

use super::Place;
use crate::error::ApiError;
use sqlx::{PgConnection, PgPool};
use uuid::Uuid;

const MAX_STOPS: usize = 10;

pub fn check(stops: Vec<Place>) -> Result<Vec<Place>, ApiError> {
    if stops.len() > MAX_STOPS {
        return Err(ApiError::InvalidRequest);
    }
    stops.into_iter().map(Place::check).collect()
}

/// Replaces all stops of a ride, in one query for all of them.
pub async fn save(
    connection: &mut PgConnection,
    ride_id: Uuid,
    stops: &[Place],
) -> sqlx::Result<()> {
    sqlx::query("DELETE FROM ride_stops WHERE ride_id = $1")
        .bind(ride_id)
        .execute(&mut *connection)
        .await?;
    if stops.is_empty() {
        return Ok(());
    }
    let lngs: Vec<f64> = stops.iter().map(|stop| stop.lng).collect();
    let lats: Vec<f64> = stops.iter().map(|stop| stop.lat).collect();
    let names: Vec<&str> = stops.iter().map(|stop| stop.name.as_str()).collect();
    sqlx::query(
        "INSERT INTO ride_stops (ride_id, position, point, name)
         SELECT $1, position, ST_SetSRID(ST_MakePoint(lng, lat), 4326)::geography, name
         FROM unnest($2::float8[], $3::float8[], $4::text[])
             WITH ORDINALITY AS stop (lng, lat, name, position)",
    )
    .bind(ride_id)
    .bind(lngs)
    .bind(lats)
    .bind(names)
    .execute(connection)
    .await?;
    Ok(())
}

pub async fn load(database: &PgPool, ride_id: Uuid) -> sqlx::Result<Vec<Place>> {
    let stops: Vec<(f64, f64, String)> = sqlx::query_as(
        "SELECT ST_Y(point::geometry), ST_X(point::geometry), name
         FROM ride_stops WHERE ride_id = $1 ORDER BY position",
    )
    .bind(ride_id)
    .fetch_all(database)
    .await?;
    let place = |(lat, lng, name)| Place {
        lat,
        lng,
        name,
        area: None,
    };
    Ok(stops.into_iter().map(place).collect())
}
