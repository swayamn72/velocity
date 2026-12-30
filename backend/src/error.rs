use axum::Json;
use axum::extract::rejection::{JsonRejection, PathRejection};
use axum::extract::{FromRequest, FromRequestParts};
use axum::http::StatusCode;
use axum::response::{IntoResponse, Response};
use serde_json::json;

/// Everything that can go wrong in a request. The apps read the short `error` name
/// and show their own message, so a name must not change once an app uses it.
#[derive(Debug)]
pub enum ApiError {
    InvalidRequest,
    InvalidPhone,
    InvalidUsername,
    UsernameTaken,
    NotFound,
    TooManyBikes,
    TooManyRides,
    TooManyClubs,
    TooManyExpenses,
    ClubFull,
    TooManyPosts,
    TooManyReports,
    TooManyInvites,
    TooManySignals,
    TooManyRequests,
    AgeNotConfirmed,
    CannotJoin,
    AlreadyAsked,
    JoinFormChanged,
    HostCannotLeave,
    RideFull,
    WrongRideState,
    NotLoggedIn,
    Suspended,
    InvalidGoogleToken,
    GoogleUnavailable,
    InvalidAppleToken,
    AppleUnavailable,
    NoRoute,
    MapsUnavailable,
    Internal,
}

impl IntoResponse for ApiError {
    fn into_response(self) -> Response {
        let (status, name) = match self {
            Self::InvalidRequest => (StatusCode::BAD_REQUEST, "invalid_request"),
            Self::InvalidPhone => (StatusCode::BAD_REQUEST, "invalid_phone"),
            Self::InvalidUsername => (StatusCode::BAD_REQUEST, "invalid_username"),
            Self::UsernameTaken => (StatusCode::CONFLICT, "username_taken"),
            Self::NotFound => (StatusCode::NOT_FOUND, "not_found"),
            Self::TooManyBikes => (StatusCode::CONFLICT, "too_many_bikes"),
            Self::TooManyRides => (StatusCode::CONFLICT, "too_many_rides"),
            Self::TooManyClubs => (StatusCode::CONFLICT, "too_many_clubs"),
            Self::TooManyExpenses => (StatusCode::CONFLICT, "too_many_expenses"),
            Self::ClubFull => (StatusCode::CONFLICT, "club_full"),
            Self::TooManyPosts => (StatusCode::TOO_MANY_REQUESTS, "too_many_posts"),
            Self::TooManyReports => (StatusCode::TOO_MANY_REQUESTS, "too_many_reports"),
            Self::TooManyInvites => (StatusCode::TOO_MANY_REQUESTS, "too_many_invites"),
            Self::TooManySignals => (StatusCode::TOO_MANY_REQUESTS, "too_many_signals"),
            Self::TooManyRequests => (StatusCode::TOO_MANY_REQUESTS, "too_many_requests"),
            Self::AgeNotConfirmed => (StatusCode::FORBIDDEN, "age_not_confirmed"),
            Self::CannotJoin => (StatusCode::FORBIDDEN, "cannot_join"),
            Self::AlreadyAsked => (StatusCode::CONFLICT, "already_asked"),
            Self::JoinFormChanged => (StatusCode::CONFLICT, "join_form_changed"),
            Self::HostCannotLeave => (StatusCode::CONFLICT, "host_cannot_leave"),
            Self::RideFull => (StatusCode::CONFLICT, "ride_full"),
            Self::WrongRideState => (StatusCode::CONFLICT, "wrong_ride_state"),
            Self::NotLoggedIn => (StatusCode::UNAUTHORIZED, "not_logged_in"),
            Self::Suspended => (StatusCode::FORBIDDEN, "suspended"),
            Self::InvalidGoogleToken => (StatusCode::UNAUTHORIZED, "invalid_google_token"),
            Self::GoogleUnavailable => (StatusCode::SERVICE_UNAVAILABLE, "google_unavailable"),
            Self::InvalidAppleToken => (StatusCode::UNAUTHORIZED, "invalid_apple_token"),
            Self::AppleUnavailable => (StatusCode::SERVICE_UNAVAILABLE, "apple_unavailable"),
            Self::NoRoute => (StatusCode::NOT_FOUND, "no_route"),
            Self::MapsUnavailable => (StatusCode::SERVICE_UNAVAILABLE, "maps_unavailable"),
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

/// For example, an ID in the address that isn't a real ID.
impl From<PathRejection> for ApiError {
    fn from(_: PathRejection) -> Self {
        Self::NotFound
    }
}

/// Reads JSON from a request. Broken JSON gets our error format instead of Axum's.
#[derive(FromRequest)]
#[from_request(via(axum::Json), rejection(ApiError))]
pub struct JsonBody<T>(pub T);

/// Reads the changing part of an address, such as the ID in `/me/bikes/{id}`.
#[derive(FromRequestParts)]
#[from_request(via(axum::extract::Path), rejection(ApiError))]
pub struct PathPart<T>(pub T);
