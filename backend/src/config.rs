use crate::push::apple::{self, Apple};
use anyhow::{Context, ensure};
use base64::prelude::{BASE64_STANDARD, Engine};
use jsonwebtoken::EncodingKey;
use std::env;

/// Every setting the server needs. It refuses to start if one is missing or unsafe.
pub struct Config {
    pub database_url: String,
    pub bind_address: String,
    /// Signs access tokens. If it changes, phones just use their refresh token to get a new one.
    pub auth_secret: String,
    /// Google logins must be made for this app ID.
    pub google_client_id: String,
    /// The bundle ID of the iPhone app, for Apple logins and notifications.
    pub apple_app_id: String,
    /// See `LoginLimits`. Such as "x-forwarded-for", depending on the hosting service.
    pub address_header: Option<String>,
    /// Sends notifications to iPhones. Without it, nothing is sent.
    pub push: Option<Apple>,
}

impl Config {
    pub fn from_environment() -> anyhow::Result<Self> {
        let auth_secret = required("AUTH_SECRET")?;
        ensure!(
            auth_secret.len() >= 32,
            "AUTH_SECRET must be at least 32 characters"
        );

        let apple_app_id = required("APPLE_APP_ID")?;
        Ok(Self {
            database_url: required("DATABASE_URL")?,
            // 127.0.0.1 means only this computer can connect.
            bind_address: env::var("BIND_ADDRESS").unwrap_or_else(|_| "127.0.0.1:8080".to_owned()),
            auth_secret,
            google_client_id: required("GOOGLE_CLIENT_ID")?,
            address_header: env::var("CLIENT_ADDRESS_HEADER").ok(),
            push: push(&apple_app_id)?,
            apple_app_id,
        })
    }
}

/// `APNS_KEY` is the text of the key file from Apple. It is a real secret.
fn push(app_id: &str) -> anyhow::Result<Option<Apple>> {
    let Ok(key) = env::var("APNS_KEY") else {
        tracing::warn!("APNS_KEY is not set, so no notifications are sent");
        return Ok(None);
    };
    let url = match env::var("APNS_SANDBOX").as_deref() {
        Ok("true") => apple::TEST_URL,
        _ => apple::LIVE_URL,
    };
    let key = read_key(&key).context("APNS_KEY is not a valid key")?;
    let apple = Apple::new(
        url,
        key,
        required("APNS_KEY_ID")?,
        required("APNS_TEAM_ID")?,
        app_id.to_owned(),
    )?;
    Ok(Some(apple))
}

/// The file has a first and last line starting with dashes, and the key in between.
fn read_key(file: &str) -> anyhow::Result<EncodingKey> {
    let key: String = file
        .lines()
        .map(str::trim)
        .filter(|line| !line.starts_with('-'))
        .collect();
    let key = BASE64_STANDARD.decode(key)?;
    ensure!(!key.is_empty(), "it is empty");
    Ok(EncodingKey::from_ec_der(&key))
}

fn required(name: &str) -> anyhow::Result<String> {
    env::var(name).with_context(|| format!("{name} is not set"))
}
