//! The host invites one rider in the app. The host already chose this rider, so saying yes puts
//! them in the ride at once. People with only the invite code still have to ask.

use super::members::check_open;
use super::status::lock_as_host;
use super::view::{self, Summary};
use crate::app::AppState;
use crate::auth::access::CurrentUser;
use crate::community::may_see;
use crate::error::{ApiError, JsonBody, PathPart};
use crate::push::{Kind, Notification, Opens, To};
use axum::Json;
use axum::extract::State;
use axum::http::StatusCode;
use serde::{Deserialize, Serialize};
use uuid::Uuid;

const MAX_PER_DAY: i64 = 100;

#[derive(Deserialize)]
pub struct NewInvite {
    user_id: Uuid,
}

#[derive(Serialize, sqlx::FromRow)]
pub struct Invite {
    user_id: Uuid,
    name: Option<String>,
    username: Option<String>,
    photo_id: Option<Uuid>,
    /// `open` or `declined`.
    status: String,
}

/// `POST /rides/{id}/invites`: inviting someone twice changes nothing.
pub async fn invite(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart(ride_id): PathPart<Uuid>,
    JsonBody(new): JsonBody<NewInvite>,
) -> Result<StatusCode, ApiError> {
    if new.user_id == user.user_id {
        return Err(ApiError::InvalidRequest);
    }
    let mut transaction = state.database.begin().await?;
    let (status, _) = lock_as_host(&mut transaction, ride_id, user.user_id).await?;
    check_open(&status)?;
    let found: Option<Uuid> = sqlx::query_scalar(concat!(
        "SELECT u.id FROM users u
         WHERE u.id = $2 AND u.deleted_at IS NULL AND u.age_confirmed_at IS NOT NULL AND ",
        may_see!("u.id"),
        " FOR KEY SHARE"
    ))
    .bind(user.user_id)
    .bind(new.user_id)
    .fetch_optional(&mut *transaction)
    .await?;
    if found.is_none() {
        return Err(ApiError::NotFound);
    }

    let member: Option<String> =
        sqlx::query_scalar("SELECT status FROM ride_members WHERE ride_id = $1 AND user_id = $2")
            .bind(ride_id)
            .bind(new.user_id)
            .fetch_optional(&mut *transaction)
            .await?;
    match member.as_deref() {
        Some("approved") => return Ok(StatusCode::NO_CONTENT),
        // The host only has to approve them.
        Some("requested") => return Err(ApiError::AlreadyAsked),
        // The host changed their mind, so this rider may join again.
        Some(_) => {
            sqlx::query(
                "UPDATE ride_members SET status = 'left' WHERE ride_id = $1 AND user_id = $2",
            )
            .bind(ride_id)
            .bind(new.user_id)
            .execute(&mut *transaction)
            .await?;
        }
        None => {}
    }

    let today: i64 = sqlx::query_scalar(
        "SELECT count(*) FROM ride_invites i JOIN rides r ON r.id = i.ride_id
         WHERE r.host_id = $1 AND i.created_at > now() - interval '1 day'",
    )
    .bind(user.user_id)
    .fetch_one(&mut *transaction)
    .await?;
    if today >= MAX_PER_DAY {
        return Err(ApiError::TooManyInvites);
    }
    let added = sqlx::query(
        "INSERT INTO ride_invites (ride_id, user_id) VALUES ($1, $2) ON CONFLICT DO NOTHING",
    )
    .bind(ride_id)
    .bind(new.user_id)
    .execute(&mut *transaction)
    .await?;
    let is_new = added.rows_affected() > 0;
    if !is_new {
        // Taken back and sent again. A rider who said no isn't asked twice.
        sqlx::query(
            "UPDATE ride_invites SET status = 'open'
             WHERE ride_id = $1 AND user_id = $2 AND status = 'withdrawn'",
        )
        .bind(ride_id)
        .bind(new.user_id)
        .execute(&mut *transaction)
        .await?;
    }
    transaction.commit().await?;

    // Only the first time, so nobody can make a phone ring again and again.
    if is_new {
        let (name, title): (Option<String>, String) = sqlx::query_as(
            "SELECT u.name, r.title FROM users u, rides r WHERE u.id = $1 AND r.id = $2",
        )
        .bind(user.user_id)
        .bind(ride_id)
        .fetch_one(&state.database)
        .await?;
        let name = name.unwrap_or_else(|| "A rider".to_owned());
        let notification = Notification {
            opens: Opens::Ride(ride_id),
            kind: Kind::Requests,
            title: format!("{name} invites you to a ride"),
            body: title,
            id: Uuid::new_v4(),
        };
        state
            .push
            .send(&state.database, To::Rider(new.user_id), notification);
    }
    Ok(StatusCode::NO_CONTENT)
}

/// `GET /rides/{id}/invites`: who the host invited and hasn't joined yet.
pub async fn list(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart(ride_id): PathPart<Uuid>,
) -> Result<Json<Vec<Invite>>, ApiError> {
    let is_host: bool =
        sqlx::query_scalar("SELECT EXISTS (SELECT FROM rides WHERE id = $1 AND host_id = $2)")
            .bind(ride_id)
            .bind(user.user_id)
            .fetch_one(&state.database)
            .await?;
    if !is_host {
        return Err(ApiError::NotFound);
    }
    let invites = sqlx::query_as(
        "SELECT i.user_id, u.name, u.username, u.photo_id, i.status
         FROM ride_invites i JOIN users u ON u.id = i.user_id
         WHERE i.ride_id = $1 AND i.status <> 'withdrawn'
         ORDER BY i.created_at DESC, i.user_id LIMIT 500",
    )
    .bind(ride_id)
    .fetch_all(&state.database)
    .await?;
    Ok(Json(invites))
}

/// `DELETE /rides/{id}/invites/{userId}`: the host takes it back.
pub async fn withdraw(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart((ride_id, invited_id)): PathPart<(Uuid, Uuid)>,
) -> Result<StatusCode, ApiError> {
    let mut transaction = state.database.begin().await?;
    lock_as_host(&mut transaction, ride_id, user.user_id).await?;
    sqlx::query(
        "UPDATE ride_invites SET status = 'withdrawn'
         WHERE ride_id = $1 AND user_id = $2 AND status = 'open'",
    )
    .bind(ride_id)
    .bind(invited_id)
    .execute(&mut *transaction)
    .await?;
    transaction.commit().await?;
    Ok(StatusCode::NO_CONTENT)
}

/// `GET /me/invites`: rides I'm invited to, soonest first.
pub async fn mine(
    State(state): State<AppState>,
    user: CurrentUser,
) -> Result<Json<Vec<Summary>>, ApiError> {
    Ok(Json(
        view::list_invited(&state.database, user.user_id).await?,
    ))
}

/// `DELETE /me/invites/{rideId}`: say no.
pub async fn decline(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart(ride_id): PathPart<Uuid>,
) -> Result<StatusCode, ApiError> {
    sqlx::query(
        "UPDATE ride_invites SET status = 'declined'
         WHERE ride_id = $1 AND user_id = $2 AND status = 'open'",
    )
    .bind(ride_id)
    .bind(user.user_id)
    .execute(&state.database)
    .await?;
    Ok(StatusCode::NO_CONTENT)
}
