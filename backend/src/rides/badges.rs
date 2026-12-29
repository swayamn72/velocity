use crate::app::AppState;
use crate::auth::access::CurrentUser;
use crate::error::ApiError;
use axum::Json;
use axum::extract::State;
use serde::Serialize;

/// Badges are for riding, hosting and seeing places. Never for speed: that is a firm rule.
const GOALS: [(&str, &[i64]); 4] = [
    ("distance_km", &[100, 1_000, 5_000, 10_000]),
    ("rides", &[1, 10, 50, 100]),
    ("hosted", &[1, 10, 25]),
    ("places", &[3, 10, 25]),
];

#[derive(Serialize)]
pub struct Badge {
    kind: &'static str,
    goal: i64,
    /// Stops at the goal. Then the badge is earned.
    progress: i64,
}

/// `GET /me/badges`: counted from finished rides, so nothing has to be saved.
pub async fn list(
    State(state): State<AppState>,
    user: CurrentUser,
) -> Result<Json<Vec<Badge>>, ApiError> {
    let (distance_km, rides, hosted, places): (i64, i64, i64, i64) = sqlx::query_as(
        "SELECT COALESCE(sum(m.distance_m), 0) / 1000,
             count(*),
             count(*) FILTER (WHERE m.role = 'host'),
             count(DISTINCT lower(r.end_area))
         FROM ride_members m JOIN rides r ON r.id = m.ride_id
         WHERE m.user_id = $1 AND m.status = 'approved' AND r.status = 'ended'",
    )
    .bind(user.user_id)
    .fetch_one(&state.database)
    .await?;
    let done = |kind| match kind {
        "distance_km" => distance_km,
        "rides" => rides,
        "hosted" => hosted,
        _ => places,
    };
    let badges = GOALS
        .iter()
        .flat_map(|(kind, goals)| {
            goals.iter().map(move |goal| Badge {
                kind,
                goal: *goal,
                progress: done(*kind).min(*goal),
            })
        })
        .collect();
    Ok(Json(badges))
}
