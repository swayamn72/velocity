//! Riding clubs. Anyone can find a club, and the owner approves everyone who wants to join.
//! Only members see who is in it and which rides it has.

use crate::app::AppState;
use crate::auth::access::CurrentUser;
use crate::error::{ApiError, JsonBody, PathPart};
use crate::rides::view::{self, Summary};
use crate::{profile, text};
use axum::Json;
use axum::extract::State;
use axum::http::StatusCode;
use serde::{Deserialize, Serialize};
use sqlx::{PgConnection, PgPool};
use uuid::Uuid;

const MAX_OWNED_CLUBS: i64 = 5;
const MAX_MEMBERS: i64 = 500;

#[derive(Serialize, sqlx::FromRow)]
pub struct Club {
    id: Uuid,
    name: String,
    about: Option<String>,
    area: Option<String>,
    owner_id: Uuid,
    owner_name: Option<String>,
    member_count: i64,
    /// Empty if this person never asked to join.
    my_status: Option<String>,
    /// Only for the owner: how many people are waiting for an answer.
    request_count: Option<i64>,
}

/// To create or edit a club. An empty `about` or `area` clears it.
#[derive(Deserialize)]
pub struct ClubInfo {
    name: String,
    about: Option<String>,
    area: Option<String>,
}

#[derive(Deserialize)]
pub struct Search {
    name: String,
}

#[derive(Serialize, sqlx::FromRow)]
pub struct ClubMember {
    user_id: Uuid,
    name: Option<String>,
    photo_url: Option<String>,
    status: String,
}

#[derive(Deserialize)]
pub struct MemberChange {
    status: NewStatus,
}

#[derive(Deserialize, Clone, Copy, PartialEq)]
#[serde(rename_all = "lowercase")]
enum NewStatus {
    Approved,
    /// Also says no to a request.
    Removed,
}

/// The start of every club query. `$1` is always the person looking, and clubs of someone
/// they blocked, or who blocked them, are left out.
macro_rules! select_clubs {
    ($rest:expr) => {
        concat!(
            "SELECT c.id, c.name, c.about, c.area, c.owner_id, owner.name AS owner_name,
                 (SELECT count(*) FROM club_members m
                  WHERE m.club_id = c.id AND m.status = 'approved') AS member_count,
                 me.status AS my_status,
                 CASE WHEN c.owner_id = $1 THEN
                     (SELECT count(*) FROM club_members m
                      WHERE m.club_id = c.id AND m.status = 'requested') END AS request_count
             FROM clubs c
             JOIN users owner ON owner.id = c.owner_id
             LEFT JOIN club_members me ON me.club_id = c.id AND me.user_id = $1
             WHERE c.owner_id <> ALL (ARRAY(
                 SELECT blocked_id FROM blocks WHERE blocker_id = $1
                 UNION ALL
                 SELECT blocker_id FROM blocks WHERE blocked_id = $1)) AND ",
            $rest
        )
    };
}

impl ClubInfo {
    fn check(self) -> Result<Self, ApiError> {
        Ok(Self {
            name: text::clean(&self.name, 50)?,
            about: optional(self.about, |about| text::clean_lines(about, 1000))?,
            area: optional(self.area, |area| text::clean(area, 100))?,
        })
    }
}

fn optional(
    text: Option<String>,
    clean: impl Fn(&str) -> Result<String, ApiError>,
) -> Result<Option<String>, ApiError> {
    text.filter(|text| !text.trim().is_empty())
        .map(|text| clean(&text))
        .transpose()
}

async fn load(database: &PgPool, club_id: Uuid, viewer: Uuid) -> Result<Json<Club>, ApiError> {
    sqlx::query_as(select_clubs!("c.id = $2"))
        .bind(viewer)
        .bind(club_id)
        .fetch_optional(database)
        .await?
        .map(Json)
        .ok_or(ApiError::NotFound)
}

/// `POST /clubs`
pub async fn create(
    State(state): State<AppState>,
    user: CurrentUser,
    JsonBody(info): JsonBody<ClubInfo>,
) -> Result<(StatusCode, Json<Club>), ApiError> {
    let info = info.check()?;
    let mut transaction = state.database.begin().await?;
    profile::require_adult(&mut transaction, user.user_id).await?;
    let owned: i64 = sqlx::query_scalar("SELECT count(*) FROM clubs WHERE owner_id = $1")
        .bind(user.user_id)
        .fetch_one(&mut *transaction)
        .await?;
    if owned >= MAX_OWNED_CLUBS {
        return Err(ApiError::TooManyClubs);
    }
    let club_id: Uuid = sqlx::query_scalar(
        "WITH club AS (
             INSERT INTO clubs (owner_id, name, about, area) VALUES ($1, $2, $3, $4) RETURNING id)
         INSERT INTO club_members (club_id, user_id, status, joined_at)
         SELECT id, $1, 'approved', now() FROM club RETURNING club_id",
    )
    .bind(user.user_id)
    .bind(info.name)
    .bind(info.about)
    .bind(info.area)
    .fetch_one(&mut *transaction)
    .await?;
    transaction.commit().await?;
    let club = load(&state.database, club_id, user.user_id).await?;
    Ok((StatusCode::CREATED, club))
}

