use crate::test_support::{SECRET, TestApp, google_claims, sign_like_google};
use axum::http::{Method, StatusCode};
use serde_json::{Value, json};
use sqlx::PgPool;
use uuid::Uuid;

async fn log_in_with(app: &TestApp, id_token: &str) -> (StatusCode, Value) {
    let body = json!({ "id_token": id_token, "platform": "android" });
    app.post("/auth/google", body).await
}

async fn refresh(app: &TestApp, token: &str) -> (StatusCode, Value) {
    app.post("/auth/refresh", json!({ "refresh_token": token }))
        .await
}

async fn log_out(app: &TestApp, access_token: &str) -> (StatusCode, Value) {
    app.send_as(access_token, Method::POST, "/auth/logout", Value::Null)
        .await
}

/// Logs in as the same rider each time and returns the access token and refresh token.
async fn log_in(app: &TestApp) -> (String, String) {
    let (status, body) = log_in_with(app, &sign_like_google(&google_claims("rider-1"))).await;
    assert_eq!(status, StatusCode::OK);
    (text(&body, "access_token"), text(&body, "refresh_token"))
}

fn text(body: &Value, field: &str) -> String {
    body[field].as_str().unwrap().to_owned()
}

fn error(status: StatusCode, name: &str) -> (StatusCode, Value) {
    (status, json!({ "error": name }))
}

async fn count(database: &PgPool, sql: &'static str) -> i64 {
    sqlx::query_scalar(sql).fetch_one(database).await.unwrap()
}

#[sqlx::test]
async fn logging_in_twice_uses_the_same_account(database: PgPool) {
    let app = TestApp::new(database.clone());
    log_in(&app).await;
    // The rider picks another name here, then changes their email at Google.
    sqlx::query("UPDATE users SET name = 'Ash'")
        .execute(&database)
        .await
        .unwrap();
    let mut claims = google_claims("rider-1");
    claims["email"] = json!("new@example.com");
    log_in_with(&app, &sign_like_google(&claims)).await;

    let (name, email): (String, String) = sqlx::query_as("SELECT name, email FROM users")
        .fetch_one(&database)
        .await
        .unwrap();
    assert_eq!((name.as_str(), email.as_str()), ("Ash", "new@example.com"));
    assert_eq!(count(&database, "SELECT count(*) FROM users").await, 1);
    assert_eq!(count(&database, "SELECT count(*) FROM sessions").await, 2);
}

#[sqlx::test]
async fn different_google_accounts_get_different_accounts(database: PgPool) {
    let app = TestApp::new(database.clone());
    // The same email on purpose: only Google's ID decides who someone is.
    for id in ["rider-1", "rider-2"] {
        let token = sign_like_google(&google_claims(id));
        assert_eq!(log_in_with(&app, &token).await.0, StatusCode::OK);
    }
    assert_eq!(count(&database, "SELECT count(*) FROM users").await, 2);
}

#[sqlx::test]
async fn bad_google_tokens_are_refused(database: PgPool) {
    let app = TestApp::new(database.clone());
    let changed = |field: &str, value: Value| {
        let mut claims = google_claims("rider-1");
        claims[field] = value;
        sign_like_google(&claims)
    };
    let without = |field: &str| {
        let mut claims = google_claims("rider-1");
        claims.as_object_mut().unwrap().remove(field);
        sign_like_google(&claims)
    };
    // One rider's details with another token's signature.
    let forged = {
        let real = sign_like_google(&google_claims("rider-1"));
        let other = sign_like_google(&google_claims("rider-2"));
        let (details, _) = real.rsplit_once('.').unwrap();
        let (_, signature) = other.rsplit_once('.').unwrap();
        format!("{details}.{signature}")
    };
    // Signed with a secret instead of Google's kind of key.
    let wrong_kind = {
        let mut header = jsonwebtoken::Header::new(jsonwebtoken::Algorithm::HS256);
        header.kid = Some("test-key".to_owned());
        let key = jsonwebtoken::EncodingKey::from_secret(SECRET.as_bytes()).unwrap();
        jsonwebtoken::encode(&header, &google_claims("rider-1"), &key).unwrap()
    };

    for (reason, token) in [
        ("made for another app", changed("aud", json!("other-app"))),
        (
            "not from Google",
            changed("iss", json!("https://evil.example")),
        ),
        ("expired", changed("exp", json!(1_000_000_000))),
        ("no app", without("aud")),
        ("no issuer", without("iss")),
        ("no expiry", without("exp")),
        ("no ID", without("sub")),
        ("forged", forged),
        ("wrong kind of signature", wrong_kind),
        ("nonsense", "nonsense".to_owned()),
    ] {
        assert_eq!(
            log_in_with(&app, &token).await,
            error(StatusCode::UNAUTHORIZED, "invalid_google_token"),
            "{reason}"
        );
    }
    assert_eq!(count(&database, "SELECT count(*) FROM users").await, 0);
}

