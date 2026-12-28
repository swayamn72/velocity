use crate::error::ApiError;
use jsonwebtoken::jwk::JwkSet;
use jsonwebtoken::{Algorithm, DecodingKey, Validation, decode, decode_header};
use serde::Deserialize;
use std::time::{Duration, Instant};
use tokio::sync::Mutex;

const KEYS_URL: &str = "https://www.googleapis.com/oauth2/v3/certs";
const REFRESH_KEYS_AFTER: Duration = Duration::from_secs(60 * 60);
const MIN_TIME_BETWEEN_FETCHES: Duration = Duration::from_secs(60);

/// What Google tells us about a rider.
#[derive(Deserialize)]
pub struct GoogleUser {
    /// Google's permanent ID for this account. Emails can change, this can't.
    #[serde(rename = "sub")]
    pub id: String,
    pub email: Option<String>,
    pub name: Option<String>,
    #[serde(rename = "picture")]
    pub photo_url: Option<String>,
}

/// Checks Google logins. Google signs each ID token with a private key, and publishes the
/// matching public keys so that anyone can check the signature.
pub struct Google {
    client_id: String,
    http: reqwest::Client,
    keys: Mutex<Keys>,
}

struct Keys {
    set: JwkSet,
    fetched_at: Option<Instant>,
}

impl Google {
    pub fn new(client_id: String) -> anyhow::Result<Self> {
        Ok(Self {
            client_id,
            http: reqwest::Client::builder()
                .timeout(Duration::from_secs(5))
                .build()?,
            keys: Mutex::new(Keys {
                set: JwkSet { keys: vec![] },
                fetched_at: None,
            }),
        })
    }

    /// Uses these keys instead of fetching Google's.
    #[cfg(test)]
    pub fn with_keys(client_id: &str, set: JwkSet) -> Self {
        let mut google = Self::new(client_id.to_owned()).unwrap();
        google.keys = Mutex::new(Keys {
            set,
            fetched_at: Some(Instant::now()),
        });
        google
    }

    pub async fn check(&self, id_token: &str) -> Result<GoogleUser, ApiError> {
        let key_id = decode_header(id_token)
            .ok()
            .and_then(|header| header.kid)
            .ok_or(ApiError::InvalidGoogleToken)?;
        let key = self.key(&key_id).await?;

        // Besides the signature, check that Google made the token, that it was made for
        // our app and not someone else's, and that it hasn't expired.
        let mut rules = Validation::new(Algorithm::RS256);
        rules.set_required_spec_claims(&["exp", "iss", "aud", "sub"]);
        rules.set_issuer(&["https://accounts.google.com", "accounts.google.com"]);
        rules.set_audience(&[&self.client_id]);

        decode::<GoogleUser>(id_token, &key, &rules)
            .map(|token| token.claims)
            .map_err(|error| {
                tracing::info!(%error, "Google login refused");
                ApiError::InvalidGoogleToken
            })
    }

    /// Finds one of Google's public keys. Google replaces them regularly, so we fetch them
    /// again every hour, or sooner if a token uses a key we haven't seen.
    async fn key(&self, id: &str) -> Result<DecodingKey, ApiError> {
        let mut keys = self.keys.lock().await;
        let should_fetch = match keys.fetched_at.map(|time| time.elapsed()) {
            None => true,
            Some(age) if keys.set.find(id).is_none() => age > MIN_TIME_BETWEEN_FETCHES,
            Some(age) => age > REFRESH_KEYS_AFTER,
        };
        if should_fetch {
            keys.set = self.fetch_keys().await.map_err(|error| {
                tracing::error!(%error, "could not fetch Google's keys");
                ApiError::GoogleUnavailable
            })?;
            keys.fetched_at = Some(Instant::now());
        }

        let key = keys.set.find(id).ok_or(ApiError::InvalidGoogleToken)?;
        DecodingKey::from_jwk(key).map_err(|error| {
            tracing::error!(%error, "could not read Google's key");
            ApiError::Internal
        })
    }

    async fn fetch_keys(&self) -> reqwest::Result<JwkSet> {
        self.http
            .get(KEYS_URL)
            .send()
            .await?
            .error_for_status()?
            .json()
            .await
    }
}
