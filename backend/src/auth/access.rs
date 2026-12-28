use crate::app::AppState;
use crate::error::ApiError;
use axum::extract::FromRequestParts;
use axum::http::header::AUTHORIZATION;
use axum::http::request::Parts;
use jsonwebtoken::{
    Algorithm, DecodingKey, EncodingKey, Header, Validation, decode, encode, get_current_timestamp,
};
use serde::{Deserialize, Serialize};
use uuid::Uuid;

const LIFETIME_SECONDS: u64 = 15 * 60;

/// What is written inside an access token. Anyone holding it can read this,
/// but can't change it without breaking the signature.
#[derive(Serialize, Deserialize)]
struct Claims {
    /// User ID
    sub: Uuid,
    /// Session ID
    sid: Uuid,
    /// When it expires, in seconds since 1970
    exp: u64,
}

pub fn create(secret: &str, user_id: Uuid, session_id: Uuid) -> Result<String, ApiError> {
    let claims = Claims {
        sub: user_id,
        sid: session_id,
        exp: get_current_timestamp() + LIFETIME_SECONDS,
    };
    EncodingKey::from_secret(secret.as_bytes())
        .and_then(|key| encode(&Header::new(Algorithm::HS256), &claims, &key))
        .map_err(|error| {
            tracing::error!(%error, "could not create an access token");
            ApiError::Internal
        })
}

/// The logged-in rider. A route that takes this as an argument only runs with a valid
/// access token; everyone else gets `not_logged_in`.
pub struct CurrentUser {
    pub user_id: Uuid,
    pub session_id: Uuid,
}

impl FromRequestParts<AppState> for CurrentUser {
    type Rejection = ApiError;

    async fn from_request_parts(parts: &mut Parts, state: &AppState) -> Result<Self, ApiError> {
        let token = parts
            .headers
            .get(AUTHORIZATION)
            .and_then(|value| value.to_str().ok())
            .and_then(|value| value.strip_prefix("Bearer "))
            .ok_or(ApiError::NotLoggedIn)?;

        // This checks the signature and the expiry time.
        let claims = DecodingKey::from_secret(state.auth_secret.as_bytes())
            .and_then(|key| decode::<Claims>(token, &key, &Validation::new(Algorithm::HS256)))
            .map_err(|_| ApiError::NotLoggedIn)?
            .claims;
        if !state.limits.allow(claims.sub) {
            return Err(ApiError::TooManyRequests);
        }

        Ok(Self {
            user_id: claims.sub,
            session_id: claims.sid,
        })
    }
}
