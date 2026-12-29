//! What riders want to hear about. Everything is on until they turn it off, except likes and
//! comments. Help, and a ride that starts or is cancelled, always arrive.

use super::Kind;
use crate::app::AppState;
use crate::auth::access::CurrentUser;
use crate::error::{ApiError, JsonBody};
use axum::Json;
use axum::extract::State;
use serde::{Deserialize, Serialize};

#[derive(Serialize, Deserialize)]
pub struct Settings {
    /// Fuel and stop.
    signals: bool,
    /// Requests, answers and invitations for rides.
    requests: bool,
    followers: bool,
    /// Likes and comments.
    posts: bool,
}

/// `GET /me/notifications`
pub async fn show(
    State(state): State<AppState>,
    user: CurrentUser,
) -> Result<Json<Settings>, ApiError> {
    let muted: Vec<String> =
        sqlx::query_scalar("SELECT muted FROM users WHERE id = $1 AND deleted_at IS NULL")
            .bind(user.user_id)
            .fetch_optional(&state.database)
            .await?
            .ok_or(ApiError::NotLoggedIn)?;
    let wants = |kind: Kind| !muted.iter().any(|name| Some(name.as_str()) == kind.name());
    Ok(Json(Settings {
        signals: wants(Kind::Signals),
        requests: wants(Kind::Requests),
        followers: wants(Kind::Followers),
        posts: wants(Kind::Posts),
    }))
}

/// `PUT /me/notifications`: always all of them.
pub async fn save(
    State(state): State<AppState>,
    user: CurrentUser,
    JsonBody(settings): JsonBody<Settings>,
) -> Result<Json<Settings>, ApiError> {
    let muted: Vec<&str> = [
        (settings.signals, Kind::Signals),
        (settings.requests, Kind::Requests),
        (settings.followers, Kind::Followers),
        (settings.posts, Kind::Posts),
    ]
    .into_iter()
    .filter(|(is_on, _)| !is_on)
    .filter_map(|(_, kind)| kind.name())
    .collect();
    sqlx::query("UPDATE users SET muted = $2 WHERE id = $1 AND deleted_at IS NULL")
        .bind(user.user_id)
        .bind(muted)
        .execute(&state.database)
        .await?;
    Ok(Json(settings))
}
