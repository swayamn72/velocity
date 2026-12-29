use crate::app::AppState;
use crate::auth::access::CurrentUser;
use crate::error::ApiError;
use axum::Json;
use axum::extract::State;
use serde::Serialize;

/// XP is for riding, hosting and seeing new places. Never for speed: that is a firm rule.
/// Everyone earns it equally fast, whether they pay or not.
#[derive(Serialize)]
pub struct Level {
    level: i64,
    xp: i64,
    /// The XP where this level started, and where the next one starts.
    from_xp: i64,
    next_xp: i64,
    last_ride: Option<RideXp>,
}

#[derive(Serialize, sqlx::FromRow)]
struct RideXp {
    title: String,
    end_area: Option<String>,
    /// 1 for each kilometre, up to 300, so that nobody rides on when they are tired.
    distance: i32,
    /// 40 for hosting at least one other rider.
    hosting: i32,
    /// 25 for a destination this rider hadn't finished a ride at before.
    new_place: i32,
    #[serde(skip)]
    total: i64,
}

/// `GET /me/level`: counted from finished rides, so nothing has to be saved. Rides under
/// 5 km don't count, or people could collect XP without riding.
pub async fn show(
    State(state): State<AppState>,
    user: CurrentUser,
) -> Result<Json<Level>, ApiError> {
    let last_ride: Option<RideXp> = sqlx::query_as(
        "WITH mine AS (
             SELECT r.id, r.title, r.end_area, r.ended_at,
                 LEAST(m.distance_m / 1000, 300) AS distance,
                 CASE WHEN m.role = 'host' AND EXISTS (
                     SELECT FROM ride_members other
                     WHERE other.ride_id = r.id AND other.status = 'approved'
                       AND other.user_id <> $1)
                 THEN 40 ELSE 0 END AS hosting,
                 CASE WHEN r.end_area IS NOT NULL AND row_number() OVER (
                     PARTITION BY lower(r.end_area) ORDER BY r.ended_at, r.id) = 1
                 THEN 25 ELSE 0 END AS new_place
             FROM ride_members m JOIN rides r ON r.id = m.ride_id
             WHERE m.user_id = $1 AND m.status = 'approved' AND r.status = 'ended'
               AND m.distance_m >= 5000)
         SELECT title, end_area, distance, hosting, new_place,
             sum(distance + hosting + new_place) OVER () AS total
         FROM mine ORDER BY ended_at DESC, id LIMIT 1",
    )
    .bind(user.user_id)
    .fetch_optional(&state.database)
    .await?;
    let xp = last_ride.as_ref().map_or(0, |ride| ride.total);
    let level = level_at(xp);
    Ok(Json(Level {
        level,
        xp,
        from_xp: start_of(level),
        next_xp: start_of(level + 1),
        last_ride,
    }))
}

/// Each level takes 100 XP more than the one before: 0, 100, 300, 600, 1000 and so on.
fn start_of(level: i64) -> i64 {
    50 * level * (level - 1)
}

fn level_at(xp: i64) -> i64 {
    (1..)
        .take_while(|level| start_of(*level) <= xp)
        .last()
        .unwrap_or(1)
}

#[test]
fn levels_get_longer() {
    for (xp, level) in [(0, 1), (99, 1), (100, 2), (299, 2), (300, 3), (1000, 5)] {
        assert_eq!(level_at(xp), level, "{xp}");
    }
}
