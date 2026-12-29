use super::provider::{Company, VerifiedUser};
use super::{Platform, Tokens, access};
use crate::app::AppState;
use crate::error::ApiError;
use sha2::{Digest, Sha256};
use sqlx::{PgConnection, PgPool};
use uuid::Uuid;

/// A logged-in phone, with the refresh token it was just given.
pub struct Session {
    id: Uuid,
    user_id: Uuid,
    refresh_token: String,
}

impl Session {
    pub fn into_tokens(self, state: &AppState) -> Result<Tokens, ApiError> {
        Ok(Tokens {
            access_token: access::create(&state.auth_secret, self.user_id, self.id)?,
            refresh_token: self.refresh_token,
        })
    }
}

/// Logging in for the first time creates the account.
pub async fn find_or_create_user(
    connection: &mut PgConnection,
    company: Company,
    user: &VerifiedUser,
) -> Result<Uuid, ApiError> {
    // For an existing account only the email is updated. The name and photo may have been
    // changed by the rider, so they are left alone.
    let sql = match company {
        Company::Google => {
            "INSERT INTO users (google_id, email, name, photo_url) VALUES ($1, $2, $3, $4)
             ON CONFLICT (google_id) DO UPDATE SET email = excluded.email
             RETURNING id, suspended_at IS NOT NULL"
        }
        // Apple can leave the email out of a later login.
        Company::Apple => {
            "INSERT INTO users (apple_id, email, name, photo_url) VALUES ($1, $2, $3, $4)
             ON CONFLICT (apple_id) DO UPDATE SET email = coalesce(excluded.email, users.email)
             RETURNING id, suspended_at IS NOT NULL"
        }
    };
    let (id, is_suspended): (Uuid, bool) = sqlx::query_as(sql)
        .bind(&user.id)
        .bind(&user.email)
        .bind(&user.name)
        .bind(&user.photo_url)
        .fetch_one(connection)
        .await?;
    if is_suspended {
        return Err(ApiError::Suspended);
    }
    Ok(id)
}

pub async fn create(
    connection: &mut PgConnection,
    user_id: Uuid,
    platform: Platform,
) -> Result<Session, ApiError> {
    let id = Uuid::new_v4();
    let refresh_token = new_refresh_token(id);
    let platform = match platform {
        Platform::Android => "android",
        Platform::Ios => "ios",
    };

    sqlx::query(
        "INSERT INTO sessions (id, user_id, refresh_token_hash, platform, expires_at)
         VALUES ($1, $2, $3, $4, now() + interval '60 days')",
    )
    .bind(id)
    .bind(user_id)
    .bind(hash(&refresh_token))
    .bind(platform)
    .execute(connection)
    .await?;

    Ok(Session {
        id,
        user_id,
        refresh_token,
    })
}

/// Swaps a refresh token for a new one. The rules are in `docs/api.md`.
pub async fn refresh(database: &PgPool, token: &str) -> Result<Session, ApiError> {
    let id = session_id(token).ok_or(ApiError::NotLoggedIn)?;
    let mut transaction = database.begin().await?;

    // FOR UPDATE makes a second refresh of this session wait until this one is finished.
    let row: Option<(Uuid, String, Option<String>)> = sqlx::query_as(
        "SELECT user_id, refresh_token_hash, previous_token_hash
         FROM sessions WHERE id = $1 AND expires_at > now() FOR UPDATE",
    )
    .bind(id)
    .fetch_optional(&mut *transaction)
    .await?;
    let (user_id, current, previous) = row.ok_or(ApiError::NotLoggedIn)?;

    let used = hash(token);
    // After either match, the token just used is the previous one.
    if used != current && Some(&used) != previous.as_ref() {
        // An older token may have been stolen, so this phone has to log in again.
        sqlx::query("DELETE FROM sessions WHERE id = $1")
            .bind(id)
            .execute(&mut *transaction)
            .await?;
        transaction.commit().await?;
        tracing::warn!(session = %id, "old refresh token used, session deleted");
        return Err(ApiError::NotLoggedIn);
    }

    let refresh_token = new_refresh_token(id);
    sqlx::query(
        "UPDATE sessions SET refresh_token_hash = $2, previous_token_hash = $3,
             expires_at = now() + interval '60 days'
         WHERE id = $1",
    )
    .bind(id)
    .bind(hash(&refresh_token))
    .bind(used)
    .execute(&mut *transaction)
    .await?;
    transaction.commit().await?;

    Ok(Session {
        id,
        user_id,
        refresh_token,
    })
}

pub async fn delete(database: &PgPool, id: Uuid) -> Result<(), ApiError> {
    sqlx::query("DELETE FROM sessions WHERE id = $1")
        .bind(id)
        .execute(database)
        .await?;
    Ok(())
}

/// `<session id>.<64 random hex characters>`
fn new_refresh_token(session_id: Uuid) -> String {
    let secret: [u8; 32] = rand::random();
    format!("{session_id}.{}", hex::encode(secret))
}

fn session_id(token: &str) -> Option<Uuid> {
    token.split_once('.')?.0.parse().ok()
}

/// A plain hash is safe here, because the token is far too random to guess.
fn hash(token: &str) -> String {
    hex::encode(Sha256::digest(token.as_bytes()))
}
