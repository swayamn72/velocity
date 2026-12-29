//! Every way into a ride goes through the host. Invite links and public rides both create a
//! request, and the host approves or declines it. Only riders the host invited personally, see
//! `invites`, are in as soon as they say yes.

use super::check_bike;
use super::join_form::{Answers, JoinForm};
use super::status::lock_as_host;
use super::view::{
    self, Member, Ride, Summary, invited_viewer, not_blocked_by_host, open_to_viewer,
};
use crate::app::AppState;
use crate::auth::access::CurrentUser;
use crate::error::{ApiError, JsonBody, PathPart};
use crate::profile;
use crate::push::{Kind, Notification, Opens, To};
use axum::Json;
use axum::extract::State;
use axum::http::StatusCode;
use serde::Deserialize;
use sqlx::PgConnection;
use sqlx::types::Json as DbJson;
use uuid::Uuid;

#[derive(Deserialize)]
pub struct Join {
    bike_id: Option<Uuid>,
    /// Needed if the ride has a join form.
    #[serde(default)]
    answers: Answers,
}

/// The host sends one of these: `{"status": "approved"}`, `{"role": "sweep"}` or
/// `{"closed_channel": true}`.
#[derive(Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum MemberChange {
    Status(NewStatus),
    Role(NewRole),
    /// Whether they are in the closed channel of the walkie-talkie.
    #[serde(rename = "closed_channel")]
    ClosedChannel(bool),
}

#[derive(Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum NewStatus {
    Approved,
    Declined,
    Removed,
}

#[derive(Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum NewRole {
    Lead,
    Sweep,
    Rider,
}

#[derive(sqlx::FromRow)]
struct RideToJoin {
    id: Uuid,
    status: String,
    max_riders: i32,
    join_form: Option<DbJson<JoinForm>>,
}

/// `GET /invites/{code}`: what someone sees after opening a link, before they ask to join.
pub async fn show_invite(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart(code): PathPart<String>,
) -> Result<Json<Summary>, ApiError> {
    let summary = view::load_by_invite(&state.database, &code, user.user_id).await?;
    Ok(Json(summary))
}

/// `POST /invites/{code}/join`: works for private and public rides.
pub async fn join_by_invite(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart(code): PathPart<String>,
    JsonBody(join): JsonBody<Join>,
) -> Result<Json<Ride>, ApiError> {
    let mut transaction = state.database.begin().await?;
    // The lock makes joins take turns, so the last place can't be given away twice.
    let ride: RideToJoin = sqlx::query_as(concat!(
        "SELECT r.id, r.status, r.max_riders, r.join_form FROM rides r WHERE r.invite_code = $2 AND ",
        not_blocked_by_host!(),
        " FOR NO KEY UPDATE"
    ))
    .bind(user.user_id)
    .bind(code)
    .fetch_optional(&mut *transaction)
    .await?
    .ok_or(ApiError::NotFound)?;
    let result = ask_to_join(&mut transaction, &ride, user.user_id, join).await?;
    transaction.commit().await?;
    tell_host(&state, ride.id, user.user_id, result).await?;

    let ride = view::load(&state.database, ride.id, user.user_id).await?;
    Ok(Json(ride))
}