/// `GET /clubs/{id}`
pub async fn show(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart(club_id): PathPart<Uuid>,
) -> Result<Json<Club>, ApiError> {
    load(&state.database, club_id, user.user_id).await
}

/// `PUT /clubs/{id}`: the owner changes the club's description.
pub async fn edit(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart(club_id): PathPart<Uuid>,
    JsonBody(info): JsonBody<ClubInfo>,
) -> Result<Json<Club>, ApiError> {
    let info = info.check()?;
    let changed = sqlx::query(
        "UPDATE clubs SET name = $3, about = $4, area = $5 WHERE id = $1 AND owner_id = $2",
    )
    .bind(club_id)
    .bind(user.user_id)
    .bind(info.name)
    .bind(info.about)
    .bind(info.area)
    .execute(&state.database)
    .await?;
    if changed.rows_affected() == 0 {
        return Err(ApiError::NotFound);
    }
    load(&state.database, club_id, user.user_id).await
}

/// `DELETE /clubs/{id}`: its rides stay, but no longer belong to a club.
pub async fn delete(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart(club_id): PathPart<Uuid>,
) -> Result<StatusCode, ApiError> {
    let deleted = sqlx::query("DELETE FROM clubs WHERE id = $1 AND owner_id = $2")
        .bind(club_id)
        .bind(user.user_id)
        .execute(&state.database)
        .await?;
    if deleted.rows_affected() == 0 {
        return Err(ApiError::NotFound);
    }
    Ok(StatusCode::NO_CONTENT)
}

/// `GET /me/clubs`: the clubs I'm in or asked to join.
pub async fn mine(
    State(state): State<AppState>,
    user: CurrentUser,
) -> Result<Json<Vec<Club>>, ApiError> {
    let clubs = sqlx::query_as(select_clubs!(
        "me.status IN ('approved', 'requested') ORDER BY lower(c.name), c.id LIMIT 100"
    ))
    .bind(user.user_id)
    .fetch_all(&state.database)
    .await?;
    Ok(Json(clubs))
}

/// `POST /clubs/search`: clubs with this text in their name, the largest first.
pub async fn search(
    State(state): State<AppState>,
    user: CurrentUser,
    JsonBody(search): JsonBody<Search>,
) -> Result<Json<Vec<Club>>, ApiError> {
    // % and _ have a special meaning in the query, so they are marked as normal letters.
    let name = text::clean(&search.name, 50)?
        .replace('\\', "\\\\")
        .replace('%', "\\%")
        .replace('_', "\\_");
    let clubs = sqlx::query_as(select_clubs!(
        "c.name ILIKE '%' || $2 || '%' ORDER BY member_count DESC, c.id LIMIT 50"
    ))
    .bind(user.user_id)
    .bind(name)
    .fetch_all(&state.database)
    .await?;
    Ok(Json(clubs))
}

/// `POST /clubs/{id}/join`: asking twice changes nothing.
pub async fn join(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart(club_id): PathPart<Uuid>,
) -> Result<Json<Club>, ApiError> {
    let Json(club) = load(&state.database, club_id, user.user_id).await?;
    if club.my_status.as_deref() == Some("removed") {
        return Err(ApiError::CannotJoin);
    }
    let mut transaction = state.database.begin().await?;
    profile::require_adult(&mut transaction, user.user_id).await?;
    // Selecting from `clubs` means nothing happens if it was deleted a moment ago.
    sqlx::query(
        "INSERT INTO club_members (club_id, user_id)
         SELECT id, $2 FROM clubs WHERE id = $1 FOR KEY SHARE
         ON CONFLICT DO NOTHING",
    )
    .bind(club_id)
    .bind(user.user_id)
    .execute(&mut *transaction)
    .await?;
    transaction.commit().await?;
    load(&state.database, club_id, user.user_id).await
}

