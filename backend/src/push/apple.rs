use super::{Kind, Notification, Opens};
use jsonwebtoken::{Algorithm, EncodingKey, Header, encode, get_current_timestamp};
use serde_json::json;
use std::sync::Mutex;
use std::time::{Duration, Instant};

pub const LIVE_URL: &str = "https://api.push.apple.com";
/// For apps installed from Xcode instead of TestFlight or the App Store.
pub const TEST_URL: &str = "https://api.sandbox.push.apple.com";

/// Apple accepts a login token for an hour, and doesn't want a new one too often.
const LOGIN_LASTS: Duration = Duration::from_secs(50 * 60);
const TRIES: u32 = 3;
/// Old news about a ride is confusing, so Apple drops it if the phone stays off this long.
const KEEP_FOR_SECONDS: u64 = 60 * 60;

/// Apple's notification service.
pub struct Apple {
    pub url: String,
    pub key: EncodingKey,
    pub key_id: String,
    pub team_id: String,
    /// The app's bundle ID.
    pub app_id: String,
    http: reqwest::Client,
    login: Mutex<Option<(String, Instant)>>,
}

#[derive(Debug, PartialEq)]
pub enum Outcome {
    Sent,
    /// This phone can't be reached any more.
    Gone,
    Failed,
}

impl Apple {
    pub fn new(
        url: &str,
        key: EncodingKey,
        key_id: String,
        team_id: String,
        app_id: String,
    ) -> anyhow::Result<Self> {
        Ok(Self {
            url: url.to_owned(),
            key,
            key_id,
            team_id,
            app_id,
            http: reqwest::Client::builder()
                .timeout(Duration::from_secs(10))
                .build()?,
            login: Mutex::new(None),
        })
    }

    pub async fn send(&self, token: &str, notification: &Notification) -> Outcome {
        for attempt in 0..TRIES {
            if attempt > 0 {
                tokio::time::sleep(Duration::from_secs(1 << attempt)).await;
            }
            let reply = match self.try_once(token, notification).await {
                Ok(reply) => reply,
                Err(error) => {
                    tracing::warn!(%error, "could not reach Apple");
                    continue;
                }
            };
            let status = reply.status();
            if status.is_success() {
                return Outcome::Sent;
            }
            let reason = reply.text().await.unwrap_or_default();
            if status.as_u16() == 410 || reason.contains("BadDeviceToken") {
                return Outcome::Gone;
            }
            tracing::warn!(%status, reason, "Apple refused a notification");
            // Trying again only helps if the problem is on Apple's side.
            if !status.is_server_error() && status.as_u16() != 429 {
                return Outcome::Failed;
            }
        }
        Outcome::Failed
    }

    async fn try_once(
        &self,
        token: &str,
        notification: &Notification,
    ) -> anyhow::Result<reqwest::Response> {
        let level = if notification.kind == Kind::Help {
            "time-sensitive"
        } else {
            "active"
        };
        let mut body = json!({
            "aps": {
                "alert": { "title": notification.title, "body": notification.body },
                "sound": "default",
                "interruption-level": level,
            },
        });
        let (name, id) = match notification.opens {
            Opens::Ride(id) => ("ride_id", id),
            Opens::Post(id) => ("post_id", id),
            Opens::Rider(id) => ("rider_id", id),
        };
        body[name] = json!(id);
        let reply = self
            .http
            .post(format!("{}/3/device/{token}", self.url))
            .bearer_auth(self.login()?)
            .header("apns-topic", &self.app_id)
            .header("apns-push-type", "alert")
            .header("apns-priority", "10")
            .header(
                "apns-expiration",
                (get_current_timestamp() + KEEP_FOR_SECONDS).to_string(),
            )
            .header("apns-collapse-id", notification.id.to_string())
            .json(&body)
            .send()
            .await?;
        Ok(reply)
    }

    /// Proves to Apple that this is our server.
    fn login(&self) -> anyhow::Result<String> {
        let mut login = self.login.lock().unwrap();
        if let Some((token, made_at)) = &*login
            && made_at.elapsed() < LOGIN_LASTS
        {
            return Ok(token.clone());
        }
        let mut header = Header::new(Algorithm::ES256);
        header.kid = Some(self.key_id.clone());
        let claims = json!({ "iss": self.team_id, "iat": get_current_timestamp() });
        let token = encode(&header, &claims, &self.key)?;
        *login = Some((token.clone(), Instant::now()));
        Ok(token)
    }
}
