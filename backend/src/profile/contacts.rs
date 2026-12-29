use super::{clean_text, lock_user};
use crate::app::AppState;
use crate::auth::access::CurrentUser;
use crate::error::{ApiError, JsonBody, PathPart};
use axum::Json;
use axum::extract::State;
use axum::http::StatusCode;
use serde::{Deserialize, Serialize};
use sqlx::PgPool;
use uuid::Uuid;

#[derive(Serialize, sqlx::FromRow)]
pub struct Contact {
    slot: i16,
    name: String,
    phone: String,
}

#[derive(Deserialize)]
pub struct NewContact {
    name: String,
    phone: String,
}

/// `PUT /me/contacts/{slot}`: fills the slot, or replaces who was in it.
pub async fn set(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart(slot): PathPart<i16>,
    JsonBody(contact): JsonBody<NewContact>,
) -> Result<Json<Contact>, ApiError> {
    if !(1..=3).contains(&slot) {
        return Err(ApiError::NotFound);
    }
    let name = clean_text(&contact.name)?;
    if !is_valid_phone(&contact.phone) {
        return Err(ApiError::InvalidPhone);
    }

    let mut transaction = state.database.begin().await?;
    lock_user(&mut transaction, user.user_id).await?;
    let contact = sqlx::query_as(
        "INSERT INTO emergency_contacts (user_id, slot, name, phone) VALUES ($1, $2, $3, $4)
         ON CONFLICT (user_id, slot) DO UPDATE SET name = excluded.name, phone = excluded.phone
         RETURNING slot, name, phone",
    )
    .bind(user.user_id)
    .bind(slot)
    .bind(name)
    .bind(contact.phone)
    .fetch_one(&mut *transaction)
    .await?;
    transaction.commit().await?;

    Ok(Json(contact))
}

/// `DELETE /me/contacts/{slot}`
pub async fn remove(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart(slot): PathPart<i16>,
) -> Result<StatusCode, ApiError> {
    let deleted = sqlx::query("DELETE FROM emergency_contacts WHERE user_id = $1 AND slot = $2")
        .bind(user.user_id)
        .bind(slot)
        .execute(&state.database)
        .await?;
    if deleted.rows_affected() == 0 {
        return Err(ApiError::NotFound);
    }
    Ok(StatusCode::NO_CONTENT)
}

pub async fn list(database: &PgPool, user_id: Uuid) -> sqlx::Result<Vec<Contact>> {
    sqlx::query_as(
        "SELECT slot, name, phone FROM emergency_contacts WHERE user_id = $1 ORDER BY slot",
    )
    .bind(user_id)
    .fetch_all(database)
    .await
}

/// The same rule as in the database: `+`, then 8 to 15 digits, not starting with 0.
pub fn is_valid_phone(phone: &str) -> bool {
    phone.strip_prefix('+').is_some_and(|digits| {
        (8..=15).contains(&digits.len())
            && digits.bytes().all(|byte| byte.is_ascii_digit())
            && !digits.starts_with('0')
    })
}
