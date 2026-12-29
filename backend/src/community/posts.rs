//! Posts with likes and comments. Every logged-in rider can see them, except between two
//! riders of whom one blocked the other.

use super::photos;
use crate::app::AppState;
use crate::auth::access::CurrentUser;
use crate::error::{ApiError, JsonBody, PathPart};
use crate::push::{Kind, Notification, Opens, To};
use crate::{profile, text};
use axum::Json;
use axum::extract::rejection::QueryRejection;
use axum::extract::{Query, State};
use axum::http::StatusCode;
use chrono::{DateTime, Utc};
use serde::{Deserialize, Serialize};
use sqlx::{PgConnection, PgPool};
use uuid::Uuid;

const PAGE: i64 = 20;
const MAX_POSTS_PER_DAY: i64 = 30;
const MAX_COMMENTS_PER_DAY: i64 = 300;

#[derive(Deserialize)]
pub struct NewPost {
    text: Option<String>,
    /// From `POST /photos`.
    photo_id: Option<Uuid>,
    /// A finished ride the author was in.
    ride_id: Option<Uuid>,
}

#[derive(Deserialize)]
pub struct Filter {
    /// Only my own posts and those of riders I follow.
    #[serde(default)]
    following: bool,
    /// Only posts of this rider.
    author: Option<Uuid>,
    /// The ID of the last post of the page before.
    before: Option<Uuid>,
}

#[derive(Serialize, sqlx::FromRow)]
pub struct Post {
    id: Uuid,
    author_id: Uuid,
    author_name: Option<String>,
    author_photo_id: Option<Uuid>,
    text: Option<String>,
    photo_id: Option<Uuid>,
    ride_title: Option<String>,
    /// How far the author rode.
    ride_distance_m: Option<i32>,
    likes: i64,
    comments: i64,
    i_like: bool,
    created_at: DateTime<Utc>,
}

#[derive(Deserialize)]
pub struct NewComment {
    text: String,
}

#[derive(Serialize, sqlx::FromRow)]
pub struct Comment {
    id: Uuid,
    author_id: Uuid,
    author_name: Option<String>,
    author_photo_id: Option<Uuid>,
    text: String,
    created_at: DateTime<Utc>,
}

