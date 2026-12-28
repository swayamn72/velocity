use anyhow::{Context, ensure};
use std::env;

/// Every setting the server needs. It refuses to start if one is missing or unsafe.
pub struct Config {
    pub database_url: String,
    pub bind_address: String,
    /// Signs access tokens. If it changes, phones just use their refresh token to get a new one.
    pub auth_secret: String,
    /// Google logins must be made for this app ID.
    pub google_client_id: String,
}

impl Config {
    pub fn from_environment() -> anyhow::Result<Self> {
        let auth_secret = required("AUTH_SECRET")?;
        ensure!(
            auth_secret.len() >= 32,
            "AUTH_SECRET must be at least 32 characters"
        );

        Ok(Self {
            database_url: required("DATABASE_URL")?,
            // 127.0.0.1 means only this computer can connect.
            bind_address: env::var("BIND_ADDRESS").unwrap_or_else(|_| "127.0.0.1:8080".to_owned()),
            auth_secret,
            google_client_id: required("GOOGLE_CLIENT_ID")?,
        })
    }
}

fn required(name: &str) -> anyhow::Result<String> {
    env::var(name).with_context(|| format!("{name} is not set"))
}
