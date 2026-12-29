//! Splitting what a ride cost. Velocity only does the maths, no money moves through it.

use crate::app::AppState;
use crate::auth::access::CurrentUser;
use crate::error::{ApiError, JsonBody, PathPart};
use crate::text;
use axum::Json;
use axum::extract::State;
use axum::http::StatusCode;
use chrono::{DateTime, Utc};
use serde::{Deserialize, Serialize};
use sqlx::{PgConnection, PgPool};
use std::collections::{BTreeMap, BTreeSet};
use uuid::Uuid;

/// ₹10 lakh, in paise.
const MAX_AMOUNT: i64 = 100_000_000;
const MAX_EXPENSES: i64 = 100;

#[derive(Deserialize)]
pub struct NewExpense {
    title: String,
    /// In paise.
    amount: i64,
    /// Left out when everyone shares it.
    split_between: Option<BTreeSet<Uuid>>,
}

#[derive(Serialize)]
pub struct Expenses {
    total: i64,
    /// Latest first.
    expenses: Vec<Expense>,
    /// What still has to be paid so that everyone is even.
    payments: Vec<Payment>,
}

#[derive(Serialize, sqlx::FromRow)]
pub struct Expense {
    id: Uuid,
    title: String,
    amount: i64,
    paid_by: Uuid,
    paid_by_name: Option<String>,
    split_between: Vec<Uuid>,
    created_at: DateTime<Utc>,
}

#[derive(Serialize)]
pub struct Payment {
    from: Uuid,
    from_name: Option<String>,
    to: Uuid,
    to_name: Option<String>,
    amount: i64,
}

/// `GET /rides/{id}/expenses`
pub async fn list(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart(ride_id): PathPart<Uuid>,
) -> Result<Json<Expenses>, ApiError> {
    let mut connection = state.database.acquire().await?;
    check_member(&mut connection, ride_id, user.user_id).await?;
    drop(connection);
    Ok(Json(load(&state.database, ride_id).await?))
}

/// `POST /rides/{id}/expenses`: something I paid.
pub async fn add(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart(ride_id): PathPart<Uuid>,
    JsonBody(expense): JsonBody<NewExpense>,
) -> Result<(StatusCode, Json<Expenses>), ApiError> {
    let title = text::clean(&expense.title, 100)?;
    if !(1..=MAX_AMOUNT).contains(&expense.amount) {
        return Err(ApiError::InvalidRequest);
    }
    let mut transaction = state.database.begin().await?;
    // The lock stops two requests at once from both adding the last one.
    let status: String = sqlx::query_scalar("SELECT status FROM rides WHERE id = $1 FOR UPDATE")
        .bind(ride_id)
        .fetch_optional(&mut *transaction)
        .await?
        .ok_or(ApiError::NotFound)?;
    check_member(&mut transaction, ride_id, user.user_id).await?;
    if status == "cancelled" {
        return Err(ApiError::WrongRideState);
    }
    let count: i64 = sqlx::query_scalar("SELECT count(*) FROM ride_expenses WHERE ride_id = $1")
        .bind(ride_id)
        .fetch_one(&mut *transaction)
        .await?;
    if count >= MAX_EXPENSES {
        return Err(ApiError::TooManyExpenses);
    }

    let riders: BTreeSet<Uuid> = sqlx::query_scalar(
        "SELECT user_id FROM ride_members WHERE ride_id = $1 AND status = 'approved'",
    )
    .bind(ride_id)
    .fetch_all(&mut *transaction)
    .await?
    .into_iter()
    .collect();
    let sharing = expense.split_between.unwrap_or_else(|| riders.clone());
    if sharing.is_empty() || !sharing.is_subset(&riders) {
        return Err(ApiError::InvalidRequest);
    }

    let id: Uuid = sqlx::query_scalar(
        "INSERT INTO ride_expenses (ride_id, paid_by, title, amount)
         VALUES ($1, $2, $3, $4) RETURNING id",
    )
    .bind(ride_id)
    .bind(user.user_id)
    .bind(title)
    .bind(expense.amount)
    .fetch_one(&mut *transaction)
    .await?;
    sqlx::query("INSERT INTO expense_shares (expense_id, user_id) SELECT $1, unnest($2::uuid[])")
        .bind(id)
        .bind(sharing.into_iter().collect::<Vec<_>>())
        .execute(&mut *transaction)
        .await?;
    transaction.commit().await?;
    Ok((
        StatusCode::CREATED,
        Json(load(&state.database, ride_id).await?),
    ))
}

