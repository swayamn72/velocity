//! Rides. This file creates, shows and edits them. The rest live in:
//! - `view`: what a ride looks like to each person, and who may see the exact details
//! - `members`: asking to join, the host's decisions, roles and leaving
//! - `invites`: the host inviting one rider in the app
//! - `join_form`: what the host asks riders before they join
//! - `search`: finding public rides nearby
//! - `status`: starting, ending and cancelling
//! - `on_the_road`: the regroup point and the distance of each rider
//! - `stops`: planned stops on the way
//! - `route`: the road through all places
//! - `totals`: how much someone has ridden, and `badges` for it
//! - `level`: XP and levels
//! - `expenses`: splitting what the ride cost
//! - `matching`: pace, experience and engine size

pub mod badges;
pub mod expenses;
pub mod invites;
#[cfg(test)]
mod invites_tests;
pub mod join_form;
pub mod level;
mod matching;
pub mod members;
pub mod on_the_road;
pub mod route;
pub mod search;
pub mod status;
mod stops;
#[cfg(test)]
pub mod tests;
pub mod totals;
pub mod view;

use crate::app::AppState;
use crate::auth::access::CurrentUser;
use crate::community::clubs;
use crate::error::{ApiError, JsonBody, PathPart};
use crate::{profile, text};
use axum::Json;
use axum::extract::State;
use axum::http::StatusCode;
use chrono::{DateTime, TimeDelta, Utc};
use join_form::JoinForm;
use matching::{Experience, Pace};
use serde::{Deserialize, Serialize};
use sqlx::PgConnection;
use sqlx::types::Json as DbJson;
use uuid::Uuid;
use view::{Ride, Summary};

/// Stops one person from filling the search with rides.
const MAX_OPEN_RIDES: i64 = 20;

/// A spot on the map. `area` is a rough description, such as "Bandra", that is
/// safe to show to people who haven't joined.
#[derive(Serialize, Deserialize)]
pub struct Place {
    lat: f64,
    lng: f64,
    name: String,
    area: Option<String>,
}

#[derive(Deserialize, Clone, Copy)]
#[serde(rename_all = "snake_case")]
pub enum Visibility {
    Public,
    /// Riders who follow the host.
    Followers,
    InviteOnly,
}

#[derive(Deserialize)]
pub struct NewRide {
    title: String,
    start: Place,
    end: Place,
    /// Up to 10, in order.
    #[serde(default)]
    stops: Vec<Place>,
    starts_at: DateTime<Utc>,
    max_riders: i32,
    visibility: Visibility,
    /// The bike the host will ride.
    bike_id: Option<Uuid>,
    /// Members of this club can see the ride. The host must be one of them.
    club_id: Option<Uuid>,
    #[serde(default)]
    pace: Pace,
    #[serde(default)]
    experience: Experience,
    /// 0 means any bike.
    #[serde(default)]
    min_engine_cc: i32,
    #[serde(default)]
    join_form: JoinForm,
}

/// Only the fields the app sends are changed.
#[derive(Deserialize)]
pub struct RideChanges {
    title: Option<String>,
    start: Option<Place>,
    end: Option<Place>,
    /// Replaces all stops.
    stops: Option<Vec<Place>>,
    starts_at: Option<DateTime<Utc>>,
    max_riders: Option<i32>,
    visibility: Option<Visibility>,
    pace: Option<Pace>,
    experience: Option<Experience>,
    min_engine_cc: Option<i32>,
    /// Replaces the whole form. One that asks nothing turns it off.
    join_form: Option<JoinForm>,
}