/// `POST /rides/{id}/join`: for public rides, rides of a club I'm in, and rides I'm invited to.
pub async fn join(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart(ride_id): PathPart<Uuid>,
    JsonBody(join): JsonBody<Join>,
) -> Result<Json<Ride>, ApiError> {
    let mut transaction = state.database.begin().await?;
    let ride: RideToJoin = sqlx::query_as(concat!(
        "SELECT r.id, r.status, r.max_riders, r.join_form FROM rides r
         WHERE r.id = $2 AND (",
        open_to_viewer!(),
        " OR ",
        invited_viewer!(),
        ") AND ",
        not_blocked_by_host!(),
        " FOR NO KEY UPDATE"
    ))
    .bind(user.user_id)
    .bind(ride_id)
    .fetch_optional(&mut *transaction)
    .await?
    .ok_or(ApiError::NotFound)?;
    let result = ask_to_join(&mut transaction, &ride, user.user_id, join).await?;
    transaction.commit().await?;
    tell_host(&state, ride.id, user.user_id, result).await?;

    let ride = view::load(&state.database, ride_id, user.user_id).await?;
    Ok(Json(ride))
}

#[derive(PartialEq)]
enum Joined {
    /// Asked before, or already in.
    NoChange,
    Asked,
    /// The host had invited them.
    In,
}

/// Asking again changes nothing, so a phone with bad signal can safely repeat it.
async fn ask_to_join(
    connection: &mut PgConnection,
    ride: &RideToJoin,
    user_id: Uuid,
    join: Join,
) -> Result<Joined, ApiError> {
    let my_status: Option<String> =
        sqlx::query_scalar("SELECT status FROM ride_members WHERE ride_id = $1 AND user_id = $2")
            .bind(ride.id)
            .bind(user_id)
            .fetch_optional(&mut *connection)
            .await?;
    match my_status.as_deref() {
        Some("requested" | "approved") => return Ok(Joined::NoChange),
        // The host already said no. Only the host can change that.
        Some("declined" | "removed") => return Err(ApiError::CannotJoin),
        _ => {}
    }

    check_open(&ride.status)?;
    profile::require_adult(connection, user_id).await?;
    check_bike(connection, user_id, join.bike_id).await?;
    if count(connection, ride.id).await? >= i64::from(ride.max_riders) {
        return Err(ApiError::RideFull);
    }

    let answers = match &ride.join_form {
        Some(DbJson(form)) => Some(form.check_answers(join.answers)?),
        None => None,
    };

    let is_invited = sqlx::query(
        "DELETE FROM ride_invites WHERE ride_id = $1 AND user_id = $2 AND status = 'open'",
    )
    .bind(ride.id)
    .bind(user_id)
    .execute(&mut *connection)
    .await?
    .rows_affected()
        > 0;

    // The last line matters if the same person asks twice at the same moment.
    let added = sqlx::query(
        "INSERT INTO ride_members (ride_id, user_id, bike_id, answers, status, joined_at)
         VALUES ($1, $2, $3, $4, CASE WHEN $5 THEN 'approved' ELSE 'requested' END,
                 CASE WHEN $5 THEN now() END)
         ON CONFLICT (ride_id, user_id) DO UPDATE SET
             bike_id = excluded.bike_id, answers = excluded.answers, status = excluded.status,
             created_at = now(), joined_at = excluded.joined_at
         WHERE ride_members.status = 'left'",
    )
    .bind(ride.id)
    .bind(user_id)
    .bind(join.bike_id)
    .bind(answers.map(DbJson))
    .bind(is_invited)
    .execute(connection)
    .await?;
    Ok(match (added.rows_affected() > 0, is_invited) {
        (false, _) => Joined::NoChange,
        (true, false) => Joined::Asked,
        (true, true) => Joined::In,
    })
}

async fn tell_host(
    state: &AppState,
    ride_id: Uuid,
    rider_id: Uuid,
    joined: Joined,
) -> Result<(), ApiError> {
    let news = match joined {
        Joined::NoChange => return Ok(()),
        Joined::Asked => "wants to join",
        Joined::In => {
            state.live.members_changed(ride_id);
            "is coming along"
        }
    };
    let (host_id, ride, name): (Uuid, String, Option<String>) = sqlx::query_as(
        "SELECT r.host_id, r.title, u.name FROM rides r, users u WHERE r.id = $1 AND u.id = $2",
    )
    .bind(ride_id)
    .bind(rider_id)
    .fetch_one(&state.database)
    .await?;
    let name = name.unwrap_or_else(|| "A rider".to_owned());
    let notification = Notification {
        opens: Opens::Ride(ride_id),
        kind: Kind::Requests,
        title: format!("{name} {news}"),
        body: ride,
        id: Uuid::new_v4(),
    };
    state
        .push
        .send(&state.database, To::Rider(host_id), notification);
    Ok(())
}

/// `GET /rides/{id}/requests`: who is waiting for the host, longest wait first.
pub async fn requests(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart(ride_id): PathPart<Uuid>,
) -> Result<Json<Vec<Member>>, ApiError> {
    let requests = view::list_requests(&state.database, ride_id, user.user_id).await?;
    Ok(Json(requests))
}

/// `PATCH /rides/{id}/members/{userId}`: the host decides about one person.
pub async fn change(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart((ride_id, member_id)): PathPart<(Uuid, Uuid)>,
    JsonBody(change): JsonBody<MemberChange>,
) -> Result<Json<Ride>, ApiError> {
    if member_id == user.user_id {
        return Err(ApiError::HostCannotLeave);
    }

    // The lock makes approvals take turns, so the last place can't be given away twice.
    let mut transaction = state.database.begin().await?;
    let (ride_status, max_riders) = lock_as_host(&mut transaction, ride_id, user.user_id).await?;
    check_open(&ride_status)?;
    let is_removal = matches!(change, MemberChange::Status(NewStatus::Removed));
    let mut is_newly_in = false;
    let mut closed_channel = None;
    match change {
        MemberChange::Status(status) => {
            let new = set_status(&mut transaction, ride_id, member_id, status, max_riders).await?;
            is_newly_in = new == Some("approved");
        }
        MemberChange::Role(role) => {
            set_role(&mut transaction, ride_id, member_id, role).await?;
        }
        MemberChange::ClosedChannel(is_in) => {
            let changed = sqlx::query(
                "UPDATE ride_members SET in_closed_channel = $3
                 WHERE ride_id = $1 AND user_id = $2 AND status = 'approved'",
            )
            .bind(ride_id)
            .bind(member_id)
            .bind(is_in)
            .execute(&mut *transaction)
            .await?;
            if changed.rows_affected() == 0 {
                return Err(ApiError::NotFound);
            }
            closed_channel = Some(is_in);
        }
    }
    transaction.commit().await?;
    if let Some(is_in) = closed_channel {
        state.live.closed_channel(ride_id, member_id, is_in);
    }
    if is_removal {
        state.live.remove(ride_id, member_id);
    } else {
        state.live.members_changed(ride_id);
    }

    let ride = view::load(&state.database, ride_id, user.user_id).await?;
    if is_newly_in {
        let notification = Notification {
            opens: Opens::Ride(ride_id),
            kind: Kind::Requests,
            title: "You're in".to_owned(),
            body: ride.title().to_owned(),
            id: Uuid::new_v4(),
        };
        state
            .push
            .send(&state.database, To::Rider(member_id), notification);
    }
    Ok(Json(ride))
}

/// Returns the new status, or nothing if it was already like that.
async fn set_status(
    connection: &mut PgConnection,
    ride_id: Uuid,
    member_id: Uuid,
    status: NewStatus,
    max_riders: i32,
) -> Result<Option<&'static str>, ApiError> {
    let current: String = sqlx::query_scalar(
        "SELECT status FROM ride_members WHERE ride_id = $1 AND user_id = $2 FOR UPDATE",
    )
    .bind(ride_id)
    .bind(member_id)
    .fetch_optional(&mut *connection)
    .await?
    .ok_or(ApiError::NotFound)?;

    // The host may change their mind, so someone declined or removed can be approved.
    let new = match (status, current.as_str()) {
        (NewStatus::Approved, "approved")
        | (NewStatus::Declined, "declined")
        | (NewStatus::Removed, "removed") => return Ok(None),
        (NewStatus::Approved, "requested" | "declined" | "removed") => {
            if count(connection, ride_id).await? >= i64::from(max_riders) {
                return Err(ApiError::RideFull);
            }
            "approved"
        }
        (NewStatus::Declined, "requested") => "declined",
        (NewStatus::Removed, "approved") => "removed",
        _ => return Err(ApiError::NotFound),
    };

    sqlx::query(
        "UPDATE ride_members SET status = $3, role = 'rider', in_closed_channel = false,
             answers = CASE WHEN $3 = 'approved' THEN answers END,
             joined_at = CASE WHEN $3 = 'approved' THEN now() ELSE joined_at END
         WHERE ride_id = $1 AND user_id = $2",
    )
    .bind(ride_id)
    .bind(member_id)
    .bind(new)
    .execute(connection)
    .await?;
    Ok(Some(new))
}

