use super::Push;
use super::apple::Apple;
use crate::rides::tests::{GET, PATCH, POST, PUT, act, add, adult, create, join, new_ride};
use crate::test_support::{Rider, TestApp, error};
use axum::Router;
use axum::extract::{Path, State};
use axum::http::{HeaderMap, Method, StatusCode};
use axum::routing::post;
use jsonwebtoken::{EncodingKey, decode_header};
use serde_json::{Value, json};
use sqlx::PgPool;
use std::sync::{Arc, Mutex};
use std::time::Duration;
use uuid::Uuid;

type Received = Arc<Mutex<Vec<(String, HeaderMap, Value)>>>;

/// Plays the part of Apple. The phone "dead..." doesn't have the app any more.
async fn fake_apple() -> (Push, Received) {
    async fn receive(
        State(received): State<Received>,
        Path(token): Path<String>,
        headers: HeaderMap,
        body: String,
    ) -> StatusCode {
        let is_gone = token.starts_with("dead");
        let body = serde_json::from_str(&body).unwrap();
        received.lock().unwrap().push((token, headers, body));
        if is_gone {
            StatusCode::GONE
        } else {
            StatusCode::OK
        }
    }
    let received = Received::default();
    let routes = Router::new()
        .route("/3/device/{token}", post(receive))
        .with_state(received.clone());
    let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
    let url = format!("http://{}", listener.local_addr().unwrap());
    tokio::spawn(axum::serve(listener, routes).into_future());

    // It was made for these tests and protects nothing.
    let key = EncodingKey::from_ec_der(include_bytes!("test_apple_key.der"));
    let apple = Apple::new(&url, key, "KEY".into(), "TEAM".into(), "app.test".into()).unwrap();
    (Push::new(Some(apple)), received)
}

/// Waits for this many notifications, and returns who got them and their titles.
async fn wait_for(received: &Received, count: usize) -> Vec<(String, String)> {
    for _ in 0..100 {
        if received.lock().unwrap().len() >= count {
            break;
        }
        tokio::time::sleep(Duration::from_millis(20)).await;
    }
    // A moment more, to notice one too many.
    tokio::time::sleep(Duration::from_millis(100)).await;
    let mut list: Vec<_> = received
        .lock()
        .unwrap()
        .drain(..)
        .map(|(token, _, body)| {
            let title = body["aps"]["alert"]["title"].as_str().unwrap().to_owned();
            (token, title)
        })
        .collect();
    list.sort();
    assert_eq!(list.len(), count, "{list:?}");
    list
}

async fn save_token(rider: &Rider<'_>, token: &str) {
    let body = json!({ "push_token": token });
    let (status, _) = rider.send(PUT, "/me/push-token", body).await;
    assert_eq!(status, StatusCode::NO_CONTENT);
}

/// Tests log in as Android phones, but only iPhones get notifications for now.
async fn iphone<'a>(app: &'a TestApp, name: &str, token: &str) -> Rider<'a> {
    let rider = adult(app, name).await;
    rider.send(PATCH, "/me", json!({ "name": name })).await;
    save_token(&rider, token).await;
    sqlx::query("UPDATE sessions SET platform = 'ios'")
        .execute(&app.state().database)
        .await
        .unwrap();
    rider
}

fn token(letter: char) -> String {
    letter.to_string().repeat(64)
}

#[sqlx::test]
async fn the_right_phones_hear_about_a_ride(database: PgPool) {
    let (push, received) = fake_apple().await;
    let app = TestApp::with_push(database, push);
    let (a, b, c) = (token('a'), token('b'), token('c'));
    let host = iphone(&app, "Asha", &a).await;
    let friend = iphone(&app, "Kabir", &b).await;
    let _outsider = iphone(&app, "Zoya", &c).await;
    let (ride, invite) = create(&host, new_ride()).await;

    join(&friend, &invite).await;
    join(&friend, &invite).await;
    let list = wait_for(&received, 1).await;
    assert_eq!(list, [(a.clone(), "Kabir wants to join".to_owned())]);

    let member = format!("{ride}/members/{}", friend.id().await);
    for _ in 0..2 {
        host.send(PATCH, &member, json!({ "status": "approved" }))
            .await;
    }
    let list = wait_for(&received, 1).await;
    assert_eq!(list, [(b.clone(), "You're in".to_owned())]);

    act(&host, &ride, "start").await;
    act(&host, &ride, "start").await;
    let list = wait_for(&received, 1).await;
    assert_eq!(list, [(b, "The ride has started".to_owned())]);

    let help = json!({ "id": Uuid::new_v4(), "type": "help" });
    let signals = format!("{ride}/signals");
    friend.send(POST, &signals, help.clone()).await;
    friend.send(POST, &signals, help.clone()).await;
    tokio::time::sleep(Duration::from_millis(200)).await;
    let (_, headers, body) = received.lock().unwrap()[0].clone();
    assert_eq!(headers["apns-topic"], "app.test");
    assert_eq!(headers["apns-collapse-id"], help["id"].as_str().unwrap());
    let login = headers["authorization"].to_str().unwrap();
    let login = decode_header(login.trim_start_matches("Bearer ")).unwrap();
    assert_eq!(login.kid.as_deref(), Some("KEY"));
    assert_eq!(body["aps"]["interruption-level"], "time-sensitive");
    assert!(ride.ends_with(body["ride_id"].as_str().unwrap()));
    let list = wait_for(&received, 1).await;
    assert_eq!(list, [(a, "Kabir needs help".to_owned())]);
}