/// `DELETE /rides/{id}/expenses/{expenseId}`: only by the rider who paid it, or the host.
pub async fn remove(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart((ride_id, expense_id)): PathPart<(Uuid, Uuid)>,
) -> Result<Json<Expenses>, ApiError> {
    let deleted = sqlx::query(
        "DELETE FROM ride_expenses e USING rides r, ride_members m
         WHERE e.id = $1 AND e.ride_id = $2 AND r.id = $2
           AND m.ride_id = $2 AND m.user_id = $3 AND m.status = 'approved'
           AND (e.paid_by = $3 OR r.host_id = $3)",
    )
    .bind(expense_id)
    .bind(ride_id)
    .bind(user.user_id)
    .execute(&state.database)
    .await?;
    if deleted.rows_affected() == 0 {
        return Err(ApiError::NotFound);
    }
    Ok(Json(load(&state.database, ride_id).await?))
}

async fn check_member(
    connection: &mut PgConnection,
    ride_id: Uuid,
    user_id: Uuid,
) -> Result<(), ApiError> {
    let is_member: bool = sqlx::query_scalar(
        "SELECT EXISTS (SELECT FROM ride_members
                        WHERE ride_id = $1 AND user_id = $2 AND status = 'approved')",
    )
    .bind(ride_id)
    .bind(user_id)
    .fetch_one(connection)
    .await?;
    if is_member {
        Ok(())
    } else {
        Err(ApiError::NotFound)
    }
}

async fn load(database: &PgPool, ride_id: Uuid) -> Result<Expenses, ApiError> {
    let expenses: Vec<Expense> = sqlx::query_as(
        "SELECT e.id, e.title, e.amount, e.paid_by, u.name AS paid_by_name, e.created_at,
             ARRAY(SELECT user_id FROM expense_shares
                   WHERE expense_id = e.id ORDER BY user_id) AS split_between
         FROM ride_expenses e JOIN users u ON u.id = e.paid_by
         WHERE e.ride_id = $1 ORDER BY e.created_at DESC, e.id",
    )
    .bind(ride_id)
    .fetch_all(database)
    .await?;

    let balances = balances(&expenses);
    let people: Vec<Uuid> = balances.keys().copied().collect();
    let names: Vec<(Uuid, Option<String>)> =
        sqlx::query_as("SELECT id, name FROM users WHERE id = ANY($1)")
            .bind(people)
            .fetch_all(database)
            .await?;
    let names: BTreeMap<Uuid, Option<String>> = names.into_iter().collect();
    let name = |id: Uuid| names.get(&id).cloned().flatten();

    Ok(Expenses {
        total: expenses.iter().map(|expense| expense.amount).sum(),
        payments: settle(balances)
            .into_iter()
            .map(|(from, to, amount)| Payment {
                from,
                from_name: name(from),
                to,
                to_name: name(to),
                amount,
            })
            .collect(),
        expenses,
    })
}

/// What each rider should get back. Below zero means that they owe it.
fn balances(expenses: &[Expense]) -> BTreeMap<Uuid, i64> {
    let mut balances = BTreeMap::new();
    for expense in expenses {
        *balances.entry(expense.paid_by).or_default() += expense.amount;
        let count = expense.split_between.len() as i64;
        for (index, rider) in expense.split_between.iter().enumerate() {
            // ₹100 between three is 33.34 + 33.33 + 33.33, so no paisa gets lost.
            let extra = i64::from((index as i64) < expense.amount % count);
            *balances.entry(*rider).or_default() -= expense.amount / count + extra;
        }
    }
    balances
}

/// Few payments that make everyone even: whoever owes the most pays whoever is owed the most.
/// Each payment makes at least one rider even, so there is always one less than riders.
fn settle(mut balances: BTreeMap<Uuid, i64>) -> Vec<(Uuid, Uuid, i64)> {
    let mut payments = vec![];
    loop {
        let most = balances.iter().max_by_key(|(_, balance)| **balance);
        let least = balances.iter().min_by_key(|(_, balance)| **balance);
        let (Some((&to, &owed)), Some((&from, &owes))) = (most, least) else {
            return payments;
        };
        let amount = owed.min(-owes);
        if amount <= 0 {
            return payments;
        }
        balances.insert(to, owed - amount);
        balances.insert(from, owes + amount);
        payments.push((from, to, amount));
    }
}
