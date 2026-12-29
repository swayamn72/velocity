//! The rider's own account. Everything here is private to them. The details live in:
//! - `bikes`: the bikes they own
//! - `contacts`: up to three emergency contacts
//! - `reminders`: when a service or papers are due

pub mod bikes;
pub mod contacts;
pub mod reminders;
#[cfg(test)]
mod tests;

use crate::app::AppState;
use crate::auth::access::CurrentUser;
use crate::error::{ApiError, JsonBody};
use crate::{community, rides, text};
use axum::Json;
use axum::extract::State;
use axum::http::StatusCode;
use bikes::Bike;
use contacts::Contact;
use serde::{Deserialize, Serialize};
use sqlx::{PgConnection, PgPool};
use uuid::Uuid;

#[derive(Serialize, sqlx::FromRow)]
pub struct Profile {
    id: Uuid,
    name: Option<String>,
    username: Option<String>,
    email: Option<String>,
    photo_url: Option<String>,
    /// Uploaded by the rider. Shown instead of the helmet.
    photo_id: Option<Uuid>,
    age_confirmed: bool,
    /// The app then shows the reports.
    is_moderator: bool,
    // These two come from their own tables, in `load`.
    #[sqlx(skip)]
    bikes: Vec<Bike>,
    #[sqlx(skip)]
    emergency_contacts: Vec<Contact>,
}

/// Only the fields the app sends are changed.
#[derive(Deserialize)]
pub struct ProfileChanges {
    name: Option<String>,
    username: Option<String>,
    age_confirmed: Option<bool>,
}

/// `GET /me`
pub async fn view(
    State(state): State<AppState>,
    user: CurrentUser,
) -> Result<Json<Profile>, ApiError> {
    Ok(Json(load(&state.database, user.user_id).await?))
}

/// `PATCH /me`
pub async fn edit(
    State(state): State<AppState>,
    user: CurrentUser,
    JsonBody(changes): JsonBody<ProfileChanges>,
) -> Result<Json<Profile>, ApiError> {
    let name = changes.name.as_deref().map(clean_text).transpose()?;
    let username = changes
        .username
        .as_deref()
        .map(clean_username)
        .transpose()?;
    // Being 18 or older can be confirmed, but not taken back.
    if changes.age_confirmed == Some(false) {
        return Err(ApiError::InvalidRequest);
    }

    // COALESCE picks the first value that isn't empty. So a missing name keeps the old one,
    // and the time of the first age confirmation is never overwritten.
    sqlx::query(
        "UPDATE users SET
             name = COALESCE($2, name),
             username = COALESCE($4, username),
             age_confirmed_at = COALESCE(age_confirmed_at, CASE WHEN $3 THEN now() END)
         WHERE id = $1 AND deleted_at IS NULL",
    )
    .bind(user.user_id)
    .bind(name)
    .bind(changes.age_confirmed.is_some())
    .bind(username)
    .execute(&state.database)
    .await
    .map_err(|error| match error.as_database_error() {
        Some(problem) if problem.is_unique_violation() => ApiError::UsernameTaken,
        _ => error.into(),
    })?;

    Ok(Json(load(&state.database, user.user_id).await?))
}

/// `DELETE /me`
///
/// The row in `users` stays, emptied of personal details, because past rides and reports
/// still point to it. Logging in the same way later starts a new account.
pub async fn delete(
    State(state): State<AppState>,
    user: CurrentUser,
) -> Result<StatusCode, ApiError> {
    let mut transaction = state.database.begin().await?;
    lock_user(&mut transaction, user.user_id).await?;
    let left_rides = rides::status::leave_everything(&mut transaction, user.user_id).await?;

    community::leave_everything(&mut transaction, user.user_id).await?;

    sqlx::query(
        "UPDATE users SET deleted_at = now(), google_id = NULL, apple_id = NULL, email = NULL,
             name = NULL, username = NULL, photo_url = NULL, age_confirmed_at = NULL, is_moderator = false
         WHERE id = $1",
    )
    .bind(user.user_id)
    .execute(&mut *transaction)
    .await?;
    for sql in [
        "DELETE FROM sessions WHERE user_id = $1",
        "DELETE FROM bikes WHERE user_id = $1",
        "DELETE FROM emergency_contacts WHERE user_id = $1",
        "DELETE FROM blocks WHERE blocker_id = $1 OR blocked_id = $1",
    ] {
        sqlx::query(sql)
            .bind(user.user_id)
            .execute(&mut *transaction)
            .await?;
    }

    transaction.commit().await?;
    left_rides.tell(&state.live, user.user_id);
    Ok(StatusCode::NO_CONTENT)
}

async fn load(database: &PgPool, user_id: Uuid) -> Result<Profile, ApiError> {
    let mut profile: Profile = sqlx::query_as(
        "SELECT id, name, username, email, photo_url, photo_id, age_confirmed_at IS NOT NULL AS age_confirmed,
             is_moderator
         FROM users WHERE id = $1 AND deleted_at IS NULL",
    )
    .bind(user_id)
    .fetch_optional(database)
    .await?
    .ok_or(ApiError::NotLoggedIn)?;

    profile.bikes = bikes::list(database, user_id).await?;
    profile.emergency_contacts = contacts::list(database, user_id).await?;
    Ok(profile)
}

/// Makes other changes to this account wait until the transaction ends. It also refuses
/// deleted and suspended accounts, whose access token can still be valid for a few minutes.
async fn lock_user(connection: &mut PgConnection, user_id: Uuid) -> Result<(), ApiError> {
    let found: Option<Uuid> = sqlx::query_scalar(
        "SELECT id FROM users
             WHERE id = $1 AND deleted_at IS NULL AND suspended_at IS NULL FOR UPDATE",
    )
    .bind(user_id)
    .fetch_optional(connection)
    .await?;
    found.map(|_| ()).ok_or(ApiError::NotLoggedIn)
}

/// Rides are only for riders who confirmed they are 18 or older. Until the transaction
/// ends, the account can't be deleted.
pub async fn require_adult(connection: &mut PgConnection, user_id: Uuid) -> Result<(), ApiError> {
    let confirmed: Option<bool> = sqlx::query_scalar(
        "SELECT age_confirmed_at IS NOT NULL FROM users
         WHERE id = $1 AND deleted_at IS NULL AND suspended_at IS NULL FOR KEY SHARE",
    )
    .bind(user_id)
    .fetch_optional(connection)
    .await?;
    match confirmed {
        Some(true) => Ok(()),
        Some(false) => Err(ApiError::AgeNotConfirmed),
        None => Err(ApiError::NotLoggedIn),
    }
}

/// Capital letters become small ones, so two riders can't have names that look the same.
fn clean_username(text: &str) -> Result<String, ApiError> {
    const RESERVED: [&str; 7] = [
        "admin",
        "help",
        "moderator",
        "official",
        "support",
        "velocity",
        "velocityapp",
    ];
    let name = text.trim().trim_start_matches('@').to_ascii_lowercase();
    let is_valid = (3..=20).contains(&name.len())
        && name
            .bytes()
            .all(|c| c.is_ascii_lowercase() || c.is_ascii_digit() || c == b'_');
    if !is_valid {
        return Err(ApiError::InvalidUsername);
    }
    if RESERVED.contains(&name.as_str()) {
        return Err(ApiError::UsernameTaken);
    }
    Ok(name)
}

/// Used for names, and for bike makes and models.
pub fn clean_text(text: &str) -> Result<String, ApiError> {
    text::clean(text, 50)
}
