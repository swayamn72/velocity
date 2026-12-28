//! Notifications for phones that don't have the live map open. Sending happens in the
//! background, so a rider never waits for it, and a problem with it never fails a request.

pub mod apple;
#[cfg(test)]
mod tests;

use crate::app::AppState;
use crate::auth::access::CurrentUser;
use crate::error::{ApiError, JsonBody};
use apple::{Apple, Outcome};
use axum::extract::State;
use axum::http::StatusCode;
use serde::Deserialize;
use sqlx::PgPool;
use std::sync::Arc;
use tokio::task::JoinSet;
use uuid::Uuid;

#[derive(Clone)]
pub struct Notification {
    pub ride_id: Uuid,
    pub title: String,
    pub body: String,
    /// The phone shows only one notification for each of these. The live map uses a signal's
    /// ID for its own alert, so the rider doesn't see the same signal twice.
    pub id: Uuid,
    /// Help should also be noticed in a focus mode.
    pub urgent: bool,
}

/// Who should get it.
#[derive(Clone, Copy)]
pub enum To {
    Rider(Uuid),
    /// Everyone in the ride except this rider.
    Group {
        except: Uuid,
    },
}

/// Without Apple's key, such as on your PC, nothing is sent.
#[derive(Clone, Default)]
pub struct Push {
    apple: Option<Arc<Apple>>,
}

impl Push {
    pub fn new(apple: Option<Apple>) -> Self {
        Self {
            apple: apple.map(Arc::new),
        }
    }

    /// Call it after the change is committed.
    pub fn send(&self, database: &PgPool, to: To, notification: Notification) {
        let Some(apple) = self.apple.clone() else {
            return;
        };
        let database = database.clone();
        tokio::spawn(async move {
            if let Err(error) = send_all(apple, &database, to, notification).await {
                tracing::error!(%error, "could not send notifications");
            }
        });
    }
}

async fn send_all(
    apple: Arc<Apple>,
    database: &PgPool,
    to: To,
    notification: Notification,
) -> sqlx::Result<()> {
    let tokens: Vec<String> =
        match to {
            To::Rider(user_id) => {
                sqlx::query_scalar(
                    "SELECT push_token FROM sessions
                 WHERE user_id = $1 AND platform = 'ios' AND push_token IS NOT NULL
                   AND expires_at > now()",
                )
                .bind(user_id)
                .fetch_all(database)
                .await?
            }
            To::Group { except } => sqlx::query_scalar(
                "SELECT s.push_token FROM ride_members m JOIN sessions s ON s.user_id = m.user_id
                 WHERE m.ride_id = $1 AND m.status = 'approved' AND m.user_id <> $2
                   AND s.platform = 'ios' AND s.push_token IS NOT NULL AND s.expires_at > now()",
            )
            .bind(notification.ride_id)
            .bind(except)
            .fetch_all(database)
            .await?,
        };

    // All at once, so the last rider doesn't wait for the others.
    let notification = Arc::new(notification);
    let mut sending = JoinSet::new();
    for token in tokens {
        let (apple, notification) = (apple.clone(), notification.clone());
        sending.spawn(async move { (apple.send(&token, &notification).await, token) });
    }
    while let Some(result) = sending.join_next().await {
        // The app was deleted from this phone, or notifications were turned off.
        if let Ok((Outcome::Gone, token)) = result {
            sqlx::query("UPDATE sessions SET push_token = NULL WHERE push_token = $1")
                .bind(token)
                .execute(database)
                .await?;
        }
    }
    Ok(())
}

#[derive(Deserialize)]
pub struct PushToken {
    /// Empty turns notifications off.
    push_token: Option<String>,
}

/// `PUT /me/push-token`: where Apple can reach this phone. The app sends it at every start.
pub async fn save_token(
    State(state): State<AppState>,
    user: CurrentUser,
    JsonBody(body): JsonBody<PushToken>,
) -> Result<StatusCode, ApiError> {
    // Apple's tokens are hex. The token becomes part of an address, so nothing else is allowed.
    let is_valid = |token: &String| {
        (32..=200).contains(&token.len()) && token.bytes().all(|byte| byte.is_ascii_hexdigit())
    };
    if !body.push_token.as_ref().is_none_or(is_valid) {
        return Err(ApiError::InvalidRequest);
    }
    let mut transaction = state.database.begin().await?;
    // Someone else may have used this phone before.
    sqlx::query("UPDATE sessions SET push_token = NULL WHERE push_token = $1 AND id <> $2")
        .bind(&body.push_token)
        .bind(user.session_id)
        .execute(&mut *transaction)
        .await?;
    sqlx::query("UPDATE sessions SET push_token = $1 WHERE id = $2")
        .bind(&body.push_token)
        .bind(user.session_id)
        .execute(&mut *transaction)
        .await?;
    transaction.commit().await?;
    Ok(StatusCode::NO_CONTENT)
}
