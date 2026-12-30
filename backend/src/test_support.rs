//! Helpers shared by the tests.

use crate::app::{AppState, router};
use crate::auth::provider::{Company, Provider};
use crate::limits::{LoginLimits, RequestLimits};
use crate::live::Live;
use crate::maps::Maps;
use crate::push::Push;
use axum::body::Body;
use axum::http::header::{AUTHORIZATION, CONTENT_TYPE};
use axum::http::{Method, Request, StatusCode};
use http_body_util::BodyExt;
use jsonwebtoken::jwk::{Jwk, JwkSet};
use jsonwebtoken::{Algorithm, EncodingKey, Header, encode, get_current_timestamp};
use serde_json::{Value, json};
use sqlx::PgPool;
use std::sync::Arc;
use tower::ServiceExt;

pub const SECRET: &str = "a-secret-used-only-by-the-tests!";

const CLIENT_ID: &str = "velocity-tests";
const KEY_ID: &str = "test-key";

/// Plays the part of Google's and Apple's private key. It was made for these tests and protects nothing.
fn google_key() -> EncodingKey {
    EncodingKey::from_rsa_der(include_bytes!("auth/test_google_key.der"))
}

/// What Google would put in a valid ID token for this rider.
pub fn google_claims(google_id: &str) -> Value {
    json!({
        "iss": "https://accounts.google.com",
        "aud": CLIENT_ID,
        "sub": google_id,
        "email": "rider@example.com",
        "name": "Asha",
        "picture": "https://example.com/asha.jpg",
        "exp": get_current_timestamp() + 3600,
    })
}

pub fn sign_like_google(claims: &Value) -> String {
    let mut header = Header::new(Algorithm::RS256);
    header.kid = Some(KEY_ID.to_owned());
    encode(&header, claims, &google_key()).unwrap()
}

/// The real app, except that it trusts our test key instead of Google's and Apple's.
pub struct TestApp {
    state: AppState,
}

impl TestApp {
    pub fn new(database: PgPool) -> Self {
        Self::with_push(database, Push::default())
    }

    pub fn with_maps(database: PgPool, maps: Maps) -> Self {
        let mut app = Self::new(database);
        app.state.maps = maps;
        app
    }

    pub fn with_push(database: PgPool, push: Push) -> Self {
        let mut public_key = Jwk::from_encoding_key(&google_key(), Algorithm::RS256).unwrap();
        public_key.common.key_id = Some(KEY_ID.to_owned());
        let keys = JwkSet {
            keys: vec![public_key],
        };
        let state = AppState {
            database,
            auth_secret: SECRET.into(),
            google: Arc::new(Provider::with_keys(
                Company::Google,
                CLIENT_ID,
                keys.clone(),
            )),
            apple: Arc::new(Provider::with_keys(Company::Apple, CLIENT_ID, keys)),
            live: Live::default(),
            limits: RequestLimits::default(),
            logins: LoginLimits::new(Some("x-forwarded-for".to_owned())),
            push,
            maps: Maps::new(None, 0),
        };
        Self { state }
    }

    pub fn state(&self) -> &AppState {
        &self.state
    }

    /// Starts a real server on a free port and returns its address.
    pub async fn listen(&self) -> String {
        let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
        let address = listener.local_addr().unwrap().to_string();
        let server = axum::serve(listener, router(self.state.clone()));
        tokio::spawn(server.into_future());
        address
    }

    pub fn live_rides(&self) -> usize {
        self.state.live.count()
    }

    pub async fn get_status(&self, path: &str) -> StatusCode {
        self.send(Request::get(path).body(Body::empty()).unwrap())
            .await
            .0
    }

    pub async fn post(&self, path: &str, body: Value) -> (StatusCode, Value) {
        let request = Request::post(path)
            .header(CONTENT_TYPE, "application/json")
            .body(Body::from(body.to_string()))
            .unwrap();
        self.send(request).await
    }

    /// Sends a request as the rider who owns this access token.
    pub async fn send_as(
        &self,
        access_token: &str,
        method: Method,
        path: &str,
        body: Value,
    ) -> (StatusCode, Value) {
        let request = Request::builder()
            .method(method)
            .uri(path)
            .header(AUTHORIZATION, format!("Bearer {access_token}"))
            .header(CONTENT_TYPE, "application/json")
            .body(Body::from(body.to_string()))
            .unwrap();
        self.send(request).await
    }

    /// Sends a photo and returns the status and its ID.
    pub async fn upload(&self, access_token: &str, image: Vec<u8>) -> (StatusCode, Value) {
        let request = Request::post("/photos")
            .header(AUTHORIZATION, format!("Bearer {access_token}"))
            .header(CONTENT_TYPE, "image/jpeg")
            .body(Body::from(image))
            .unwrap();
        self.send(request).await
    }

    /// Returns the status and the JSON body, or `null` if the body is not JSON.
    pub async fn send(&self, request: Request<Body>) -> (StatusCode, Value) {
        let response = router(self.state.clone()).oneshot(request).await.unwrap();
        let status = response.status();
        let body = response.into_body().collect().await.unwrap().to_bytes();
        (status, serde_json::from_slice(&body).unwrap_or(Value::Null))
    }
}

/// A logged-in rider who can send requests.
pub struct Rider<'a> {
    app: &'a TestApp,
    pub token: String,
}

impl<'a> Rider<'a> {
    pub async fn log_in(app: &'a TestApp, google_id: &str) -> Self {
        let id_token = sign_like_google(&google_claims(google_id));
        let body = json!({ "id_token": id_token, "platform": "android" });
        let (status, reply) = app.post("/auth/google", body).await;
        assert_eq!(status, StatusCode::OK);
        let token = reply["access_token"].as_str().unwrap().to_owned();
        Self { app, token }
    }

    pub async fn send(&self, method: Method, path: &str, body: Value) -> (StatusCode, Value) {
        self.app.send_as(&self.token, method, path, body).await
    }

    pub async fn id(&self) -> String {
        self.profile().await["id"].as_str().unwrap().to_owned()
    }

    pub async fn profile(&self) -> Value {
        let (status, body) = self.send(Method::GET, "/me", Value::Null).await;
        assert_eq!(status, StatusCode::OK);
        body
    }
}

pub fn error(status: StatusCode, name: &str) -> (StatusCode, Value) {
    (status, json!({ "error": name }))
}
