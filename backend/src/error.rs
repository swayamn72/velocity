use axum::Json;
use axum::extract::FromRequest;
use axum::extract::rejection::JsonRejection;
use axum::http::StatusCode;
use axum::response::{IntoResponse, Response};
use serde_json::json;

/// Everything that can go wrong in a request. The apps read the short `error` name
/// and show their own message, so a name must not change once an app uses it.
#[derive(Debug)]
pub enum ApiError {
    InvalidRequest,
    NotLoggedIn,
    InvalidGoogleToken,
    GoogleUnavailable,
    Internal,
}

impl IntoResponse for ApiError {
    fn into_response(self) -> Response {
        let (status, name) = match self {
            Self::InvalidRequest => (StatusCode::BAD_REQUEST, "invalid_request"),
            Self::NotLoggedIn => (StatusCode::UNAUTHORIZED, "not_logged_in"),
            Self::InvalidGoogleToken => (StatusCode::UNAUTHORIZED, "invalid_google_token"),
            Self::GoogleUnavailable => (StatusCode::SERVICE_UNAVAILABLE, "google_unavailable"),
            Self::Internal => (StatusCode::INTERNAL_SERVER_ERROR, "internal"),
        };
        (status, Json(json!({ "error": name }))).into_response()
    }
}

/// Lets `?` turn a database error into a reply. Details go to the log, never to the app.
impl From<sqlx::Error> for ApiError {
    fn from(error: sqlx::Error) -> Self {
        tracing::error!(%error, "database error");
        Self::Internal
    }
}

impl From<JsonRejection> for ApiError {
    fn from(_: JsonRejection) -> Self {
        Self::InvalidRequest
    }
}

/// Reads JSON from a request. Broken JSON gets our error format instead of Axum's.
#[derive(FromRequest)]
#[from_request(via(axum::Json), rejection(ApiError))]
pub struct JsonBody<T>(pub T);
