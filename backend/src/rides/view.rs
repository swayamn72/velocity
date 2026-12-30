use super::join_form::{Answers, JoinForm};
use super::{Place, stops};
use crate::error::ApiError;
use chrono::{DateTime, Utc};
use serde::Serialize;
use sqlx::PgPool;
use sqlx::types::Json;
use uuid::Uuid;

/// What anyone who may see the ride can know. It has no exact places.
#[derive(Serialize, sqlx::FromRow)]
pub struct Summary {
    pub id: Uuid,
    title: String,
    status: String,
    visibility: String,
    start_area: Option<String>,
    end_area: Option<String>,
    pub starts_at: DateTime<Utc>,
    started_at: Option<DateTime<Utc>>,
    ended_at: Option<DateTime<Utc>>,
    max_riders: i32,
    /// Where it goes, for the map. It can be off by a few kilometres on purpose, because the
    /// exact place is only for riders who are in the ride.
    end_lat: f64,
    end_lng: f64,
    /// How long the road is. Empty until someone in the ride has opened it.
    road_km: Option<i32>,
    pace: String,
    experience: String,
    min_engine_cc: i32,
    /// What the host asks riders who want to join. Empty if nothing.
    join_form: Option<Json<JoinForm>>,
    rider_count: i64,
    host_id: Uuid,
    /// Empty if the host deleted their account.
    host_name: Option<String>,
    host_photo_url: Option<String>,
    club_id: Option<Uuid>,
    club_name: Option<String>,
    /// Empty if this person never asked to join.
    my_status: Option<String>,
    my_role: Option<String>,
    /// The host invited this person, who hasn't answered yet.
    invited: bool,
}

/// A summary, plus the private details if this person is in the ride.
#[derive(Serialize)]
pub struct Ride {
    #[serde(flatten)]
    summary: Summary,
    details: Option<Details>,
}

impl Ride {
    pub fn title(&self) -> &str {
        &self.summary.title
    }
}

/// Only for the host and approved riders.
#[derive(Serialize)]
struct Details {
    start: Place,
    end: Place,
    stops: Vec<Place>,
    /// Where the group should meet. Only while the ride is live.
    regroup: Option<Place>,
    /// Only for the host, who decides who gets the link.
    invite_code: Option<String>,
    /// Only for the host: how many people are waiting for an answer.
    request_count: Option<i64>,
    members: Vec<Member>,
}

#[derive(Serialize, sqlx::FromRow)]
pub struct Member {
    user_id: Uuid,
    name: Option<String>,
    photo_url: Option<String>,
    photo_id: Option<Uuid>,
    role: String,
    bike_make: Option<String>,
    bike_model: Option<String>,
    /// How far they rode. Empty until their phone has sent it.
    distance_m: Option<i32>,
    /// Only for riders who are in the closed channel themselves.
    in_closed_channel: Option<bool>,
    /// What they filled in when they asked to join. Only for the host.
    answers: Option<Json<Answers>>,
}

/// The start of every summary query. `$1` is always the person looking.
macro_rules! select_summary {
    ($more_columns:expr, $($rest:expr),+) => {
        concat!(
            "SELECT r.id, r.title, r.status, r.visibility, r.start_area, r.end_area,
                 r.starts_at, r.started_at, r.ended_at, r.max_riders,
                 ST_Y(ST_SnapToGrid(r.end_point::geometry, 0.05)) AS end_lat,
                 ST_X(ST_SnapToGrid(r.end_point::geometry, 0.05)) AS end_lng,
                 (SELECT round((road.route->>'meters')::float8 / 1000)::int
                  FROM ride_routes road WHERE road.ride_id = r.id) AS road_km,
                 r.pace, r.experience, r.min_engine_cc, r.join_form,
                 (SELECT count(*) FROM ride_members m
                  WHERE m.ride_id = r.id AND m.status = 'approved') AS rider_count,
                 host.id AS host_id, host.name AS host_name, host.photo_url AS host_photo_url,
                 r.club_id, club.name AS club_name,
                 me.status AS my_status,
                 CASE WHEN me.status = 'approved' THEN me.role END AS my_role,
                 EXISTS (SELECT FROM ride_invites i WHERE i.ride_id = r.id
                         AND i.user_id = $1 AND i.status = 'open') AS invited",
            $more_columns,
            " FROM rides r
             JOIN users host ON host.id = r.host_id
             LEFT JOIN clubs club ON club.id = r.club_id
             LEFT JOIN ride_members me ON me.ride_id = r.id AND me.user_id = $1 ",
            $($rest),+
        )
    };
}
pub(super) use select_summary;

