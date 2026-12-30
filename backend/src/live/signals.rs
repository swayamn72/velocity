use super::socket::check_member;
use crate::app::AppState;
use crate::auth::access::CurrentUser;
use crate::error::{ApiError, JsonBody, PathPart};
use crate::profile::contacts::{self, Contact};
use crate::push::{self, Notification, Opens, To};
use axum::Json;
use axum::extract::State;
use axum::http::StatusCode;
use chrono::{DateTime, Utc};
use serde::{Deserialize, Serialize};
use uuid::Uuid;

const MAX_SIGNALS_PER_MINUTE: i64 = 20;

#[derive(Deserialize)]
pub struct NewSignal {
    /// Chosen by the app. If the reply gets lost, the app sends the same ID again and the
    /// group is told only once.
    id: Uuid,
    #[serde(rename = "type")]
    kind: Kind,
    /// Only used for help. Help also works without a location.
    lat: Option<f64>,
    lng: Option<f64>,
}

#[derive(Deserialize, Clone, Copy, PartialEq)]
#[serde(rename_all = "lowercase")]
enum Kind {
    Fuel,
    Stop,
    Help,
}

#[derive(Serialize, sqlx::FromRow)]
pub struct Signal {
    id: Uuid,
    user_id: Uuid,
    #[serde(rename = "type")]
    #[sqlx(rename = "type")]
    kind: String,
    lat: Option<f64>,
    lng: Option<f64>,
    created_at: DateTime<Utc>,
}

/// `POST /rides/{id}/signals`
pub async fn send(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart(ride_id): PathPart<Uuid>,
    JsonBody(signal): JsonBody<NewSignal>,
) -> Result<(StatusCode, Json<Signal>), ApiError> {
    if check_member(&state, ride_id, user.user_id).await? != "live" {
        return Err(ApiError::WrongRideState);
    }
    // A bad location must not stop a call for help, so it is left out instead.
    let location = signal.lat.zip(signal.lng).filter(|(lat, lng)| {
        signal.kind == Kind::Help && (-90.0..=90.0).contains(lat) && (-180.0..=180.0).contains(lng)
    });
    let kind = match signal.kind {
        Kind::Fuel => "fuel",
        Kind::Stop => "stop",
        Kind::Help => "help",
    };

    let recent: i64 = sqlx::query_scalar(
        "SELECT count(*) FROM ride_signals
         WHERE ride_id = $1 AND user_id = $2 AND created_at > now() - interval '1 minute'",
    )
    .bind(ride_id)
    .bind(user.user_id)
    .fetch_one(&state.database)
    .await?;
    if recent >= MAX_SIGNALS_PER_MINUTE {
        return Err(ApiError::TooManySignals);
    }

    let new: Option<Signal> = sqlx::query_as(
        "INSERT INTO ride_signals (id, ride_id, user_id, type, location)
         VALUES ($1, $2, $3, $4, ST_SetSRID(ST_MakePoint($5, $6), 4326)::geography)
         ON CONFLICT (id) DO NOTHING
         RETURNING id, user_id, type, $6::float8 AS lat, $5::float8 AS lng, created_at",
    )
    .bind(signal.id)
    .bind(ride_id)
    .bind(user.user_id)
    .bind(kind)
    .bind(location.map(|(_, lng)| lng))
    .bind(location.map(|(lat, _)| lat))
    .fetch_optional(&state.database)
    .await?;
    if let Some(signal) = new {
        state.live.signal(ride_id, &signal);
        notify(&state, ride_id, signal.user_id, signal.id, &signal.kind).await;
        return Ok((StatusCode::CREATED, Json(signal)));
    }

    // The ID was used before. That is fine if it is the same rider repeating themselves.
    let old = sqlx::query_as(
        "SELECT id, user_id, type, ST_Y(location::geometry) AS lat,
             ST_X(location::geometry) AS lng, created_at
         FROM ride_signals WHERE id = $1 AND ride_id = $2 AND user_id = $3",
    )
    .bind(signal.id)
    .bind(ride_id)
    .bind(user.user_id)
    .fetch_optional(&state.database)
    .await?
    .ok_or(ApiError::InvalidRequest)?;
    Ok((StatusCode::OK, Json(old)))
}

