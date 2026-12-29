//! Reviewing reports. Only for moderators; for everyone else these routes don't exist.

use crate::app::AppState;
use crate::auth::access::CurrentUser;
use crate::error::{ApiError, JsonBody, PathPart};
use crate::rides;
use axum::Json;
use axum::extract::State;
use axum::http::StatusCode;
use chrono::{DateTime, Utc};
use serde::{Deserialize, Serialize};
use sqlx::PgConnection;
use uuid::Uuid;

#[derive(Serialize, sqlx::FromRow)]
pub struct OpenReport {
    id: Uuid,
    reason: String,
    created_at: DateTime<Utc>,
    reporter_id: Uuid,
    reporter_name: Option<String>,
    reported_id: Uuid,
    reported_name: Option<String>,
    ride_title: Option<String>,
    /// If the report is about a post.
    post_text: Option<String>,
    post_photo_id: Option<Uuid>,
    has_post: bool,
    /// How many different riders ever reported this one.
    reporters: i64,
}

#[derive(Serialize, sqlx::FromRow)]
pub struct SuspendedRider {
    user_id: Uuid,
    name: Option<String>,
    suspended_at: DateTime<Utc>,
}

#[derive(Deserialize)]
pub struct Decision {
    /// Locks the reported rider out. Otherwise the report is just closed.
    suspend: bool,
    /// Deletes the post that the report is about.
    #[serde(default)]
    delete_post: bool,
}

/// `GET /moderation/reports`: the oldest 100 that nobody has dealt with.
pub async fn reports(
    State(state): State<AppState>,
    user: CurrentUser,
) -> Result<Json<Vec<OpenReport>>, ApiError> {
    let mut connection = state.database.acquire().await?;
    check_moderator(&mut connection, user.user_id).await?;
    let reports = sqlx::query_as(
        "SELECT p.id, p.reason, p.created_at, p.reporter_id, a.name AS reporter_name,
             p.reported_user_id AS reported_id, b.name AS reported_name, r.title AS ride_title,
             o.text AS post_text, o.photo_id AS post_photo_id, o.id IS NOT NULL AS has_post,
             (SELECT count(DISTINCT reporter_id) FROM reports
              WHERE reported_user_id = p.reported_user_id) AS reporters
         FROM reports p JOIN users a ON a.id = p.reporter_id
             JOIN users b ON b.id = p.reported_user_id
             LEFT JOIN rides r ON r.id = p.ride_id
             LEFT JOIN posts o ON o.id = p.post_id
         WHERE p.status = 'open' ORDER BY p.created_at, p.id LIMIT 100",
    )
    .fetch_all(&mut *connection)
    .await?;
    Ok(Json(reports))
}

/// `POST /moderation/reports/{id}/close`
///
/// Suspending logs the rider out everywhere, takes them out of coming rides and cancels the
/// ones they host. An access token they already have runs out within 15 minutes.
pub async fn close(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart(report_id): PathPart<Uuid>,
    JsonBody(decision): JsonBody<Decision>,
) -> Result<StatusCode, ApiError> {
    let mut transaction = state.database.begin().await?;
    check_moderator(&mut transaction, user.user_id).await?;
    let reported: Uuid = sqlx::query_scalar(
        "UPDATE reports SET status = 'closed' WHERE id = $1 RETURNING reported_user_id",
    )
    .bind(report_id)
    .fetch_optional(&mut *transaction)
    .await?
    .ok_or(ApiError::NotFound)?;
    if decision.delete_post {
        sqlx::query("DELETE FROM posts WHERE id = (SELECT post_id FROM reports WHERE id = $1)")
            .bind(report_id)
            .execute(&mut *transaction)
            .await?;
    }
    if !decision.suspend {
        transaction.commit().await?;
        return Ok(StatusCode::NO_CONTENT);
    }

    // Moderators can't lock out each other or themselves by mistake.
    let suspended = sqlx::query(
        "UPDATE users SET suspended_at = COALESCE(suspended_at, now())
         WHERE id = $1 AND NOT is_moderator AND deleted_at IS NULL",
    )
    .bind(reported)
    .execute(&mut *transaction)
    .await?;
    if suspended.rows_affected() == 0 {
        return Err(ApiError::InvalidRequest);
    }
    for sql in [
        "DELETE FROM sessions WHERE user_id = $1",
        "UPDATE reports SET status = 'closed' WHERE reported_user_id = $1 AND status = 'open'",
    ] {
        sqlx::query(sql)
            .bind(reported)
            .execute(&mut *transaction)
            .await?;
    }
    let left_rides = rides::status::leave_everything(&mut transaction, reported).await?;
    transaction.commit().await?;
    left_rides.tell(&state.live, reported);
    tracing::info!(moderator = %user.user_id, rider = %reported, "rider suspended");
    Ok(StatusCode::NO_CONTENT)
}

/// `GET /moderation/suspensions`: latest first.
pub async fn suspensions(
    State(state): State<AppState>,
    user: CurrentUser,
) -> Result<Json<Vec<SuspendedRider>>, ApiError> {
    let mut connection = state.database.acquire().await?;
    check_moderator(&mut connection, user.user_id).await?;
    let riders = sqlx::query_as(
        "SELECT id AS user_id, name, suspended_at FROM users
         WHERE suspended_at IS NOT NULL AND deleted_at IS NULL
         ORDER BY suspended_at DESC, id LIMIT 200",
    )
    .fetch_all(&mut *connection)
    .await?;
    Ok(Json(riders))
}

/// `DELETE /moderation/suspensions/{userId}`: the rider can log in again.
pub async fn lift(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart(rider_id): PathPart<Uuid>,
) -> Result<StatusCode, ApiError> {
    let mut transaction = state.database.begin().await?;
    check_moderator(&mut transaction, user.user_id).await?;
    sqlx::query("UPDATE users SET suspended_at = NULL WHERE id = $1")
        .bind(rider_id)
        .execute(&mut *transaction)
        .await?;
    transaction.commit().await?;
    tracing::info!(moderator = %user.user_id, rider = %rider_id, "suspension lifted");
    Ok(StatusCode::NO_CONTENT)
}

async fn check_moderator(connection: &mut PgConnection, user_id: Uuid) -> Result<(), ApiError> {
    let is_moderator: Option<bool> =
        sqlx::query_scalar("SELECT is_moderator FROM users WHERE id = $1 AND deleted_at IS NULL")
            .bind(user_id)
            .fetch_optional(connection)
            .await?;
    if is_moderator == Some(true) {
        Ok(())
    } else {
        Err(ApiError::NotFound)
    }
}
