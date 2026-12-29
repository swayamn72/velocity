use super::tests::{Phone, live_ride};
use crate::rides::tests::{GET, PATCH, add, adult};
use crate::test_support::{Rider, TestApp};
use axum::http::StatusCode;
use serde_json::{Value, json};
use sqlx::PgPool;
use uuid::Uuid;

async fn listening(address: &str, ride: &str, rider: &Rider<'_>) -> Phone {
    let mut phone = Phone::connect(address, ride, &rider.token).await.unwrap();
    phone.expect("snapshot").await;
    phone.send(json!({ "type": "listen", "on": true })).await;
    phone.settle().await;
    phone
}

async fn talk(phone: &mut Phone, channel: &str) -> Value {
    // The server ignores a phone that asks for a turn too often.
    tokio::time::sleep(std::time::Duration::from_millis(210)).await;
    phone
        .send(json!({ "type": "talk", "channel": channel }))
        .await;
    phone.next().await
}

fn packet(channel: u8, user_id: &str, sound: &[u8]) -> Vec<u8> {
    let id: Uuid = user_id.parse().unwrap();
    [&[channel], id.as_bytes().as_slice(), sound].concat()
}

#[sqlx::test]
async fn one_rider_talks_at_a_time(database: PgPool) {
    let app = TestApp::new(database);
    let address = app.listen().await;
    let host = adult(&app, "host").await;
    let friend = adult(&app, "friend").await;
    let (ride, invite) = live_ride(&host, &friend).await;
    let quiet = adult(&app, "quiet").await;
    add(&host, &quiet, &invite).await;
    let host_id = host.id().await;
    let mut a = listening(&address, &ride, &host).await;
    let mut b = listening(&address, &ride, &friend).await;
    let mut off = Phone::connect(&address, &ride, &quiet.token).await.unwrap();
    off.expect("snapshot").await;

    a.send_sound(b"too early").await;
    assert_eq!(talk(&mut a, "group").await["type"], "talk_allowed");
    let news = b.expect("talking").await;
    assert_eq!(
        (&news["user_id"], &news["channel"]),
        (&json!(host_id), &json!("group"))
    );
    let refused = talk(&mut b, "group").await;
    assert_eq!(
        refused,
        json!({ "type": "talk_refused", "channel": "group", "by": host_id })
    );
    b.send_sound(b"without a turn").await;
    a.send_sound(&[7; 900]).await;
    a.send_sound(b"hello").await;
    assert_eq!(b.next_sound().await, packet(0, &host_id, b"hello"));

    a.send(json!({ "type": "talk_end" })).await;
    b.expect("talk_ended").await;
    assert_eq!(talk(&mut b, "group").await["type"], "talk_allowed");
    a.expect("talking").await;

    // Losing the connection also ends the turn.
    drop(b);
    a.expect("talk_ended").await;
    a.settle().await;
    // A phone with the walkie-talkie off heard nothing of all this.
    off.settle().await;
}

#[sqlx::test]
async fn the_closed_channel_is_really_closed(database: PgPool) {
    let app = TestApp::new(database);
    let address = app.listen().await;
    let host = adult(&app, "host").await;
    let friend = adult(&app, "friend").await;
    let (ride, invite) = live_ride(&host, &friend).await;
    let other = adult(&app, "other").await;
    add(&host, &other, &invite).await;
    let (host_id, friend_id) = (host.id().await, friend.id().await);
    let mut a = listening(&address, &ride, &host).await;
    let mut b = listening(&address, &ride, &friend).await;
    let mut c = listening(&address, &ride, &other).await;

    let refused = json!({ "type": "talk_refused", "channel": "closed", "by": null });
    assert_eq!(talk(&mut b, "closed").await, refused);
    assert_eq!(talk(&mut a, "closed").await["type"], "talk_allowed");
    a.send_sound(b"secret").await;
    a.send(json!({ "type": "talk_end" })).await;
    a.settle().await;
    b.settle().await;

    // Only the host decides.
    let member = format!("{ride}/members/{friend_id}");
    let choose = |is_in: bool| json!({ "closed_channel": is_in });
    let (status, _) = friend.send(PATCH, &member, choose(true)).await;
    assert_eq!(status, StatusCode::CONFLICT, "not even for themselves");
    let (status, _) = other.send(PATCH, &member, choose(true)).await;
    assert_eq!(status, StatusCode::NOT_FOUND);
    let (status, body) = host.send(PATCH, &member, choose(true)).await;
    assert_eq!(status, StatusCode::OK);
    let flags = |ride: &Value| -> Vec<Value> {
        let members = ride["details"]["members"].as_array().unwrap();
        members
            .iter()
            .map(|m| m["in_closed_channel"].clone())
            .collect()
    };
    assert_eq!(flags(&body), [json!(true), json!(true), json!(false)]);
    let (_, seen) = other.send(GET, &ride, Value::Null).await;
    assert_eq!(flags(&seen), [Value::Null, Value::Null, Value::Null]);
    for phone in [&mut a, &mut b, &mut c] {
        phone.expect("members_changed").await;
    }

    assert_eq!(talk(&mut a, "closed").await["type"], "talk_allowed");
    b.expect("talking").await;
    a.send_sound(b"hi").await;
    assert_eq!(b.next_sound().await, packet(1, &host_id, b"hi"));
    // The other channel is free at the same time.
    assert_eq!(talk(&mut c, "group").await["type"], "talk_allowed");
    a.expect("talking").await;
    b.expect("talking").await;
    c.send(json!({ "type": "talk_end" })).await;
    a.expect("talk_ended").await;
    b.expect("talk_ended").await;
    a.send(json!({ "type": "talk_end" })).await;
    b.expect("talk_ended").await;

    // Taken out while talking: silent at once.
    assert_eq!(talk(&mut b, "closed").await["type"], "talk_allowed");
    a.expect("talking").await;
    host.send(PATCH, &member, choose(false)).await;
    let news = [
        a.next().await["type"].clone(),
        a.next().await["type"].clone(),
    ];
    assert!(news.contains(&json!("talk_ended")), "{news:?}");
    b.expect("members_changed").await;
    assert_eq!(talk(&mut b, "closed").await, refused);
    c.expect("members_changed").await;
    c.settle().await;
}

#[sqlx::test]
async fn coming_back_does_not_reopen_the_closed_channel(database: PgPool) {
    let app = TestApp::new(database.clone());
    let host = adult(&app, "host").await;
    let friend = adult(&app, "friend").await;
    let (ride, _) = live_ride(&host, &friend).await;
    let member = format!("{ride}/members/{}", friend.id().await);
    host.send(PATCH, &member, json!({ "closed_channel": true }))
        .await;
    host.send(PATCH, &member, json!({ "status": "removed" }))
        .await;
    let (status, _) = host
        .send(PATCH, &member, json!({ "closed_channel": true }))
        .await;
    assert_eq!(status, StatusCode::NOT_FOUND);
    let (status, _) = host
        .send(PATCH, &member, json!({ "status": "approved" }))
        .await;
    assert_eq!(status, StatusCode::OK);
    let left: i64 = sqlx::query_scalar("SELECT count(*) FROM ride_members WHERE in_closed_channel")
        .fetch_one(&database)
        .await
        .unwrap();
    assert_eq!(left, 0);
}
