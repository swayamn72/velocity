//! Blocking and reporting other riders (this file), and `moderation` of the reports.

pub mod moderation;
#[cfg(test)]
mod tests;

use crate::app::AppState;
use crate::auth::access::CurrentUser;
use crate::error::{ApiError, JsonBody, PathPart};
use crate::{community, text};
use axum::Json;
use axum::extract::State;
use axum::http::StatusCode;
use serde::{Deserialize, Serialize};
use uuid::Uuid;

const MAX_REPORTS_PER_DAY: i64 = 20;

#[derive(Deserialize)]
pub struct Block {
    user_id: Uuid,
}

#[derive(Serialize, sqlx::FromRow)]
pub struct BlockedRider {
    user_id: Uuid,
    name: Option<String>,
    photo_url: Option<String>,
}

#[derive(Deserialize)]
pub struct Report {
    user_id: Uuid,
    ride_id: Option<Uuid>,
    /// A post the reported rider wrote.
    post_id: Option<Uuid>,
    reason: String,
}

/// `POST /blocks`: the two riders can no longer find or join each other's rides.
/// If one is in a ride the other hosts, they are taken out of it.
pub async fn block(
    State(state): State<AppState>,
    user: CurrentUser,
    JsonBody(block): JsonBody<Block>,
) -> Result<StatusCode, ApiError> {
    if block.user_id == user.user_id {
        return Err(ApiError::InvalidRequest);
    }
    let mut transaction = state.database.begin().await?;
    check_rider(&mut transaction, user.user_id, ApiError::NotLoggedIn).await?;
    check_rider(&mut transaction, block.user_id, ApiError::NotFound).await?;

    sqlx::query(
        "INSERT INTO blocks (blocker_id, blocked_id) VALUES ($1, $2) ON CONFLICT DO NOTHING",
    )
    .bind(user.user_id)
    .bind(block.user_id)
    .execute(&mut *transaction)
    .await?;
    community::separate(&mut transaction, user.user_id, block.user_id).await?;
    // In my rides they are removed. In their rides I leave.
    let removed: Vec<(Uuid, Uuid)> = sqlx::query_as(
        "UPDATE ride_members m SET role = 'rider', answers = NULL,
             status = CASE WHEN r.host_id = $1 THEN 'removed' ELSE 'left' END
         FROM rides r
         WHERE r.id = m.ride_id AND r.status IN ('scheduled', 'live')
           AND m.status IN ('requested', 'approved')
           AND ((r.host_id = $1 AND m.user_id = $2) OR (r.host_id = $2 AND m.user_id = $1))
         RETURNING m.ride_id, m.user_id",
    )
    .bind(user.user_id)
    .bind(block.user_id)
    .fetch_all(&mut *transaction)
    .await?;
    transaction.commit().await?;
    for (ride_id, user_id) in removed {
        state.live.remove(ride_id, user_id);
    }
    Ok(StatusCode::NO_CONTENT)
}

/// `GET /blocks`: the riders I blocked, latest first.
pub async fn list_blocks(
    State(state): State<AppState>,
    user: CurrentUser,
) -> Result<Json<Vec<BlockedRider>>, ApiError> {
    let blocked = sqlx::query_as(
        "SELECT u.id AS user_id, u.name, u.photo_url
         FROM blocks b JOIN users u ON u.id = b.blocked_id
         WHERE b.blocker_id = $1 ORDER BY b.created_at DESC, u.id",
    )
    .bind(user.user_id)
    .fetch_all(&state.database)
    .await?;
    Ok(Json(blocked))
}

/// `DELETE /blocks/{userId}`
pub async fn unblock(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart(user_id): PathPart<Uuid>,
) -> Result<StatusCode, ApiError> {
    sqlx::query("DELETE FROM blocks WHERE blocker_id = $1 AND blocked_id = $2")
        .bind(user.user_id)
        .bind(user_id)
        .execute(&state.database)
        .await?;
    Ok(StatusCode::NO_CONTENT)
}

/// `POST /reports`: saved for us to review. The other rider is not told.
pub async fn report(
    State(state): State<AppState>,
    user: CurrentUser,
    JsonBody(report): JsonBody<Report>,
) -> Result<StatusCode, ApiError> {
    let reason = text::clean_lines(&report.reason, 1000)?;
    if report.user_id == user.user_id {
        return Err(ApiError::InvalidRequest);
    }
    let mut transaction = state.database.begin().await?;
    check_rider(&mut transaction, user.user_id, ApiError::NotLoggedIn).await?;
    check_rider(&mut transaction, report.user_id, ApiError::NotFound).await?;

    if let Some(ride_id) = report.ride_id {
        // Only a ride the reporter was in or asked to join.
        let known: bool = sqlx::query_scalar(
            "SELECT EXISTS (SELECT FROM ride_members WHERE ride_id = $1 AND user_id = $2)",
        )
        .bind(ride_id)
        .bind(user.user_id)
        .fetch_one(&mut *transaction)
        .await?;
        if !known {
            return Err(ApiError::NotFound);
        }
    }

    if let Some(post_id) = report.post_id {
        let is_theirs: bool = sqlx::query_scalar(
            "SELECT EXISTS (SELECT FROM posts WHERE id = $1 AND author_id = $2)",
        )
        .bind(post_id)
        .bind(report.user_id)
        .fetch_one(&mut *transaction)
        .await?;
        if !is_theirs {
            return Err(ApiError::NotFound);
        }
    }

    let recent: i64 = sqlx::query_scalar(
        "SELECT count(*) FROM reports
         WHERE reporter_id = $1 AND created_at > now() - interval '1 day'",
    )
    .bind(user.user_id)
    .fetch_one(&mut *transaction)
    .await?;
    if recent >= MAX_REPORTS_PER_DAY {
        return Err(ApiError::TooManyReports);
    }

    sqlx::query(
        "INSERT INTO reports (reporter_id, reported_user_id, ride_id, post_id, reason)
         VALUES ($1, $2, $3, $4, $5)",
    )
    .bind(user.user_id)
    .bind(report.user_id)
    .bind(report.ride_id)
    .bind(report.post_id)
    .bind(reason)
    .execute(&mut *transaction)
    .await?;
    transaction.commit().await?;
    Ok(StatusCode::NO_CONTENT)
}

/// Fails with `error` if the account doesn't exist or was deleted.
async fn check_rider(
    connection: &mut sqlx::PgConnection,
    user_id: Uuid,
    error: ApiError,
) -> Result<(), ApiError> {
    let found: Option<Uuid> = sqlx::query_scalar(
        "SELECT id FROM users WHERE id = $1 AND deleted_at IS NULL FOR KEY SHARE",
    )
    .bind(user_id)
    .fetch_optional(connection)
    .await?;
    found.map(|_| ()).ok_or(error)
}
