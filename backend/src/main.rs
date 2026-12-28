mod app;
mod auth;
mod config;
mod database;
mod error;
mod profile;
mod rides;
mod safety;
#[cfg(test)]
mod test_support;
mod text;

use anyhow::Context;
use app::AppState;
use auth::google::Google;
use config::Config;
use std::sync::Arc;
use tokio::net::TcpListener;

/// The program starts here: read settings, open the database, start the web server.
#[tokio::main]
async fn main() -> anyhow::Result<()> {
    tracing_subscriber::fmt::init();

    let config = Config::from_environment()?;
    let database = database::open(&config.database_url).await?;
    tokio::spawn(database::clean_up_every_minute(database.clone()));

    let state = AppState {
        database,
        auth_secret: config.auth_secret.into(),
        google: Arc::new(Google::new(config.google_client_id)?),
    };

    let listener = TcpListener::bind(&config.bind_address)
        .await
        .with_context(|| format!("could not listen on {}", config.bind_address))?;
    tracing::info!("listening on http://{}", config.bind_address);

    axum::serve(listener, app::router(state)).await?;
    Ok(())
}