#[sqlx::test]
async fn phones_that_are_gone_are_forgotten(database: PgPool) {
    let (push, received) = fake_apple().await;
    let app = TestApp::with_push(database.clone(), push);
    let host = iphone(&app, "Asha", &token('a')).await;
    let friend = iphone(&app, "Kabir", &"dead".repeat(16)).await;
    let (ride, invite) = create(&host, new_ride()).await;
    add(&host, &friend, &invite).await;
    wait_for(&received, 2).await;
    act(&host, &ride, "start").await;
    wait_for(&received, 0).await;
    let left: i64 = sqlx::query_scalar("SELECT count(push_token) FROM sessions")
        .fetch_one(&database)
        .await
        .unwrap();
    assert_eq!(left, 1);
}

#[sqlx::test]
async fn a_phone_belongs_to_its_newest_login(database: PgPool) {
    let app = TestApp::new(database.clone());
    let first = adult(&app, "first").await;
    let second = adult(&app, "second").await;
    save_token(&first, &token('a')).await;
    save_token(&second, &token('a')).await;
    let left: i64 = sqlx::query_scalar("SELECT count(push_token) FROM sessions")
        .fetch_one(&database)
        .await
        .unwrap();
    assert_eq!(left, 1);

    let bad = json!({ "push_token": format!("../{}", token('a')) });
    assert_eq!(
        first.send(PUT, "/me/push-token", bad).await,
        error(StatusCode::BAD_REQUEST, "invalid_request")
    );
    second
        .send(PUT, "/me/push-token", json!({ "push_token": null }))
        .await;
    assert_eq!(second.send(GET, "/me", Value::Null).await.0, StatusCode::OK);
}

#[sqlx::test]
async fn riders_choose_what_they_hear_about(database: PgPool) {
    let (push, received) = fake_apple().await;
    let app = TestApp::with_push(database, push);
    let (a, b) = (token('a'), token('b'));
    let asha = iphone(&app, "Asha", &a).await;
    let kabir = iphone(&app, "Kabir", &b).await;
    let (asha_id, kabir_id) = (asha.id().await, kabir.id().await);

    // Following twice within an hour is told once.
    let follow = format!("/riders/{asha_id}/follow");
    for method in [PUT, Method::DELETE, PUT] {
        kabir.send(method, &follow, Value::Null).await;
    }
    tokio::time::sleep(Duration::from_millis(200)).await;
    assert_eq!(received.lock().unwrap()[0].2["rider_id"], kabir_id);
    let list = wait_for(&received, 1).await;
    assert_eq!(list, [(a.clone(), "Kabir follows you".to_owned())]);

    // Likes and comments are off at first.
    let (_, post) = asha.send(POST, "/posts", json!({ "text": "Hi" })).await;
    let post = format!("/posts/{}", post["id"].as_str().unwrap());
    let comment = json!({ "text": "Nice" });
    kabir
        .send(POST, &format!("{post}/comments"), comment.clone())
        .await;
    wait_for(&received, 0).await;
    let (_, settings) = asha.send(GET, "/me/notifications", Value::Null).await;
    let expected = json!({ "signals": true, "requests": true, "followers": true, "posts": false });
    assert_eq!(settings, expected);

    let new = json!({ "signals": false, "requests": false, "followers": true, "posts": true });
    let (status, _) = asha.send(PUT, "/me/notifications", new.clone()).await;
    assert_eq!(status, StatusCode::OK);
    let (_, settings) = asha.send(GET, "/me/notifications", Value::Null).await;
    assert_eq!(settings, new);
    kabir.send(PUT, &format!("{post}/like"), Value::Null).await;
    kabir
        .send(POST, &format!("{post}/comments"), comment.clone())
        .await;
    // Nobody hears about their own comments.
    asha.send(POST, &format!("{post}/comments"), comment).await;
    let list = wait_for(&received, 2).await;
    let titles: Vec<_> = list.iter().map(|(_, title)| title.as_str()).collect();
    assert_eq!(
        titles,
        ["Kabir commented on your post", "Kabir liked your post"]
    );

    // Requests and fuel are off now, but help always arrives.
    let (ride, invite) = create(&asha, new_ride()).await;
    join(&kabir, &invite).await;
    let member = format!("{ride}/members/{kabir_id}");
    asha.send(PATCH, &member, json!({ "status": "approved" }))
        .await;
    act(&asha, &ride, "start").await;
    wait_for(&received, 2).await;
    for kind in ["fuel", "help"] {
        let signal = json!({ "id": Uuid::new_v4(), "type": kind });
        kabir.send(POST, &format!("{ride}/signals"), signal).await;
    }
    let list = wait_for(&received, 1).await;
    assert_eq!(list, [(a, "Kabir needs help".to_owned())]);
}
