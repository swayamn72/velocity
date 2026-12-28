use crate::error::ApiError;
use jsonwebtoken::jwk::JwkSet;
use jsonwebtoken::{Algorithm, DecodingKey, Validation, decode, decode_header};
use serde::Deserialize;
use std::time::{Duration, Instant};
use tokio::sync::Mutex;

const REFRESH_KEYS_AFTER: Duration = Duration::from_secs(60 * 60);
const MIN_TIME_BETWEEN_FETCHES: Duration = Duration::from_secs(60);

/// Who can vouch for a rider.
#[derive(Clone, Copy, Debug)]
pub enum Company {
    Google,
    Apple,
}

impl Company {
    /// Where it publishes its keys.
    fn keys_url(self) -> &'static str {
        match self {
            Self::Google => "https://www.googleapis.com/oauth2/v3/certs",
            Self::Apple => "https://appleid.apple.com/auth/keys",
        }
    }

    /// How it names itself in a token.
    fn issuers(self) -> &'static [&'static str] {
        match self {
            Self::Google => &["https://accounts.google.com", "accounts.google.com"],
            Self::Apple => &["https://appleid.apple.com"],
        }
    }

    pub fn invalid_token(self) -> ApiError {
        match self {
            Self::Google => ApiError::InvalidGoogleToken,
            Self::Apple => ApiError::InvalidAppleToken,
        }
    }

    fn unavailable(self) -> ApiError {
        match self {
            Self::Google => ApiError::GoogleUnavailable,
            Self::Apple => ApiError::AppleUnavailable,
        }
    }
}

/// What the company tells us about a rider.
#[derive(Deserialize)]
pub struct VerifiedUser {
    /// The company's permanent ID for this account. Emails can change, this can't.
    #[serde(rename = "sub")]
    pub id: String,
    pub email: Option<String>,
    pub name: Option<String>,
    #[serde(rename = "picture")]
    pub photo_url: Option<String>,
    /// Only Apple sends it, because our app asks for it.
    pub nonce: Option<String>,
}

/// Checks logins from one company. It signs each ID token with a private key, and publishes
/// the matching public keys so that anyone can check the signature.
pub struct Provider {
    pub company: Company,
    /// Our app's ID at this company.
    client_id: String,
    http: reqwest::Client,
    keys: Mutex<Keys>,
}

struct Keys {
    set: JwkSet,
    fetched_at: Option<Instant>,
}

impl Provider {
    pub fn new(company: Company, client_id: String) -> anyhow::Result<Self> {
        Ok(Self {
            company,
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

    /// Uses these keys instead of fetching the real ones.
    #[cfg(test)]
    pub fn with_keys(company: Company, client_id: &str, set: JwkSet) -> Self {
        let mut provider = Self::new(company, client_id.to_owned()).unwrap();
        provider.keys = Mutex::new(Keys {
            set,
            fetched_at: Some(Instant::now()),
        });
        provider
    }

    pub async fn check(&self, id_token: &str) -> Result<VerifiedUser, ApiError> {
        let key_id = decode_header(id_token)
            .ok()
            .and_then(|header| header.kid)
            .ok_or(self.company.invalid_token())?;
        let key = self.key(&key_id).await?;

        // Besides the signature, check that this company made the token, that it was made for
        // our app and not someone else's, and that it hasn't expired.
        let mut rules = Validation::new(Algorithm::RS256);
        rules.set_required_spec_claims(&["exp", "iss", "aud", "sub"]);
        rules.set_issuer(self.company.issuers());
        rules.set_audience(&[&self.client_id]);

        decode::<VerifiedUser>(id_token, &key, &rules)
            .map(|token| token.claims)
            .map_err(|error| {
                tracing::info!(%error, company = ?self.company, "login refused");
                self.company.invalid_token()
            })
    }

    /// Finds one of the company's public keys. They are replaced regularly, so we fetch them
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
                tracing::error!(%error, company = ?self.company, "could not fetch the login keys");
                self.company.unavailable()
            })?;
            keys.fetched_at = Some(Instant::now());
        }

        let key = keys.set.find(id).ok_or(self.company.invalid_token())?;
        DecodingKey::from_jwk(key).map_err(|error| {
            tracing::error!(%error, "could not read a login key");
            ApiError::Internal
        })
    }

    async fn fetch_keys(&self) -> reqwest::Result<JwkSet> {
        self.http
            .get(self.company.keys_url())
            .send()
            .await?
            .error_for_status()?
            .json()
            .await
    }
}