/// True unless the host blocked the person looking (`$1`), or the other way round.
/// The database makes the list once per query, not once per ride.
macro_rules! not_blocked_by_host {
    () => {
        "r.host_id <> ALL (ARRAY(
             SELECT blocked_id FROM blocks WHERE blocker_id = $1
             UNION ALL
             SELECT blocker_id FROM blocks WHERE blocked_id = $1))"
    };
}
pub(super) use not_blocked_by_host;

/// True for a public ride, for a ride of a club that the person looking (`$1`) is in, and for
/// a ride that is open to followers if they follow the host.
macro_rules! open_to_viewer {
    () => {
        "(r.visibility = 'public' OR EXISTS (
             SELECT FROM club_members cm
             WHERE cm.club_id = r.club_id AND cm.user_id = $1 AND cm.status = 'approved')
          OR (r.visibility = 'followers' AND EXISTS (
             SELECT FROM follows f WHERE f.followed_id = r.host_id AND f.follower_id = $1)))"
    };
}
pub(super) use open_to_viewer;

/// True if the host invited the person looking (`$1`).
macro_rules! invited_viewer {
    () => {
        "EXISTS (SELECT FROM ride_invites i
                 WHERE i.ride_id = r.id AND i.user_id = $1 AND i.status = 'open')"
    };
}
pub(super) use invited_viewer;

