mod app;
mod auth;
mod community;
mod config;
mod database;
mod error;
mod limits;
mod live;
mod maps;
mod profile;
mod push;
mod rides;
mod safety;
#[cfg(test)]
mod test_support;
mod text;

use anyhow::Context;
use app::AppState;
use auth::provider::{Company, Provider};
use config::Config;
use limits::{LoginLimits, RequestLimits};
use live::Live;
use maps::Maps;
use push::Push;
use std::net::SocketAddr;
use std::sync::Arc;
use std::time::Duration;
use tokio::net::TcpListener;

/// The program starts here: read settings, open the database, start the web server.
#[tokio::main]
async fn main() -> anyhow::Result<()> {
    tracing_subscriber::fmt::init();

    let config = Config::from_environment()?;
    let database = database::open(&config.database_url).await?;

    let state = AppState {
        database,
        auth_secret: config.auth_secret.into(),
        google: Arc::new(Provider::new(Company::Google, config.google_client_id)?),
        apple: Arc::new(Provider::new(Company::Apple, config.apple_app_id)?),
        live: Live::default(),
        limits: RequestLimits::default(),
        logins: LoginLimits::new(config.address_header),
        push: Push::new(config.push),
        maps: Maps::new(config.maps, config.map_credits_per_day),
    };
    tokio::spawn(database::clean_up_every_minute(state.clone()));

    let listener = TcpListener::bind(&config.bind_address)
        .await
        .with_context(|| format!("could not listen on {}", config.bind_address))?;
    tracing::info!("listening on http://{}", config.bind_address);

    let app = app::router(state).into_make_service_with_connect_info::<SocketAddr>();
    let server = axum::serve(listener, app).with_graceful_shutdown(stop_signal());
    tokio::select! {
        result = server => result?,
        // Live maps stay open for hours. They connect again by themselves after a restart.
        () = async { stop_signal().await; tokio::time::sleep(Duration::from_secs(10)).await } => {}
    }
    tracing::info!("stopped");
    Ok(())
}

/// Hosting services ask the server to stop before they replace it. It then finishes the
/// requests it is working on.
async fn stop_signal() {
    let ctrl_c = async {
        if tokio::signal::ctrl_c().await.is_err() {
            std::future::pending::<()>().await;
        }
    };
    #[cfg(unix)]
    let terminate = async {
        use tokio::signal::unix::{SignalKind, signal};
        match signal(SignalKind::terminate()) {
            Ok(mut stream) => {
                stream.recv().await;
            }
            Err(_) => std::future::pending().await,
        }
    };
    #[cfg(not(unix))]
    let terminate = std::future::pending::<()>();
    tokio::select! {
        () = ctrl_c => {}
        () = terminate => {}
    }
}