#[sqlx::test]
async fn broken_requests_get_our_error_format(database: PgPool) {
    let app = TestApp::new(database);
    assert_eq!(
        app.post("/auth/google", json!({})).await,
        error(StatusCode::BAD_REQUEST, "invalid_request")
    );
}

#[sqlx::test]
async fn the_database_never_holds_the_real_refresh_token(database: PgPool) {
    let app = TestApp::new(database.clone());
    let (_, token) = log_in(&app).await;
    let saved: String = sqlx::query_scalar("SELECT refresh_token_hash FROM sessions")
        .fetch_one(&database)
        .await
        .unwrap();
    assert_ne!(saved, token);
}

#[sqlx::test]
async fn a_phone_that_missed_the_reply_can_retry(database: PgPool) {
    let app = TestApp::new(database);
    let (_, first) = log_in(&app).await;
    // The replies are lost, so the phone keeps using its first token.
    assert_eq!(refresh(&app, &first).await.0, StatusCode::OK);
    let (status, body) = refresh(&app, &first).await;
    assert_eq!(status, StatusCode::OK);
    // The token from the retry works.
    assert_eq!(
        refresh(&app, &text(&body, "refresh_token")).await.0,
        StatusCode::OK
    );
}

#[sqlx::test]
async fn an_old_refresh_token_ends_the_session(database: PgPool) {
    let app = TestApp::new(database);
    let (_, first) = log_in(&app).await;
    let second = text(&refresh(&app, &first).await.1, "refresh_token");
    let third = text(&refresh(&app, &second).await.1, "refresh_token");

    let logged_out = error(StatusCode::UNAUTHORIZED, "not_logged_in");
    assert_eq!(refresh(&app, &first).await, logged_out);
    assert_eq!(refresh(&app, &third).await, logged_out);
}

#[sqlx::test]
async fn an_expired_session_cannot_refresh(database: PgPool) {
    let app = TestApp::new(database.clone());
    let (_, token) = log_in(&app).await;
    sqlx::query("UPDATE sessions SET expires_at = now()")
        .execute(&database)
        .await
        .unwrap();
    assert_eq!(refresh(&app, &token).await.0, StatusCode::UNAUTHORIZED);
}

#[sqlx::test]
async fn logout_ends_only_this_session(database: PgPool) {
    let app = TestApp::new(database);
    let (access, first) = log_in(&app).await;
    let (_, second) = log_in(&app).await;

    assert_eq!(log_out(&app, &access).await.0, StatusCode::NO_CONTENT);
    assert_eq!(refresh(&app, &first).await.0, StatusCode::UNAUTHORIZED);
    assert_eq!(refresh(&app, &second).await.0, StatusCode::OK);
}

#[sqlx::test]
async fn fake_access_tokens_are_refused(database: PgPool) {
    let app = TestApp::new(database);
    let id = Uuid::new_v4();
    let forged = super::access::create("some-other-secret", id, id).unwrap();
    let expired = {
        let claims = json!({ "sub": id, "sid": id, "exp": 1_000_000_000 });
        let key = jsonwebtoken::EncodingKey::from_secret(SECRET.as_bytes()).unwrap();
        jsonwebtoken::encode(&jsonwebtoken::Header::default(), &claims, &key).unwrap()
    };
    for token in ["", "nonsense", &forged, &expired] {
        assert_eq!(
            log_out(&app, token).await,
            error(StatusCode::UNAUTHORIZED, "not_logged_in")
        );
    }
}