/// Shows a ride to one person. This is the one place that decides who sees what:
/// - riders in the ride see everything
/// - people who asked to join or are invited, members of the ride's club, followers of the host if the
///   ride is open to them, and anyone for a public ride, see the summary
/// - for everyone else the ride is "not found", so they can't even tell that it exists
pub async fn load(database: &PgPool, ride_id: Uuid, viewer: Uuid) -> Result<Ride, ApiError> {
    let summary: Summary = sqlx::query_as(select_summary!(
        "",
        "WHERE r.id = $2 AND (me.status IN ('approved', 'requested')
             OR ((",
        open_to_viewer!(),
        " OR ",
        invited_viewer!(),
        ") AND ",
        not_blocked_by_host!(),
        "))"
    ))
    .bind(viewer)
    .bind(ride_id)
    .fetch_optional(database)
    .await?
    .ok_or(ApiError::NotFound)?;

    let details = if summary.my_status.as_deref() == Some("approved") {
        Some(load_details(database, &summary, viewer).await?)
    } else {
        None
    };
    Ok(Ride { summary, details })
}

pub async fn load_by_invite(
    database: &PgPool,
    invite_code: &str,
    viewer: Uuid,
) -> Result<Summary, ApiError> {
    sqlx::query_as(select_summary!(
        "",
        "WHERE r.invite_code = $2 AND ",
        not_blocked_by_host!()
    ))
    .bind(viewer)
    .bind(invite_code)
    .fetch_optional(database)
    .await?
    .ok_or(ApiError::NotFound)
}

pub async fn list_mine(database: &PgPool, viewer: Uuid) -> sqlx::Result<Vec<Summary>> {
    sqlx::query_as(select_summary!(
        "",
        "WHERE me.status IN ('approved', 'requested') ORDER BY r.starts_at DESC, r.id LIMIT 100"
    ))
    .bind(viewer)
    .fetch_all(database)
    .await
}

/// Rides this person is invited to, soonest first.
pub async fn list_invited(database: &PgPool, viewer: Uuid) -> sqlx::Result<Vec<Summary>> {
    sqlx::query_as(select_summary!(
        "",
        "WHERE r.status IN ('scheduled', 'live') AND ",
        invited_viewer!(),
        " AND ",
        not_blocked_by_host!(),
        " ORDER BY r.starts_at, r.id LIMIT 50"
    ))
    .bind(viewer)
    .fetch_all(database)
    .await
}

/// Upcoming rides of the riders this person follows, soonest first.
pub async fn list_followed(database: &PgPool, viewer: Uuid) -> sqlx::Result<Vec<Summary>> {
    // A block also ends following, so there is no need to check for it here.
    sqlx::query_as(select_summary!(
        "",
        "WHERE r.host_id IN (SELECT followed_id FROM follows WHERE follower_id = $1)
           AND r.visibility IN ('public', 'followers') AND r.status = 'scheduled'
           AND (me.status IS NULL OR me.status NOT IN ('declined', 'removed'))
         ORDER BY r.starts_at, r.id LIMIT 50"
    ))
    .bind(viewer)
    .fetch_all(database)
    .await
}

/// Rides of a club that aren't over. The caller checks that this person is a member.
pub async fn list_club(
    database: &PgPool,
    club_id: Uuid,
    viewer: Uuid,
) -> sqlx::Result<Vec<Summary>> {
    sqlx::query_as(select_summary!(
        "",
        "WHERE r.club_id = $2 AND r.status IN ('scheduled', 'live') AND ",
        not_blocked_by_host!(),
        " ORDER BY r.starts_at, r.id LIMIT 100"
    ))
    .bind(viewer)
    .bind(club_id)
    .fetch_all(database)
    .await
}

async fn load_details(
    database: &PgPool,
    summary: &Summary,
    viewer: Uuid,
) -> Result<Details, ApiError> {
    #[derive(sqlx::FromRow)]
    struct Row {
        start_lat: f64,
        start_lng: f64,
        start_name: String,
        end_lat: f64,
        end_lng: f64,
        end_name: String,
        regroup_lat: Option<f64>,
        regroup_lng: Option<f64>,
        regroup_name: Option<String>,
        invite_code: String,
        request_count: i64,
    }
    let row: Row = sqlx::query_as(
        "SELECT ST_Y(start_point::geometry) AS start_lat, ST_X(start_point::geometry) AS start_lng,
             start_name,
             ST_Y(end_point::geometry) AS end_lat, ST_X(end_point::geometry) AS end_lng,
             end_name,
             ST_Y(regroup_point::geometry) AS regroup_lat,
             ST_X(regroup_point::geometry) AS regroup_lng, regroup_name, invite_code,
             (SELECT count(*) FROM ride_members m
              WHERE m.ride_id = rides.id AND m.status = 'requested') AS request_count
         FROM rides WHERE id = $1",
    )
    .bind(summary.id)
    .fetch_one(database)
    .await?;

    let is_host = summary.host_id == viewer;
    let members = sqlx::query_as(
        "SELECT m.user_id, u.name, u.photo_url, u.photo_id, m.role,
             b.make AS bike_make, b.model AS bike_model, m.distance_m,
             CASE WHEN EXISTS (
                 SELECT FROM ride_members me
                 WHERE me.ride_id = $1 AND me.user_id = $2
                   AND (me.role = 'host' OR me.in_closed_channel))
             THEN m.role = 'host' OR m.in_closed_channel END AS in_closed_channel,
             CASE WHEN $3 THEN m.answers END AS answers
         FROM ride_members m
         JOIN users u ON u.id = m.user_id
         LEFT JOIN bikes b ON b.id = m.bike_id
         WHERE m.ride_id = $1 AND m.status = 'approved'
         ORDER BY m.role <> 'host', m.joined_at, m.user_id",
    )
    .bind(summary.id)
    .bind(viewer)
    .bind(is_host)
    .fetch_all(database)
    .await?;

    let regroup = match (row.regroup_lat, row.regroup_lng, row.regroup_name) {
        (Some(lat), Some(lng), Some(name)) if summary.status == "live" => Some(Place {
            lat,
            lng,
            name,
            area: None,
        }),
        _ => None,
    };
    Ok(Details {
        start: Place {
            lat: row.start_lat,
            lng: row.start_lng,
            name: row.start_name,
            area: summary.start_area.clone(),
        },
        end: Place {
            lat: row.end_lat,
            lng: row.end_lng,
            name: row.end_name,
            area: summary.end_area.clone(),
        },
        stops: stops::load(database, summary.id).await?,
        regroup,
        invite_code: is_host.then_some(row.invite_code),
        request_count: is_host.then_some(row.request_count),
        members,
    })
}

/// The first 100 people waiting, for the host only.
pub async fn list_requests(
    database: &PgPool,
    ride_id: Uuid,
    host_id: Uuid,
) -> Result<Vec<Member>, ApiError> {
    let is_host: bool =
        sqlx::query_scalar("SELECT EXISTS (SELECT FROM rides WHERE id = $1 AND host_id = $2)")
            .bind(ride_id)
            .bind(host_id)
            .fetch_one(database)
            .await?;
    if !is_host {
        return Err(ApiError::NotFound);
    }
    let requests = sqlx::query_as(
        "SELECT m.user_id, u.name, u.photo_url, u.photo_id, m.role,
             b.make AS bike_make, b.model AS bike_model, m.distance_m,
             NULL::boolean AS in_closed_channel, m.answers
         FROM ride_members m
         JOIN users u ON u.id = m.user_id
         LEFT JOIN bikes b ON b.id = m.bike_id
         WHERE m.ride_id = $1 AND m.status = 'requested'
         ORDER BY m.created_at, m.user_id LIMIT 100",
    )
    .bind(ride_id)
    .fetch_all(database)
    .await?;
    Ok(requests)
}