/// `POST /rides`
pub async fn create(
    State(state): State<AppState>,
    user: CurrentUser,
    JsonBody(ride): JsonBody<NewRide>,
) -> Result<(StatusCode, Json<Ride>), ApiError> {
    let title = clean_title(&ride.title)?;
    let start = ride.start.check()?;
    let end = ride.end.check()?;
    let stops = stops::check(ride.stops)?;
    check_start_time(ride.starts_at)?;
    check_max_riders(ride.max_riders)?;
    matching::check_engine(ride.min_engine_cc)?;
    let join_form = ride.join_form.check()?;

    let mut transaction = state.database.begin().await?;
    profile::require_adult(&mut transaction, user.user_id).await?;
    check_bike(&mut transaction, user.user_id, ride.bike_id).await?;
    if let Some(club_id) = ride.club_id {
        clubs::check_member(&mut *transaction, club_id, user.user_id).await?;
    }
    let open_rides: i64 = sqlx::query_scalar(
        "SELECT count(*) FROM rides WHERE host_id = $1 AND status IN ('scheduled', 'live')",
    )
    .bind(user.user_id)
    .fetch_one(&mut *transaction)
    .await?;
    if open_rides >= MAX_OPEN_RIDES {
        return Err(ApiError::TooManyRides);
    }

    let ride_id: Uuid = sqlx::query_scalar(
        "INSERT INTO rides (host_id, title, start_point, start_name, start_area,
             end_point, end_name, end_area, starts_at, max_riders, visibility, invite_code,
             club_id, pace, experience, min_engine_cc, join_form)
         VALUES ($1, $2, ST_SetSRID(ST_MakePoint($3, $4), 4326)::geography, $5, $6,
             ST_SetSRID(ST_MakePoint($7, $8), 4326)::geography, $9, $10, $11, $12, $13, $14, $15,
             $16, $17, $18, $19)
         RETURNING id",
    )
    .bind(user.user_id)
    .bind(title)
    // Longitude comes first in PostGIS.
    .bind(start.lng)
    .bind(start.lat)
    .bind(start.name)
    .bind(start.area)
    .bind(end.lng)
    .bind(end.lat)
    .bind(end.name)
    .bind(end.area)
    .bind(ride.starts_at)
    .bind(ride.max_riders)
    .bind(ride.visibility.as_str())
    .bind(members::new_invite_code())
    .bind(ride.club_id)
    .bind(ride.pace.as_str())
    .bind(ride.experience.as_str())
    .bind(ride.min_engine_cc)
    .bind(join_form.map(DbJson))
    .fetch_one(&mut *transaction)
    .await?;

    stops::save(&mut transaction, ride_id, &stops).await?;

    // The host is also a member, so counting riders and showing the group stay simple.
    sqlx::query(
        "INSERT INTO ride_members (ride_id, user_id, bike_id, role, status, joined_at)
         VALUES ($1, $2, $3, 'host', 'approved', now())",
    )
    .bind(ride_id)
    .bind(user.user_id)
    .bind(ride.bike_id)
    .execute(&mut *transaction)
    .await?;
    transaction.commit().await?;

    let ride = view::load(&state.database, ride_id, user.user_id).await?;
    Ok((StatusCode::CREATED, Json(ride)))
}

/// `GET /rides/{id}`
pub async fn show(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart(ride_id): PathPart<Uuid>,
) -> Result<Json<Ride>, ApiError> {
    let ride = view::load(&state.database, ride_id, user.user_id).await?;
    Ok(Json(ride))
}

/// `GET /me/rides`: the rides this rider is in or has asked to join, latest first.
pub async fn mine(
    State(state): State<AppState>,
    user: CurrentUser,
) -> Result<Json<Vec<Summary>>, ApiError> {
    Ok(Json(view::list_mine(&state.database, user.user_id).await?))
}

