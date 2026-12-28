use super::{clean_text, lock_user};
use crate::app::AppState;
use crate::auth::access::CurrentUser;
use crate::error::{ApiError, JsonBody, PathPart};
use axum::Json;
use axum::extract::State;
use axum::http::StatusCode;
use serde::{Deserialize, Serialize};
use sqlx::PgPool;
use uuid::Uuid;

const MAX_BIKES: i64 = 10;

#[derive(Serialize, sqlx::FromRow)]
pub struct Bike {
    id: Uuid,
    make: String,
    model: String,
    engine_cc: Option<i32>,
}

#[derive(Deserialize)]
pub struct NewBike {
    make: String,
    model: String,
    /// Left out for electric bikes.
    engine_cc: Option<i32>,
}

/// `POST /me/bikes`
pub async fn add(
    State(state): State<AppState>,
    user: CurrentUser,
    JsonBody(bike): JsonBody<NewBike>,
) -> Result<(StatusCode, Json<Bike>), ApiError> {
    let make = clean_text(&bike.make)?;
    let model = clean_text(&bike.model)?;
    if bike.engine_cc.is_some_and(|cc| !(1..=10_000).contains(&cc)) {
        return Err(ApiError::InvalidRequest);
    }

    // The lock stops two requests at once from both adding bike number 10.
    let mut transaction = state.database.begin().await?;
    lock_user(&mut transaction, user.user_id).await?;
    let owned: i64 = sqlx::query_scalar("SELECT count(*) FROM bikes WHERE user_id = $1")
        .bind(user.user_id)
        .fetch_one(&mut *transaction)
        .await?;
    if owned >= MAX_BIKES {
        return Err(ApiError::TooManyBikes);
    }

    let bike = sqlx::query_as(
        "INSERT INTO bikes (user_id, make, model, engine_cc) VALUES ($1, $2, $3, $4)
         RETURNING id, make, model, engine_cc",
    )
    .bind(user.user_id)
    .bind(make)
    .bind(model)
    .bind(bike.engine_cc)
    .fetch_one(&mut *transaction)
    .await?;
    transaction.commit().await?;

    Ok((StatusCode::CREATED, Json(bike)))
}

/// `DELETE /me/bikes/{id}`
pub async fn remove(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart(id): PathPart<Uuid>,
) -> Result<StatusCode, ApiError> {
    // Checking user_id means nobody can remove another rider's bike.
    let deleted = sqlx::query("DELETE FROM bikes WHERE id = $1 AND user_id = $2")
        .bind(id)
        .bind(user.user_id)
        .execute(&state.database)
        .await?;
    if deleted.rows_affected() == 0 {
        return Err(ApiError::NotFound);
    }
    Ok(StatusCode::NO_CONTENT)
}

pub async fn list(database: &PgPool, user_id: Uuid) -> sqlx::Result<Vec<Bike>> {
    sqlx::query_as(
        "SELECT id, make, model, engine_cc FROM bikes WHERE user_id = $1 ORDER BY created_at, id",
    )
    .bind(user_id)
    .fetch_all(database)
    .await
}
