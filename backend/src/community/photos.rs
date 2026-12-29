//! Photos of posts and profiles. The phone sends them small, as JPEG.

use crate::app::AppState;
use crate::auth::access::CurrentUser;
use crate::error::{ApiError, JsonBody, PathPart};
use axum::Json;
use axum::body::Bytes;
use axum::extract::State;
use axum::extract::rejection::BytesRejection;
use axum::http::{StatusCode, header};
use axum::response::IntoResponse;
use serde::{Deserialize, Serialize};
use sqlx::{PgConnection, PgPool};
use uuid::Uuid;

const MAX_BYTES: usize = 1_500_000;
const MAX_PHOTOS_PER_DAY: i64 = 60;

#[derive(Serialize)]
pub struct NewPhoto {
    id: Uuid,
}

#[derive(Deserialize)]
pub struct ProfilePhoto {
    photo_id: Uuid,
}

/// `POST /photos`: the body is the JPEG itself. A photo that isn't used is deleted after a day.
pub async fn upload(
    State(state): State<AppState>,
    user: CurrentUser,
    body: Result<Bytes, BytesRejection>,
) -> Result<(StatusCode, Json<NewPhoto>), ApiError> {
    let image = body.map_err(|_| ApiError::InvalidRequest)?;
    if image.len() > MAX_BYTES {
        return Err(ApiError::InvalidRequest);
    }
    let image = without_hidden_details(&image).ok_or(ApiError::InvalidRequest)?;
    let recent: i64 = sqlx::query_scalar(
        "SELECT count(*) FROM photos
         WHERE owner_id = $1 AND created_at > now() - interval '1 day'",
    )
    .bind(user.user_id)
    .fetch_one(&state.database)
    .await?;
    if recent >= MAX_PHOTOS_PER_DAY {
        return Err(ApiError::TooManyPosts);
    }
    let id = sqlx::query_scalar(
        "INSERT INTO photos (owner_id, image)
         SELECT id, $2 FROM users WHERE id = $1 AND deleted_at IS NULL RETURNING id",
    )
    .bind(user.user_id)
    .bind(image)
    .fetch_optional(&state.database)
    .await?
    .ok_or(ApiError::NotLoggedIn)?;
    Ok((StatusCode::CREATED, Json(NewPhoto { id })))
}

/// `GET /photos/{id}`: for anyone who is logged in and got the ID from a post or a profile.
pub async fn show(
    State(state): State<AppState>,
    _user: CurrentUser,
    PathPart(photo_id): PathPart<Uuid>,
) -> Result<impl IntoResponse, ApiError> {
    let image: Vec<u8> = sqlx::query_scalar("SELECT image FROM photos WHERE id = $1")
        .bind(photo_id)
        .fetch_optional(&state.database)
        .await?
        .ok_or(ApiError::NotFound)?;
    // A photo never changes, so the phone can keep it for a week.
    let headers = [
        (header::CONTENT_TYPE, "image/jpeg"),
        (header::CACHE_CONTROL, "private, max-age=604800, immutable"),
        (header::X_CONTENT_TYPE_OPTIONS, "nosniff"),
    ];
    Ok((headers, image))
}

/// `PUT /me/photo`: one of my uploaded photos becomes my profile photo.
pub async fn set_mine(
    State(state): State<AppState>,
    user: CurrentUser,
    JsonBody(photo): JsonBody<ProfilePhoto>,
) -> Result<StatusCode, ApiError> {
    let mut connection = state.database.acquire().await?;
    check_mine(&mut connection, user.user_id, photo.photo_id).await?;
    sqlx::query("UPDATE users SET photo_id = $2 WHERE id = $1 AND deleted_at IS NULL")
        .bind(user.user_id)
        .bind(photo.photo_id)
        .execute(&mut *connection)
        .await?;
    Ok(StatusCode::NO_CONTENT)
}

/// `DELETE /me/photo`: back to the helmet.
pub async fn remove_mine(
    State(state): State<AppState>,
    user: CurrentUser,
) -> Result<StatusCode, ApiError> {
    sqlx::query("UPDATE users SET photo_id = NULL WHERE id = $1")
        .bind(user.user_id)
        .execute(&state.database)
        .await?;
    Ok(StatusCode::NO_CONTENT)
}