/// `POST /clubs/{id}/leave`: also takes back a request.
pub async fn leave(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart(club_id): PathPart<Uuid>,
) -> Result<StatusCode, ApiError> {
    let mut transaction = state.database.begin().await?;
    if lock(&mut transaction, club_id).await? == user.user_id {
        return Err(ApiError::HostCannotLeave);
    }
    let left = sqlx::query(
        "DELETE FROM club_members
         WHERE club_id = $1 AND user_id = $2 AND status IN ('requested', 'approved')",
    )
    .bind(club_id)
    .bind(user.user_id)
    .execute(&mut *transaction)
    .await?;
    if left.rows_affected() == 0 {
        return Err(ApiError::NotFound);
    }
    transaction.commit().await?;
    Ok(StatusCode::NO_CONTENT)
}

/// `GET /clubs/{id}/members`: the owner also sees who is waiting, and they come first.
pub async fn members(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart(club_id): PathPart<Uuid>,
) -> Result<Json<Vec<ClubMember>>, ApiError> {
    check_member(&state.database, club_id, user.user_id).await?;
    let members = sqlx::query_as(
        "SELECT m.user_id, u.name, u.photo_url, m.status
         FROM club_members m JOIN users u ON u.id = m.user_id JOIN clubs c ON c.id = m.club_id
         WHERE m.club_id = $1
           AND (m.status = 'approved' OR (m.status = 'requested' AND c.owner_id = $2))
         ORDER BY m.status = 'approved', m.joined_at, m.created_at, m.user_id LIMIT 600",
    )
    .bind(club_id)
    .bind(user.user_id)
    .fetch_all(&state.database)
    .await?;
    Ok(Json(members))
}

/// `PATCH /clubs/{id}/members/{userId}`: the owner approves or removes someone.
pub async fn change_member(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart((club_id, member_id)): PathPart<(Uuid, Uuid)>,
    JsonBody(change): JsonBody<MemberChange>,
) -> Result<Json<Club>, ApiError> {
    // The lock makes approvals take turns, so the club can't get too big.
    let mut transaction = state.database.begin().await?;
    if lock(&mut transaction, club_id).await? != user.user_id {
        return Err(ApiError::NotFound);
    }
    if member_id == user.user_id {
        return Err(ApiError::HostCannotLeave);
    }
    let changed = if change.status == NewStatus::Approved {
        let count: i64 = sqlx::query_scalar(
            "SELECT count(*) FROM club_members WHERE club_id = $1 AND status = 'approved'",
        )
        .bind(club_id)
        .fetch_one(&mut *transaction)
        .await?;
        if count >= MAX_MEMBERS {
            return Err(ApiError::ClubFull);
        }
        "UPDATE club_members SET status = 'approved', joined_at = COALESCE(joined_at, now())
         WHERE club_id = $1 AND user_id = $2"
    } else {
        "UPDATE club_members SET status = 'removed', joined_at = NULL
         WHERE club_id = $1 AND user_id = $2"
    };
    let changed = sqlx::query(changed)
        .bind(club_id)
        .bind(member_id)
        .execute(&mut *transaction)
        .await?;
    if changed.rows_affected() == 0 {
        return Err(ApiError::NotFound);
    }
    transaction.commit().await?;
    load(&state.database, club_id, user.user_id).await
}

/// `GET /clubs/{id}/rides`: what is planned or on the road, soonest first.
pub async fn rides(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart(club_id): PathPart<Uuid>,
) -> Result<Json<Vec<Summary>>, ApiError> {
    check_member(&state.database, club_id, user.user_id).await?;
    let rides = view::list_club(&state.database, club_id, user.user_id).await?;
    Ok(Json(rides))
}

/// For anyone but a member, the inside of a club is "not found".
pub async fn check_member(
    database: impl sqlx::PgExecutor<'_>,
    club_id: Uuid,
    user_id: Uuid,
) -> Result<(), ApiError> {
    let found: Option<Uuid> = sqlx::query_scalar(
        "SELECT club_id FROM club_members
         WHERE club_id = $1 AND user_id = $2 AND status = 'approved'",
    )
    .bind(club_id)
    .bind(user_id)
    .fetch_optional(database)
    .await?;
    found.map(|_| ()).ok_or(ApiError::NotFound)
}

/// Returns the owner, and makes other changes to the members wait.
async fn lock(connection: &mut PgConnection, club_id: Uuid) -> Result<Uuid, ApiError> {
    sqlx::query_scalar("SELECT owner_id FROM clubs WHERE id = $1 FOR UPDATE")
        .bind(club_id)
        .fetch_optional(connection)
        .await?
        .ok_or(ApiError::NotFound)
}
