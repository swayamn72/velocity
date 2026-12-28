//! The rider's own account. Everything here is private to them. The details live in:
//! - `bikes`: the bikes they own
//! - `contacts`: up to three emergency contacts

pub mod bikes;
pub mod contacts;
#[cfg(test)]
mod tests;

use crate::app::AppState;
use crate::auth::access::CurrentUser;
use crate::error::{ApiError, JsonBody};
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
    email: Option<String>,
    photo_url: Option<String>,
    age_confirmed: bool,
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
    // Being 18 or older can be confirmed, but not taken back.
    if changes.age_confirmed == Some(false) {
        return Err(ApiError::InvalidRequest);
    }

    // COALESCE picks the first value that isn't empty. So a missing name keeps the old one,
    // and the time of the first age confirmation is never overwritten.
    sqlx::query(
        "UPDATE users SET
             name = COALESCE($2, name),
             age_confirmed_at = COALESCE(age_confirmed_at, CASE WHEN $3 THEN now() END)
         WHERE id = $1 AND deleted_at IS NULL",
    )
    .bind(user.user_id)
    .bind(name)
    .bind(changes.age_confirmed.is_some())
    .execute(&state.database)
    .await?;

    Ok(Json(load(&state.database, user.user_id).await?))
}

/// `DELETE /me`
///
/// The row in `users` stays, emptied of personal details, because past rides and reports
/// still point to it. Logging in with the same Google account later starts a new account.
pub async fn delete(
    State(state): State<AppState>,
    user: CurrentUser,
) -> Result<StatusCode, ApiError> {
    let mut transaction = state.database.begin().await?;
    lock_user(&mut transaction, user.user_id).await?;

    sqlx::query(
        "UPDATE users SET deleted_at = now(), google_id = NULL, email = NULL, name = NULL,
             photo_url = NULL, age_confirmed_at = NULL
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
    Ok(StatusCode::NO_CONTENT)
}

async fn load(database: &PgPool, user_id: Uuid) -> Result<Profile, ApiError> {
    let mut profile: Profile = sqlx::query_as(
        "SELECT id, name, email, photo_url, age_confirmed_at IS NOT NULL AS age_confirmed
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
/// deleted accounts, whose access token can still be valid for a few minutes.
async fn lock_user(connection: &mut PgConnection, user_id: Uuid) -> Result<(), ApiError> {
    let found: Option<Uuid> =
        sqlx::query_scalar("SELECT id FROM users WHERE id = $1 AND deleted_at IS NULL FOR UPDATE")
            .bind(user_id)
            .fetch_optional(connection)
            .await?;
    found.map(|_| ()).ok_or(ApiError::NotLoggedIn)
}

/// Checks a short text such as a name: 1 to 50 characters, on one line.
/// Spaces at the start and end are removed.
fn clean_text(text: &str) -> Result<String, ApiError> {
    let text = text.trim();
    let length = text.chars().count();
    if (1..=50).contains(&length) && !text.chars().any(char::is_control) {
        Ok(text.to_owned())
    } else {
        Err(ApiError::InvalidRequest)
    }
}
