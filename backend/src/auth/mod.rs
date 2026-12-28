//! Login with Google or Apple. Each function here answers one route. The details live in:
//! - `provider`: checks that a login really came from Google or Apple
//! - `sessions`: who is logged in, and refresh tokens
//! - `access`: short-lived access tokens

pub mod access;
pub mod provider;
mod sessions;
#[cfg(test)]
mod tests;

use crate::app::AppState;
use crate::error::{ApiError, JsonBody};
use crate::profile;
use access::CurrentUser;
use axum::Json;
use axum::extract::State;
use axum::http::StatusCode;
use provider::{Company, VerifiedUser};
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};

#[derive(Deserialize)]
pub struct GoogleLogin {
    id_token: String,
    platform: Platform,
}

#[derive(Deserialize)]
pub struct AppleLogin {
    id_token: String,
    platform: Platform,
    /// A random text the app made for this login. Apple signs its hash.
    nonce: String,
    /// Apple gives the name to the app, only at the first login, and never puts it in the token.
    name: Option<String>,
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
    let user = state.google.check(&body.id_token).await?;
    log_in(&state, Company::Google, &user, body.platform).await
}

/// `POST /auth/apple`
pub async fn log_in_with_apple(
    State(state): State<AppState>,
    JsonBody(body): JsonBody<AppleLogin>,
) -> Result<Json<Tokens>, ApiError> {
    let mut user = state.apple.check(&body.id_token).await?;
    // Someone who got hold of a token still can't use it, because they don't know the nonce.
    let nonce = hex::encode(Sha256::digest(body.nonce.as_bytes()));
    if user.nonce.as_ref() != Some(&nonce) {
        return Err(ApiError::InvalidAppleToken);
    }
    // A strange name must not stop the login. The app asks for the name next anyway.
    user.name = body.name.and_then(|name| profile::clean_text(&name).ok());
    log_in(&state, Company::Apple, &user, body.platform).await
}

async fn log_in(
    state: &AppState,
    company: Company,
    user: &VerifiedUser,
    platform: Platform,
) -> Result<Json<Tokens>, ApiError> {
    // All or nothing: a new account is only saved if its session is saved too.
    let mut transaction = state.database.begin().await?;
    let user_id = sessions::find_or_create_user(&mut transaction, company, user).await?;
    let session = sessions::create(&mut transaction, user_id, platform).await?;
    let tokens = session.into_tokens(state)?;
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
