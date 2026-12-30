use super::matching::{Experience, Pace};
use super::view::{Summary, not_blocked_by_host, select_summary};
use crate::app::AppState;
use crate::auth::access::CurrentUser;
use crate::error::{ApiError, JsonBody};
use axum::Json;
use axum::extract::State;
use chrono::{DateTime, Utc};
use serde::{Deserialize, Serialize};
use uuid::Uuid;

const PAGE_SIZE: usize = 20;

#[derive(Deserialize)]
pub struct Search {
    lat: f64,
    lng: f64,
    radius_km: i32,
    /// Only rides that start in this period. Both ends are optional.
    from: Option<DateTime<Utc>>,
    to: Option<DateTime<Utc>>,
    /// Only rides with this pace.
    pace: Option<Pace>,
    /// How experienced the rider is. Rides that ask for more are left out.
    experience: Option<Experience>,
    /// The rider's bike. Rides for bigger ones are left out.
    engine_cc: Option<i32>,
    /// To get the next page, send back `next` from the last reply.
    after: Option<Position>,
}

/// Where a page ended. The ID settles the order of rides that start at the same time.
#[derive(Serialize, Deserialize)]
pub struct Position {
    starts_at: DateTime<Utc>,
    id: Uuid,
}

#[derive(Serialize)]
pub struct Page {
    rides: Vec<FoundRide>,
    /// Empty on the last page.
    next: Option<Position>,
}

#[derive(Serialize, sqlx::FromRow)]
struct FoundRide {
    #[serde(flatten)]
    #[sqlx(flatten)]
    summary: Summary,
    /// Measured from the rough start point, so it can be off by a kilometre or two.
    distance_km: i32,
    /// Where it goes, for the map. It can be off by a few kilometres on purpose.
    end_lat: f64,
    end_lng: f64,
}

/// `POST /rides/search`: upcoming public rides near a point, soonest first.
pub async fn search(
    State(state): State<AppState>,
    user: CurrentUser,
    JsonBody(search): JsonBody<Search>,
) -> Result<Json<Page>, ApiError> {
    if !(-90.0..=90.0).contains(&search.lat)
        || !(-180.0..=180.0).contains(&search.lng)
        || !(1..=200).contains(&search.radius_km)
    {
        return Err(ApiError::InvalidRequest);
    }
    let now = Utc::now();
    let from = search.from.map_or(now, |from| from.max(now));
    let (after_time, after_id) = search.after.map(|p| (p.starts_at, p.id)).unzip();

    // One ride more than a page tells us whether there is a next page.
    let mut rides: Vec<FoundRide> = sqlx::query_as(select_summary!(
        ", round(ST_Distance(r.start_rough,
             ST_SetSRID(ST_MakePoint($2, $3), 4326)::geography) / 1000)::int AS distance_km,
          ST_Y(ST_SnapToGrid(r.end_point::geometry, 0.05)) AS end_lat,
          ST_X(ST_SnapToGrid(r.end_point::geometry, 0.05)) AS end_lng",
        "WHERE r.status = 'scheduled' AND r.visibility = 'public'
           AND ST_DWithin(r.start_rough, ST_SetSRID(ST_MakePoint($2, $3), 4326)::geography, $4)
           AND r.starts_at >= $5
           AND ($6::timestamptz IS NULL OR r.starts_at <= $6)
           AND ($7::timestamptz IS NULL OR (r.starts_at, r.id) > ($7, $8))
           AND ($10::text IS NULL OR r.pace = $10)
           AND ($11::text[] IS NULL OR r.experience = ANY($11))
           AND ($12::int IS NULL OR r.min_engine_cc <= $12)
           AND (me.status IS NULL OR me.status NOT IN ('declined', 'removed'))
           AND ",
        not_blocked_by_host!(),
        " ORDER BY r.starts_at, r.id LIMIT $9"
    ))
    .bind(user.user_id)
    .bind(search.lng)
    .bind(search.lat)
    .bind(f64::from(search.radius_km) * 1000.0)
    .bind(from)
    .bind(search.to)
    .bind(after_time)
    .bind(after_id)
    .bind(PAGE_SIZE as i64 + 1)
    .bind(search.pace.map(Pace::as_str))
    .bind(search.experience.map(Experience::suits))
    .bind(search.engine_cc)
    .fetch_all(&state.database)
    .await?;

    let more = rides.len() > PAGE_SIZE;
    rides.truncate(PAGE_SIZE);
    let next = rides.last().filter(|_| more).map(|ride| Position {
        starts_at: ride.summary.starts_at,
        id: ride.summary.id,
    });
    Ok(Json(Page { rides, next }))
}
