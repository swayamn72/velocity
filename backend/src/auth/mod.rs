//! Google login. Each function here answers one route. The details live in:
//! - `google`: checks that a login really came from Google
//! - `sessions`: who is logged in, and refresh tokens
//! - `access`: short-lived access tokens

pub mod access;
pub mod google;
mod sessions;
#[cfg(test)]
mod tests;

use crate::app::AppState;
use crate::error::{ApiError, JsonBody};
use access::CurrentUser;
use axum::Json;
use axum::extract::State;
use axum::http::StatusCode;
use serde::{Deserialize, Serialize};

#[derive(Deserialize)]
pub struct GoogleLogin {
    id_token: String,
    platform: Platform,
}

#[derive(Deserialize, Clone, Copy)]
#[serde(rename_all = "lowercase")]
pub enum Platform {
    Android,
    Ios,
}

#[derive(Deserialize)]
pub struct Refresh {
    refresh_token: String,
}

#[derive(Serialize)]
pub struct Tokens {
    access_token: String,
    refresh_token: String,
}

/// `POST /auth/google`
pub async fn log_in_with_google(
    State(state): State<AppState>,
    JsonBody(body): JsonBody<GoogleLogin>,
) -> Result<Json<Tokens>, ApiError> {
    let google_user = state.google.check(&body.id_token).await?;

    // All or nothing: a new account is only saved if its session is saved too.
    let mut transaction = state.database.begin().await?;
    let user_id = sessions::find_or_create_user(&mut transaction, &google_user).await?;
    let session = sessions::create(&mut transaction, user_id, body.platform).await?;
    let tokens = session.into_tokens(&state)?;
    transaction.commit().await?;

    Ok(Json(tokens))
}

/// `POST /auth/refresh`
pub async fn refresh(
    State(state): State<AppState>,
    JsonBody(body): JsonBody<Refresh>,
) -> Result<Json<Tokens>, ApiError> {
    let session = sessions::refresh(&state.database, &body.refresh_token).await?;
    Ok(Json(session.into_tokens(&state)?))
}

/// `POST /auth/logout`
pub async fn logout(
    State(state): State<AppState>,
    user: CurrentUser,
) -> Result<StatusCode, ApiError> {
    sessions::delete(&state.database, user.session_id).await?;
    Ok(StatusCode::NO_CONTENT)
}
