use crate::app::AppState;
use crate::{community, rides};
use anyhow::Context;
use sqlx::PgPool;
use sqlx::postgres::PgPoolOptions;
use std::time::Duration;

/// Opens a pool of reusable connections, then runs any new files in `migrations/`.
pub async fn open(url: &str) -> anyhow::Result<PgPool> {
    let pool = PgPoolOptions::new()
        .max_connections(10)
        .acquire_timeout(Duration::from_secs(5))
        .connect(url)
        .await
        .context("could not connect to the database")?;

    sqlx::migrate!()
        .run(&pool)
        .await
        .context("could not run the migrations")?;

    Ok(pool)
}

/// Deletes expired sessions, closes forgotten rides and starts counting requests again.
pub async fn clean_up_every_minute(state: AppState) {
    let mut timer = tokio::time::interval(Duration::from_secs(60));
    loop {
        timer.tick().await;
        // First, so that a problem with the database can't lock riders out.
        state.limits.reset();
        state.logins.reset();
        if let Err(error) = clean_up(&state).await {
            tracing::error!(%error, "clean-up failed");
        }
    }
}

async fn clean_up(state: &AppState) -> sqlx::Result<()> {
    sqlx::query("DELETE FROM sessions WHERE expires_at < now()")
        .execute(&state.database)
        .await?;
    rides::status::close_old_rides(state).await?;
    rides::join_form::delete_old_answers(&state.database).await?;
    community::photos::delete_unused(&state.database).await?;
    state.live.tidy();
    Ok(())
}
