//! Riders getting to know each other: public profiles and following (this file), `clubs`,
//! `posts` and their `photos`.

pub mod clubs;
pub mod photos;
pub mod posts;
#[cfg(test)]
mod posts_tests;
#[cfg(test)]
mod tests;

use crate::app::AppState;
use crate::auth::access::CurrentUser;
use crate::error::{ApiError, JsonBody, PathPart};
use crate::profile::bikes::{self, Bike};
use crate::push::{Kind, Notification, Opens};
use crate::rides::view::{self, Summary};
use crate::text;
use axum::Json;
use axum::extract::State;
use axum::http::StatusCode;
pub(crate) use posts::may_see;
use serde::{Deserialize, Serialize};
use sqlx::PgConnection;
use uuid::Uuid;

/// What riders can see about each other. Never the email, contacts or where they ride.
#[derive(Serialize, sqlx::FromRow)]
pub struct Rider {
    id: Uuid,
    name: Option<String>,
    username: Option<String>,
    photo_url: Option<String>,
    photo_id: Option<Uuid>,
    rides: i64,
    hosted: i64,
    followers: i64,
    following: i64,
    i_follow: bool,
    #[sqlx(skip)]
    bikes: Vec<Bike>,
}

/// A rider in a list.
#[derive(Serialize, sqlx::FromRow)]
pub struct RiderName {
    user_id: Uuid,
    name: Option<String>,
    username: Option<String>,
    photo_url: Option<String>,
    photo_id: Option<Uuid>,
}

/// `GET /riders/{id}`
pub async fn show_rider(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart(rider_id): PathPart<Uuid>,
) -> Result<Json<Rider>, ApiError> {
    let mut rider: Rider = sqlx::query_as(
        "SELECT u.id, u.name, u.username, u.photo_url, u.photo_id, done.rides, done.hosted,
             (SELECT count(*) FROM follows WHERE followed_id = u.id) AS followers,
             (SELECT count(*) FROM follows WHERE follower_id = u.id) AS following,
             EXISTS (SELECT FROM follows
                     WHERE follower_id = $1 AND followed_id = u.id) AS i_follow
         FROM users u,
             LATERAL (SELECT count(*) AS rides,
                          count(*) FILTER (WHERE m.role = 'host') AS hosted
                      FROM ride_members m JOIN rides r ON r.id = m.ride_id
                      WHERE m.user_id = u.id AND m.status = 'approved'
                        AND r.status = 'ended') done
         WHERE u.id = $2 AND u.deleted_at IS NULL
           AND NOT EXISTS (SELECT FROM blocks
                           WHERE (blocker_id, blocked_id) IN (($1, $2), ($2, $1)))",
    )
    .bind(user.user_id)
    .bind(rider_id)
    .fetch_optional(&state.database)
    .await?
    .ok_or(ApiError::NotFound)?;
    rider.bikes = bikes::list(&state.database, rider_id).await?;
    Ok(Json(rider))
}

#[derive(Deserialize)]
pub struct RiderSearch {
    /// A part of the name, or of the username with or without the @.
    text: String,
}

/// `POST /riders/search`: riders I follow come first, 30 at most.
pub async fn find_riders(
    State(state): State<AppState>,
    user: CurrentUser,
    JsonBody(search): JsonBody<RiderSearch>,
) -> Result<Json<Vec<RiderName>>, ApiError> {
    let text = text::clean(search.text.trim().trim_start_matches('@'), 50)?;
    // One letter would only list strangers.
    if text.chars().count() < 2 {
        return Err(ApiError::InvalidRequest);
    }
    let riders = sqlx::query_as(concat!(
        "SELECT u.id AS user_id, u.name, u.username, u.photo_url, u.photo_id FROM users u
         WHERE (u.name ILIKE '%' || $2 || '%' OR u.username ILIKE '%' || $2 || '%')
           AND u.id <> $1 AND u.deleted_at IS NULL AND u.age_confirmed_at IS NOT NULL
           AND u.name IS NOT NULL AND ",
        may_see!("u.id"),
        " ORDER BY u.username IS NOT DISTINCT FROM lower($3) DESC,
             EXISTS (SELECT FROM follows
                     WHERE follower_id = $1 AND followed_id = u.id) DESC,
             u.name, u.id LIMIT 30"
    ))
    .bind(user.user_id)
    .bind(text::for_like(&text))
    .bind(&text)
    .fetch_all(&state.database)
    .await?;
    Ok(Json(riders))
}

/// `PUT /riders/{id}/follow`
pub async fn follow(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart(rider_id): PathPart<Uuid>,
) -> Result<StatusCode, ApiError> {
    if rider_id == user.user_id {
        return Err(ApiError::InvalidRequest);
    }
    let mut transaction = state.database.begin().await?;
    // Both accounts stay as they are until this is done. Always locking them in the same
    // order means that two riders following each other don't wait for each other forever.
    let active: Vec<Uuid> = sqlx::query_scalar(
        "SELECT id FROM users WHERE id IN ($1, $2) AND deleted_at IS NULL
         ORDER BY id FOR KEY SHARE",
    )
    .bind(user.user_id)
    .bind(rider_id)
    .fetch_all(&mut *transaction)
    .await?;
    if !active.contains(&user.user_id) {
        return Err(ApiError::NotLoggedIn);
    }
    if !active.contains(&rider_id) || is_blocked(&mut transaction, user.user_id, rider_id).await? {
        return Err(ApiError::NotFound);
    }
    let added = sqlx::query(
        "INSERT INTO follows (follower_id, followed_id) VALUES ($1, $2) ON CONFLICT DO NOTHING",
    )
    .bind(user.user_id)
    .bind(rider_id)
    .execute(&mut *transaction)
    .await?;
    transaction.commit().await?;
    if added.rows_affected() > 0 {
        let name: Option<String> = sqlx::query_scalar("SELECT name FROM users WHERE id = $1")
            .bind(user.user_id)
            .fetch_one(&state.database)
            .await?;
        let notification = Notification {
            opens: Opens::Rider(user.user_id),
            kind: Kind::Followers,
            title: format!("{} follows you", name.as_deref().unwrap_or("A rider")),
            body: "Tap to see their profile".to_owned(),
            id: user.user_id,
        };
        state
            .push
            .send_once_an_hour(&state.database, rider_id, notification);
    }
    Ok(StatusCode::NO_CONTENT)
}