/// `PATCH /rides/{id}`: the host can change a ride until it starts.
pub async fn edit(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart(ride_id): PathPart<Uuid>,
    JsonBody(changes): JsonBody<RideChanges>,
) -> Result<Json<Ride>, ApiError> {
    let title = changes.title.as_deref().map(clean_title).transpose()?;
    let start = changes.start.map(Place::check).transpose()?;
    let end = changes.end.map(Place::check).transpose()?;
    let stops = changes.stops.map(stops::check).transpose()?;
    changes.starts_at.map(check_start_time).transpose()?;
    changes.max_riders.map(check_max_riders).transpose()?;
    changes
        .min_engine_cc
        .map(matching::check_engine)
        .transpose()?;
    let join_form = changes.join_form.map(JoinForm::check).transpose()?;

    let new_places = start.is_some() || end.is_some() || stops.is_some();

    let mut transaction = state.database.begin().await?;
    let (status, _) = status::lock_as_host(&mut transaction, ride_id, user.user_id).await?;
    if status != "scheduled" {
        return Err(ApiError::WrongRideState);
    }
    if let Some(max_riders) = changes.max_riders
        && members::count(&mut transaction, ride_id).await? > i64::from(max_riders)
    {
        return Err(ApiError::RideFull);
    }

    // COALESCE keeps the old value when nothing new was sent. An area may be left out of
    // a new place, so it follows the place's name instead.
    sqlx::query(
        "UPDATE rides SET
             title = COALESCE($2, title),
             start_point = COALESCE(ST_SetSRID(ST_MakePoint($3, $4), 4326)::geography, start_point),
             start_area = CASE WHEN $5::text IS NULL THEN start_area ELSE $6 END,
             start_name = COALESCE($5, start_name),
             end_point = COALESCE(ST_SetSRID(ST_MakePoint($7, $8), 4326)::geography, end_point),
             end_area = CASE WHEN $9::text IS NULL THEN end_area ELSE $10 END,
             end_name = COALESCE($9, end_name),
             starts_at = COALESCE($11, starts_at),
             max_riders = COALESCE($12, max_riders),
             visibility = COALESCE($13, visibility),
             pace = COALESCE($14, pace),
             experience = COALESCE($15, experience),
             min_engine_cc = COALESCE($16, min_engine_cc)
         WHERE id = $1",
    )
    .bind(ride_id)
    .bind(title)
    .bind(start.as_ref().map(|place| place.lng))
    .bind(start.as_ref().map(|place| place.lat))
    .bind(start.as_ref().map(|place| &place.name))
    .bind(start.as_ref().and_then(|place| place.area.as_ref()))
    .bind(end.as_ref().map(|place| place.lng))
    .bind(end.as_ref().map(|place| place.lat))
    .bind(end.as_ref().map(|place| &place.name))
    .bind(end.as_ref().and_then(|place| place.area.as_ref()))
    .bind(changes.starts_at)
    .bind(changes.max_riders)
    .bind(changes.visibility.map(Visibility::as_str))
    .bind(changes.pace.map(Pace::as_str))
    .bind(changes.experience.map(Experience::as_str))
    .bind(changes.min_engine_cc)
    .execute(&mut *transaction)
    .await?;
    if let Some(join_form) = join_form {
        sqlx::query("UPDATE rides SET join_form = $2 WHERE id = $1")
            .bind(ride_id)
            .bind(join_form.map(DbJson))
            .execute(&mut *transaction)
            .await?;
    }
    if let Some(stops) = stops {
        stops::save(&mut transaction, ride_id, &stops).await?;
    }
    if new_places {
        // The old road no longer fits. The next rider who opens the ride gets a new one.
        sqlx::query("DELETE FROM ride_routes WHERE ride_id = $1")
            .bind(ride_id)
            .execute(&mut *transaction)
            .await?;
    }
    transaction.commit().await?;

    let ride = view::load(&state.database, ride_id, user.user_id).await?;
    Ok(Json(ride))
}

impl Place {
    fn check(self) -> Result<Self, ApiError> {
        if !(-90.0..=90.0).contains(&self.lat) || !(-180.0..=180.0).contains(&self.lng) {
            return Err(ApiError::InvalidRequest);
        }
        Ok(Self {
            name: text::clean(&self.name, 200)?,
            area: self.area.map(|area| text::clean(&area, 200)).transpose()?,
            ..self
        })
    }
}

impl Visibility {
    fn as_str(self) -> &'static str {
        match self {
            Self::Public => "public",
            Self::Followers => "followers",
            Self::InviteOnly => "invite_only",
        }
    }
}

fn clean_title(title: &str) -> Result<String, ApiError> {
    text::clean(title, 80)
}

/// A few minutes in the past is fine, so "leaving now" works on a slow connection.
fn check_start_time(time: DateTime<Utc>) -> Result<(), ApiError> {
    let now = Utc::now();
    if time < now - TimeDelta::minutes(10) || time > now + TimeDelta::days(365) {
        return Err(ApiError::InvalidRequest);
    }
    Ok(())
}

fn check_max_riders(max_riders: i32) -> Result<(), ApiError> {
    if !(2..=50).contains(&max_riders) {
        return Err(ApiError::InvalidRequest);
    }
    Ok(())
}

/// The bike is optional, but it must be the rider's own.
async fn check_bike(
    connection: &mut PgConnection,
    user_id: Uuid,
    bike_id: Option<Uuid>,
) -> Result<(), ApiError> {
    let Some(bike_id) = bike_id else {
        return Ok(());
    };
    let found: Option<Uuid> =
        sqlx::query_scalar("SELECT id FROM bikes WHERE id = $1 AND user_id = $2 FOR KEY SHARE")
            .bind(bike_id)
            .bind(user_id)
            .fetch_optional(connection)
            .await?;
    found.map(|_| ()).ok_or(ApiError::NotFound)
}