/// A ride has one lead and one sweep, so a new one replaces the old one.
async fn set_role(
    connection: &mut PgConnection,
    ride_id: Uuid,
    member_id: Uuid,
    role: NewRole,
) -> Result<(), ApiError> {
    let role = match role {
        NewRole::Lead => "lead",
        NewRole::Sweep => "sweep",
        NewRole::Rider => "rider",
    };
    let changed = sqlx::query(
        "UPDATE ride_members SET role = $3
         WHERE ride_id = $1 AND user_id = $2 AND status = 'approved'",
    )
    .bind(ride_id)
    .bind(member_id)
    .bind(role)
    .execute(&mut *connection)
    .await?;
    if changed.rows_affected() == 0 {
        return Err(ApiError::NotFound);
    }

    if role != "rider" {
        sqlx::query(
            "UPDATE ride_members SET role = 'rider'
             WHERE ride_id = $1 AND user_id <> $2 AND role = $3",
        )
        .bind(ride_id)
        .bind(member_id)
        .bind(role)
        .execute(connection)
        .await?;
    }
    Ok(())
}

/// `POST /rides/{id}/leave`: also takes back a request to join.
pub async fn leave(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart(ride_id): PathPart<Uuid>,
) -> Result<StatusCode, ApiError> {
    let mut transaction = state.database.begin().await?;
    let row: Option<(String, String)> = sqlx::query_as(
        "SELECT r.status, m.role FROM rides r JOIN ride_members m ON m.ride_id = r.id
         WHERE r.id = $1 AND m.user_id = $2 AND m.status IN ('requested', 'approved')
         FOR UPDATE",
    )
    .bind(ride_id)
    .bind(user.user_id)
    .fetch_optional(&mut *transaction)
    .await?;
    let (ride_status, role) = row.ok_or(ApiError::NotFound)?;

    if role == "host" {
        return Err(ApiError::HostCannotLeave);
    }
    check_open(&ride_status)?;
    sqlx::query(
        "UPDATE ride_members SET status = 'left', role = 'rider', answers = NULL
         WHERE ride_id = $1 AND user_id = $2",
    )
    .bind(ride_id)
    .bind(user.user_id)
    .execute(&mut *transaction)
    .await?;
    transaction.commit().await?;
    state.live.remove(ride_id, user.user_id);
    Ok(StatusCode::NO_CONTENT)
}

/// People can come and go until the ride is over.
pub fn check_open(ride_status: &str) -> Result<(), ApiError> {
    match ride_status {
        "scheduled" | "live" => Ok(()),
        _ => Err(ApiError::WrongRideState),
    }
}

/// How many riders are in, including the host.
pub async fn count(connection: &mut PgConnection, ride_id: Uuid) -> sqlx::Result<i64> {
    sqlx::query_scalar(
        "SELECT count(*) FROM ride_members WHERE ride_id = $1 AND status = 'approved'",
    )
    .bind(ride_id)
    .fetch_one(connection)
    .await
}

/// Ten random characters, without ones that look alike, such as 0 and O.
/// There are far too many combinations to guess one.
pub fn new_invite_code() -> String {
    const LETTERS: &[u8] = b"23456789ABCDEFGHJKLMNPQRSTUVWXYZ";
    (0..10)
        .map(|_| char::from(LETTERS[rand::random_range(0..LETTERS.len())]))
        .collect()
}
