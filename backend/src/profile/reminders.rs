//! When a bike's service or papers are due. The phone shows the reminder by itself, so this
//! only keeps the dates safe when the rider changes phones.

use crate::app::AppState;
use crate::auth::access::CurrentUser;
use crate::error::{ApiError, JsonBody, PathPart};
use axum::Json;
use axum::extract::State;
use axum::http::StatusCode;
use chrono::{Datelike, NaiveDate};
use serde::{Deserialize, Serialize};
use uuid::Uuid;

#[derive(Deserialize, Clone, Copy)]
#[serde(rename_all = "lowercase")]
pub enum Kind {
    Service,
    Insurance,
    Pollution,
    Registration,
}

impl Kind {
    fn name(self) -> &'static str {
        match self {
            Self::Service => "service",
            Self::Insurance => "insurance",
            Self::Pollution => "pollution",
            Self::Registration => "registration",
        }
    }
}

#[derive(Serialize, sqlx::FromRow)]
pub struct Reminder {
    bike_id: Uuid,
    kind: String,
    due_on: NaiveDate,
}

#[derive(Deserialize)]
pub struct DueDate {
    /// Such as "2027-03-01".
    due_on: NaiveDate,
}

/// `GET /me/reminders`: for all my bikes, soonest first.
pub async fn list(
    State(state): State<AppState>,
    user: CurrentUser,
) -> Result<Json<Vec<Reminder>>, ApiError> {
    let reminders = sqlx::query_as(
        "SELECT r.bike_id, r.kind, r.due_on
         FROM bike_reminders r JOIN bikes b ON b.id = r.bike_id
         WHERE b.user_id = $1 ORDER BY r.due_on, r.bike_id, r.kind",
    )
    .bind(user.user_id)
    .fetch_all(&state.database)
    .await?;
    Ok(Json(reminders))
}

/// `PUT /me/bikes/{id}/reminders/{kind}`: also replaces an old date.
pub async fn set(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart((bike_id, kind)): PathPart<(Uuid, Kind)>,
    JsonBody(date): JsonBody<DueDate>,
) -> Result<StatusCode, ApiError> {
    if !(2000..=2100).contains(&date.due_on.year()) {
        return Err(ApiError::InvalidRequest);
    }
    // Checking user_id means nobody can add one to another rider's bike.
    let saved = sqlx::query(
        "INSERT INTO bike_reminders (bike_id, kind, due_on)
         SELECT id, $3, $4 FROM bikes WHERE id = $1 AND user_id = $2
         ON CONFLICT (bike_id, kind) DO UPDATE SET due_on = excluded.due_on",
    )
    .bind(bike_id)
    .bind(user.user_id)
    .bind(kind.name())
    .bind(date.due_on)
    .execute(&state.database)
    .await?;
    if saved.rows_affected() == 0 {
        return Err(ApiError::NotFound);
    }
    Ok(StatusCode::NO_CONTENT)
}

/// `DELETE /me/bikes/{id}/reminders/{kind}`
pub async fn remove(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart((bike_id, kind)): PathPart<(Uuid, Kind)>,
) -> Result<StatusCode, ApiError> {
    sqlx::query(
        "DELETE FROM bike_reminders r USING bikes b
         WHERE b.id = r.bike_id AND b.id = $1 AND b.user_id = $2 AND r.kind = $3",
    )
    .bind(bike_id)
    .bind(user.user_id)
    .bind(kind.name())
    .execute(&state.database)
    .await?;
    Ok(StatusCode::NO_CONTENT)
}