/// True if the person looking (`$1`) may see what this author wrote.
macro_rules! may_see {
    ($author:literal) => {
        concat!(
            "EXISTS (SELECT FROM users a WHERE a.id = ",
            $author,
            " AND a.suspended_at IS NULL)
             AND NOT EXISTS (SELECT FROM blocks WHERE (blocker_id, blocked_id)
                 IN (($1, ",
            $author,
            "), (",
            $author,
            ", $1)))"
        )
    };
}

pub(crate) use may_see;

macro_rules! select_posts {
    ($rest:literal) => {
        concat!(
            "SELECT p.id, p.author_id, u.name AS author_name, u.photo_id AS author_photo_id,
                 p.text, p.photo_id, r.title AS ride_title, m.distance_m AS ride_distance_m,
                 (SELECT count(*) FROM post_likes WHERE post_id = p.id) AS likes,
                 (SELECT count(*) FROM post_comments c
                  WHERE c.post_id = p.id AND ",
            may_see!("c.author_id"),
            ") AS comments,
                 EXISTS (SELECT FROM post_likes
                         WHERE post_id = p.id AND user_id = $1) AS i_like,
                 p.created_at
             FROM posts p JOIN users u ON u.id = p.author_id
                 LEFT JOIN rides r ON r.id = p.ride_id
                 LEFT JOIN ride_members m ON m.ride_id = r.id AND m.user_id = p.author_id
             WHERE ",
            may_see!("p.author_id"),
            $rest
        )
    };
}

/// `POST /posts`
pub async fn create(
    State(state): State<AppState>,
    user: CurrentUser,
    JsonBody(post): JsonBody<NewPost>,
) -> Result<(StatusCode, Json<Post>), ApiError> {
    let text = post
        .text
        .map(|text| text::clean_lines(&text, 1000))
        .transpose()?;
    if text.is_none() && post.photo_id.is_none() {
        return Err(ApiError::InvalidRequest);
    }
    let mut transaction = state.database.begin().await?;
    profile::require_adult(&mut transaction, user.user_id).await?;
    if let Some(photo_id) = post.photo_id {
        photos::check_mine(&mut transaction, user.user_id, photo_id).await?;
    }
    if let Some(ride_id) = post.ride_id {
        let was_there: bool = sqlx::query_scalar(
            "SELECT EXISTS (SELECT FROM ride_members m JOIN rides r ON r.id = m.ride_id
                 WHERE r.id = $1 AND r.status = 'ended' AND m.user_id = $2
                   AND m.status = 'approved')",
        )
        .bind(ride_id)
        .bind(user.user_id)
        .fetch_one(&mut *transaction)
        .await?;
        if !was_there {
            return Err(ApiError::NotFound);
        }
    }
    let recent: i64 = sqlx::query_scalar(
        "SELECT count(*) FROM posts
         WHERE author_id = $1 AND created_at > now() - interval '1 day'",
    )
    .bind(user.user_id)
    .fetch_one(&mut *transaction)
    .await?;
    if recent >= MAX_POSTS_PER_DAY {
        return Err(ApiError::TooManyPosts);
    }
    // A photo belongs to one post. Sending the same one again is a mistake or a retry.
    let post_id: Option<Uuid> = sqlx::query_scalar(
        "INSERT INTO posts (author_id, text, photo_id, ride_id) VALUES ($1, $2, $3, $4)
         ON CONFLICT (photo_id) DO NOTHING RETURNING id",
    )
    .bind(user.user_id)
    .bind(text)
    .bind(post.photo_id)
    .bind(post.ride_id)
    .fetch_optional(&mut *transaction)
    .await?;
    let post_id = post_id.ok_or(ApiError::InvalidRequest)?;
    transaction.commit().await?;
    let post = load(&state.database, post_id, user.user_id).await?;
    Ok((StatusCode::CREATED, Json(post)))
}

/// `GET /posts`: newest first, 20 at a time.
pub async fn list(
    State(state): State<AppState>,
    user: CurrentUser,
    filter: Result<Query<Filter>, QueryRejection>,
) -> Result<Json<Vec<Post>>, ApiError> {
    let Query(filter) = filter.map_err(|_| ApiError::InvalidRequest)?;
    let posts = sqlx::query_as(select_posts!(
        " AND (NOT $2 OR p.author_id = $1 OR p.author_id IN (
                 SELECT followed_id FROM follows WHERE follower_id = $1))
           AND ($3::uuid IS NULL OR p.author_id = $3)
           AND ($4::uuid IS NULL OR p.id < $4)
         ORDER BY p.id DESC LIMIT $5"
    ))
    .bind(user.user_id)
    .bind(filter.following)
    .bind(filter.author)
    .bind(filter.before)
    .bind(PAGE)
    .fetch_all(&state.database)
    .await?;
    Ok(Json(posts))
}

/// `GET /posts/{id}`
pub async fn show(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart(post_id): PathPart<Uuid>,
) -> Result<Json<Post>, ApiError> {
    Ok(Json(load(&state.database, post_id, user.user_id).await?))
}

async fn load(database: &PgPool, post_id: Uuid, viewer: Uuid) -> Result<Post, ApiError> {
    sqlx::query_as(select_posts!(" AND p.id = $2"))
        .bind(viewer)
        .bind(post_id)
        .fetch_optional(database)
        .await?
        .ok_or(ApiError::NotFound)
}

/// `DELETE /posts/{id}`: only its author.
pub async fn delete(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart(post_id): PathPart<Uuid>,
) -> Result<StatusCode, ApiError> {
    let deleted = sqlx::query("DELETE FROM posts WHERE id = $1 AND author_id = $2")
        .bind(post_id)
        .bind(user.user_id)
        .execute(&state.database)
        .await?;
    if deleted.rows_affected() == 0 {
        return Err(ApiError::NotFound);
    }
    Ok(StatusCode::NO_CONTENT)
}

/// `PUT /posts/{id}/like`: liking twice is fine.
pub async fn like(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart(post_id): PathPart<Uuid>,
) -> Result<StatusCode, ApiError> {
    let mut transaction = state.database.begin().await?;
    lock_visible(&mut transaction, post_id, user.user_id).await?;
    let added = sqlx::query(
        "INSERT INTO post_likes (post_id, user_id) VALUES ($1, $2) ON CONFLICT DO NOTHING",
    )
    .bind(post_id)
    .bind(user.user_id)
    .execute(&mut *transaction)
    .await?;
    transaction.commit().await?;
    if added.rows_affected() > 0 {
        tell_author(&state, post_id, user.user_id, "liked your post", None).await;
    }
    Ok(StatusCode::NO_CONTENT)
}

/// `DELETE /posts/{id}/like`
pub async fn unlike(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart(post_id): PathPart<Uuid>,
) -> Result<StatusCode, ApiError> {
    sqlx::query("DELETE FROM post_likes WHERE post_id = $1 AND user_id = $2")
        .bind(post_id)
        .bind(user.user_id)
        .execute(&state.database)
        .await?;
    Ok(StatusCode::NO_CONTENT)
}

/// `GET /posts/{id}/comments`: the latest 200, oldest first.
pub async fn comments(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart(post_id): PathPart<Uuid>,
) -> Result<Json<Vec<Comment>>, ApiError> {
    load(&state.database, post_id, user.user_id).await?;
    let mut comments: Vec<Comment> = sqlx::query_as(concat!(
        "SELECT c.id, c.author_id, u.name AS author_name, u.photo_id AS author_photo_id,
             c.text, c.created_at
         FROM post_comments c JOIN users u ON u.id = c.author_id
         WHERE c.post_id = $2 AND ",
        may_see!("c.author_id"),
        " ORDER BY c.id DESC LIMIT 200"
    ))
    .bind(user.user_id)
    .bind(post_id)
    .fetch_all(&state.database)
    .await?;
    comments.reverse();
    Ok(Json(comments))
}

/// `POST /posts/{id}/comments`
pub async fn add_comment(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart(post_id): PathPart<Uuid>,
    JsonBody(comment): JsonBody<NewComment>,
) -> Result<StatusCode, ApiError> {
    let text = text::clean_lines(&comment.text, 500)?;
    let mut transaction = state.database.begin().await?;
    profile::require_adult(&mut transaction, user.user_id).await?;
    lock_visible(&mut transaction, post_id, user.user_id).await?;
    let recent: i64 = sqlx::query_scalar(
        "SELECT count(*) FROM post_comments
         WHERE author_id = $1 AND created_at > now() - interval '1 day'",
    )
    .bind(user.user_id)
    .fetch_one(&mut *transaction)
    .await?;
    if recent >= MAX_COMMENTS_PER_DAY {
        return Err(ApiError::TooManyPosts);
    }
    sqlx::query("INSERT INTO post_comments (post_id, author_id, text) VALUES ($1, $2, $3)")
        .bind(post_id)
        .bind(user.user_id)
        .bind(&text)
        .execute(&mut *transaction)
        .await?;
    transaction.commit().await?;
    let news = "commented on your post";
    tell_author(&state, post_id, user.user_id, news, Some(text)).await;
    Ok(StatusCode::CREATED)
}

/// Likes don't have a text, and are only told once an hour for each post.
async fn tell_author(
    state: &AppState,
    post_id: Uuid,
    rider: Uuid,
    news: &str,
    comment: Option<String>,
) {
    let found: sqlx::Result<(Uuid, Option<String>, Option<String>)> = sqlx::query_as(
        "SELECT p.author_id, u.name, p.text FROM posts p, users u WHERE p.id = $1 AND u.id = $2",
    )
    .bind(post_id)
    .bind(rider)
    .fetch_one(&state.database)
    .await;
    // The change is already saved, so a problem here must not look like a failure.
    let Ok((author, name, text)) = found else {
        return;
    };
    if author == rider {
        return;
    }
    let is_like = comment.is_none();
    let body: String = comment.or(text).unwrap_or_default();
    let notification = Notification {
        opens: Opens::Post(post_id),
        kind: Kind::Posts,
        title: format!("{} {news}", name.as_deref().unwrap_or("A rider")),
        body: body.chars().take(150).collect(),
        id: if is_like { post_id } else { Uuid::new_v4() },
    };
    if is_like {
        state
            .push
            .send_once_an_hour(&state.database, author, notification);
    } else {
        state
            .push
            .send(&state.database, To::Rider(author), notification);
    }
}

/// `DELETE /comments/{id}`: its author, or the author of the post.
pub async fn delete_comment(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart(comment_id): PathPart<Uuid>,
) -> Result<StatusCode, ApiError> {
    let deleted = sqlx::query(
        "DELETE FROM post_comments c USING posts p
         WHERE c.id = $1 AND p.id = c.post_id AND $2 IN (c.author_id, p.author_id)",
    )
    .bind(comment_id)
    .bind(user.user_id)
    .execute(&state.database)
    .await?;
    if deleted.rows_affected() == 0 {
        return Err(ApiError::NotFound);
    }
    Ok(StatusCode::NO_CONTENT)
}

/// The post can't be deleted until the transaction ends.
async fn lock_visible(
    connection: &mut PgConnection,
    post_id: Uuid,
    viewer: Uuid,
) -> Result<(), ApiError> {
    let found: Option<Uuid> = sqlx::query_scalar(concat!(
        "SELECT p.id FROM posts p WHERE p.id = $2 AND ",
        may_see!("p.author_id"),
        " FOR KEY SHARE"
    ))
    .bind(viewer)
    .bind(post_id)
    .fetch_optional(connection)
    .await?;
    found.map(|_| ()).ok_or(ApiError::NotFound)
}