/// The photo must be the rider's own.
pub async fn check_mine(
    connection: &mut PgConnection,
    user_id: Uuid,
    photo_id: Uuid,
) -> Result<(), ApiError> {
    let found: Option<Uuid> =
        sqlx::query_scalar("SELECT id FROM photos WHERE id = $1 AND owner_id = $2 FOR KEY SHARE")
            .bind(photo_id)
            .bind(user_id)
            .fetch_optional(connection)
            .await?;
    found.map(|_| ()).ok_or(ApiError::NotFound)
}

/// Photos of deleted posts, replaced profile photos, and ones that were never used.
pub async fn delete_unused(database: &PgPool) -> sqlx::Result<()> {
    sqlx::query(
        "DELETE FROM photos p WHERE p.created_at < now() - interval '1 day'
           AND NOT EXISTS (SELECT FROM posts WHERE photo_id = p.id)
           AND NOT EXISTS (SELECT FROM users WHERE photo_id = p.id)",
    )
    .execute(database)
    .await?;
    Ok(())
}

/// Copies a JPEG without the parts that can hold where and when it was taken. Our app already
/// leaves them out, but the server must not depend on that. Nothing if it isn't a JPEG.
fn without_hidden_details(image: &[u8]) -> Option<Vec<u8>> {
    let mut clean = image
        .strip_prefix(&[0xff, 0xd8])
        .map(|_| vec![0xff, 0xd8])?;
    let mut at = 2;
    loop {
        let [0xff, marker] = *image.get(at..at + 2)? else {
            return None;
        };
        if marker == 0xd9 {
            // The end. Some phones hide a second picture behind it.
            clean.extend([0xff, 0xd9]);
            return Some(clean);
        }
        let length = usize::from(u16::from_be_bytes(
            image.get(at + 2..at + 4)?.try_into().ok()?,
        ));
        let mut end = at + 2 + length;
        let part = image.get(at..end)?;
        let is_kept = match marker {
            // Colours, and nothing else that uses the same kind of part.
            0xe2 => part.get(4..)?.starts_with(b"ICC_PROFILE\0"),
            0xe1 | 0xe3..=0xed | 0xef | 0xfe => false,
            _ => true,
        };
        if marker == 0xda {
            // The picture itself follows, up to the next real marker.
            while !matches!(image.get(end..end + 2)?, [0xff, next]
                if *next != 0 && !(0xd0..=0xd7).contains(next))
            {
                end += 1;
            }
        }
        if is_kept {
            clean.extend(&image[at..end]);
        }
        at = end;
    }
}

#[cfg(test)]
pub mod tests {
    use super::without_hidden_details;

    /// Not a real picture, but built like one.
    pub fn jpeg(hidden: &[u8]) -> Vec<u8> {
        let part = |marker: u8, body: &[u8]| {
            let length = u16::try_from(body.len() + 2).unwrap().to_be_bytes();
            [&[0xff, marker], &length[..], body].concat()
        };
        [
            &[0xff, 0xd8][..],
            &part(0xe0, b"JFIF\0"),
            &part(0xe1, hidden),
            &part(0xe2, b"ICC_PROFILE\0colours"),
            &part(0xe2, hidden),
            &part(0xfe, hidden),
            &part(0xda, b"scan"),
            &[1, 2, 0xff, 0, 3, 0xff, 0xd0, 4],
            &[0xff, 0xd9],
            hidden,
        ]
        .concat()
    }

    #[test]
    fn hidden_details_are_removed_and_the_picture_stays() {
        let clean = without_hidden_details(&jpeg(b"GPS 19.05")).unwrap();
        assert!(!clean.windows(3).any(|part| part == b"GPS"));
        assert!(clean.windows(7).any(|part| part == b"colours"));
        assert!(clean.ends_with(&[1, 2, 0xff, 0, 3, 0xff, 0xd0, 4, 0xff, 0xd9]));
        // Cleaning it again changes nothing.
        assert_eq!(without_hidden_details(&clean).unwrap(), clean);
    }

    #[test]
    fn anything_else_is_refused() {
        let whole = jpeg(b"x");
        // The last byte is behind the end of the picture.
        for length in 0..whole.len() - 1 {
            assert_eq!(without_hidden_details(&whole[..length]), None, "{length}");
        }
        assert_eq!(without_hidden_details(b"\x89PNG\r\n"), None);
        assert_eq!(without_hidden_details(b"<html>"), None);
    }
}