/// `DELETE /riders/{id}/follow`
pub async fn unfollow(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart(rider_id): PathPart<Uuid>,
) -> Result<StatusCode, ApiError> {
    sqlx::query("DELETE FROM follows WHERE follower_id = $1 AND followed_id = $2")
        .bind(user.user_id)
        .bind(rider_id)
        .execute(&state.database)
        .await?;
    Ok(StatusCode::NO_CONTENT)
}

/// `GET /me/following`: latest first, 500 at most.
pub async fn following(
    State(state): State<AppState>,
    user: CurrentUser,
) -> Result<Json<Vec<RiderName>>, ApiError> {
    let riders = sqlx::query_as(
        "SELECT u.id AS user_id, u.name, u.username, u.photo_url, u.photo_id
         FROM follows f JOIN users u ON u.id = f.followed_id
         WHERE f.follower_id = $1 ORDER BY f.created_at DESC, u.id LIMIT 500",
    )
    .bind(user.user_id)
    .fetch_all(&state.database)
    .await?;
    Ok(Json(riders))
}

/// `GET /me/followers`: so riders know who sees their public rides first.
pub async fn followers(
    State(state): State<AppState>,
    user: CurrentUser,
) -> Result<Json<Vec<RiderName>>, ApiError> {
    let riders = sqlx::query_as(
        "SELECT u.id AS user_id, u.name, u.username, u.photo_url, u.photo_id
         FROM follows f JOIN users u ON u.id = f.follower_id
         WHERE f.followed_id = $1 ORDER BY f.created_at DESC, u.id LIMIT 500",
    )
    .bind(user.user_id)
    .fetch_all(&state.database)
    .await?;
    Ok(Json(riders))
}

/// `GET /me/following/rides`: upcoming public rides of the riders I follow.
pub async fn followed_rides(
    State(state): State<AppState>,
    user: CurrentUser,
) -> Result<Json<Vec<Summary>>, ApiError> {
    Ok(Json(
        view::list_followed(&state.database, user.user_id).await?,
    ))
}

/// True if either of the two blocked the other.
async fn is_blocked(connection: &mut PgConnection, a: Uuid, b: Uuid) -> sqlx::Result<bool> {
    sqlx::query_scalar(
        "SELECT EXISTS (SELECT FROM blocks
                        WHERE (blocker_id, blocked_id) IN (($1, $2), ($2, $1)))",
    )
    .bind(a)
    .bind(b)
    .fetch_one(connection)
    .await
}

/// Part of blocking: the two no longer follow each other, and are no longer in clubs that
/// one of them owns.
pub async fn separate(connection: &mut PgConnection, me: Uuid, other: Uuid) -> sqlx::Result<()> {
    for sql in [
        "DELETE FROM follows WHERE (follower_id, followed_id) IN (($1, $2), ($2, $1))",
        // In my club they are removed, and can't ask again.
        "UPDATE club_members m SET status = 'removed' FROM clubs c
         WHERE c.id = m.club_id AND c.owner_id = $1 AND m.user_id = $2",
        "DELETE FROM club_members m USING clubs c
         WHERE c.id = m.club_id AND c.owner_id = $2 AND m.user_id = $1",
    ] {
        sqlx::query(sql)
            .bind(me)
            .bind(other)
            .execute(&mut *connection)
            .await?;
    }
    Ok(())
}

/// Part of deleting an account. A club goes to its longest member, or is deleted if nobody
/// else is in it.
pub async fn leave_everything(connection: &mut PgConnection, user_id: Uuid) -> sqlx::Result<()> {
    for sql in [
        "DELETE FROM follows WHERE follower_id = $1 OR followed_id = $1",
        "UPDATE clubs c SET owner_id = next.user_id
         FROM (SELECT DISTINCT ON (m.club_id) m.club_id, m.user_id
               FROM club_members m JOIN clubs mine ON mine.id = m.club_id
               WHERE mine.owner_id = $1 AND m.user_id <> $1 AND m.status = 'approved'
               ORDER BY m.club_id, m.joined_at, m.user_id) next
         WHERE next.club_id = c.id",
        "DELETE FROM clubs WHERE owner_id = $1",
        "DELETE FROM club_members WHERE user_id = $1",
        "DELETE FROM posts WHERE author_id = $1",
        "DELETE FROM post_comments WHERE author_id = $1",
        "DELETE FROM post_likes WHERE user_id = $1",
        "DELETE FROM photos WHERE owner_id = $1",
        "DELETE FROM ride_invites WHERE user_id = $1",
    ] {
        sqlx::query(sql)
            .bind(user_id)
            .execute(&mut *connection)
            .await?;
    }
    Ok(())
}