/// For phones that don't have the live map open.
async fn notify(state: &AppState, ride_id: Uuid, sender: Uuid, id: Uuid, news: &str) {
    let found: sqlx::Result<(Option<String>, String)> = sqlx::query_as(
        "SELECT u.name, r.title FROM users u, rides r WHERE u.id = $1 AND r.id = $2",
    )
    .bind(sender)
    .bind(ride_id)
    .fetch_one(&state.database)
    .await;
    // The signal itself is already sent, so a problem here must not look like a failure.
    let Ok((name, ride)) = found else { return };
    let name = name.unwrap_or_else(|| "A rider".to_owned());
    let title = match news {
        "fuel" => format!("{name} needs fuel"),
        "stop" => format!("{name} wants to stop"),
        "help_over" => format!("{name} is OK now"),
        _ => format!("{name} needs help"),
    };
    let to = To::Group {
        ride_id,
        except: sender,
    };
    let notification = Notification {
        opens: Opens::Ride(ride_id),
        kind: if news.starts_with("help") {
            push::Kind::Help
        } else {
            push::Kind::Signals
        },
        title,
        body: ride,
        // The same ID replaces "needs help" on the phones that already show it.
        id,
    };
    state.push.send(&state.database, to, notification);
}

/// `DELETE /rides/{id}/signals/{signalId}`: the rider takes their own signal back. After help
/// the group is told that they are OK, because people may already be on their way.
pub async fn take_back(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart((ride_id, id)): PathPart<(Uuid, Uuid)>,
) -> Result<StatusCode, ApiError> {
    check_member(&state, ride_id, user.user_id).await?;
    let kind: Option<String> = sqlx::query_scalar(
        "UPDATE ride_signals SET over_at = now()
         WHERE id = $1 AND ride_id = $2 AND user_id = $3 AND over_at IS NULL RETURNING type",
    )
    .bind(id)
    .bind(ride_id)
    .bind(user.user_id)
    .fetch_optional(&state.database)
    .await?;
    // Doing it twice is fine. The reply to the first try may have been lost.
    if let Some(kind) = kind {
        state.live.signal_over(ride_id, id);
        if kind == "help" {
            notify(&state, ride_id, user.user_id, id, "help_over").await;
        }
    }
    Ok(StatusCode::NO_CONTENT)
}

/// `GET /rides/{id}/signals`: the last 100, newest first. Those that were taken back are left out. The app loads them after it
/// reconnects. Locations are only shown while the ride is live.
pub async fn list(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart(ride_id): PathPart<Uuid>,
) -> Result<Json<Vec<Signal>>, ApiError> {
    let live = check_member(&state, ride_id, user.user_id).await? == "live";
    let signals = sqlx::query_as(
        "SELECT id, user_id, type,
             CASE WHEN $2 THEN ST_Y(location::geometry) END AS lat,
             CASE WHEN $2 THEN ST_X(location::geometry) END AS lng, created_at
         FROM ride_signals WHERE ride_id = $1 AND over_at IS NULL ORDER BY created_at DESC LIMIT 100",
    )
    .bind(ride_id)
    .bind(live)
    .fetch_all(&state.database)
    .await?;
    Ok(Json(signals))
}

/// `GET /rides/{id}/members/{userId}/contacts`: the emergency contacts of a rider who asked
/// for help. Only for the host, during the ride and for a day after it, and no longer once the
/// rider said that they are OK.
pub async fn emergency_contacts(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart((ride_id, rider_id)): PathPart<(Uuid, Uuid)>,
) -> Result<Json<Vec<Contact>>, ApiError> {
    let allowed: bool = sqlx::query_scalar(
        "SELECT EXISTS (
             SELECT FROM rides r JOIN ride_signals s ON s.ride_id = r.id
             WHERE r.id = $1 AND r.host_id = $2 AND s.user_id = $3 AND s.type = 'help'
               AND s.over_at IS NULL
               AND (r.status = 'live' OR r.ended_at > now() - interval '1 day'))",
    )
    .bind(ride_id)
    .bind(user.user_id)
    .bind(rider_id)
    .fetch_one(&state.database)
    .await?;
    if !allowed {
        return Err(ApiError::NotFound);
    }
    Ok(Json(contacts::list(&state.database, rider_id).await?))
}
