use crate::auth::access;
use crate::limits::MAX_REQUESTS_PER_MINUTE;
use crate::rides::tests::{
    DELETE, GET, PATCH, POST, PUT, act, add, adult, create, new_ride, not_found,
};
use crate::test_support::{Rider, SECRET, TestApp, error};
use axum::http::StatusCode;
use futures_util::{SinkExt, StreamExt};
use serde_json::{Value, json};
use sqlx::PgPool;
use std::time::{Duration, Instant};
use tokio::net::TcpStream;
use tokio::time::timeout;
use tokio_tungstenite::tungstenite::{Error, Message, client::IntoClientRequest};
use tokio_tungstenite::{MaybeTlsStream, WebSocketStream, connect_async};
use uuid::Uuid;

/// The live map on one phone.
pub struct Phone(WebSocketStream<MaybeTlsStream<TcpStream>>);

impl Phone {
    /// Fails with the status of the reply if the server refuses.
    pub async fn connect(address: &str, ride: &str, token: &str) -> Result<Self, u16> {
        let mut request = format!("ws://{address}{ride}/live")
            .into_client_request()
            .unwrap();
        let token = format!("Bearer {token}").parse().unwrap();
        request.headers_mut().insert("authorization", token);
        match connect_async(request).await {
            Ok((socket, _)) => Ok(Self(socket)),
            Err(Error::Http(response)) => Err(response.status().as_u16()),
            Err(error) => panic!("{error}"),
        }
    }

    pub async fn send(&mut self, message: Value) {
        let text = message.to_string();
        self.0.send(Message::text(text)).await.unwrap();
    }

    async fn move_to(&mut self, lat: f64, lng: f64) {
        self.send(json!({ "type": "location", "lat": lat, "lng": lng, "heading": 90 }))
            .await;
    }

    /// The next message, or `null` when the server closed the connection.
    pub async fn next(&mut self) -> Value {
        let wait = async {
            loop {
                match self.0.next().await {
                    Some(Ok(Message::Text(text))) => return serde_json::from_str(&text).unwrap(),
                    Some(Ok(Message::Close(_)) | Err(_)) | None => return Value::Null,
                    Some(Ok(_)) => {}
                }
            }
        };
        timeout(Duration::from_secs(5), wait)
            .await
            .expect("no message came")
    }

    pub async fn expect(&mut self, kind: &str) -> Value {
        let message = self.next().await;
        assert_eq!(message["type"], kind, "{message}");
        message
    }

    pub async fn send_sound(&mut self, sound: &[u8]) {
        self.0.send(Message::binary(sound.to_vec())).await.unwrap();
    }

    /// The next piece of sound. Fails if something else comes first.
    pub async fn next_sound(&mut self) -> Vec<u8> {
        let wait = async {
            loop {
                match self.0.next().await {
                    Some(Ok(Message::Binary(sound))) => return sound.to_vec(),
                    Some(Ok(Message::Ping(_) | Message::Pong(_))) => {}
                    other => panic!("expected sound, got {other:?}"),
                }
            }
        };
        timeout(Duration::from_secs(5), wait)
            .await
            .expect("no sound came")
    }

    /// Waits until the server has handled everything from this phone, and checks that
    /// nothing else was on its way to it.
    pub async fn settle(&mut self) {
        tokio::time::sleep(Duration::from_millis(100)).await;
        self.0.send(Message::Ping("settle".into())).await.unwrap();
        let wait = async {
            loop {
                match self.0.next().await {
                    Some(Ok(Message::Pong(data))) if data == "settle" => return,
                    Some(Ok(Message::Ping(_) | Message::Pong(_))) => {}
                    other => panic!("expected nothing, got {other:?}"),
                }
            }
        };
        timeout(Duration::from_secs(5), wait)
            .await
            .expect("no answer to the ping");
    }

    async fn expect_goodbye(&mut self, kind: &str) {
        self.expect(kind).await;
        assert_eq!(self.next().await, Value::Null, "closed");
    }
}

/// A live ride with a host and a friend.
pub async fn live_ride(host: &Rider<'_>, friend: &Rider<'_>) -> (String, String) {
    let (ride, invite) = create(host, new_ride()).await;
    add(host, friend, &invite).await;
    act(host, &ride, "start").await;
    (ride, invite)
}

fn signal(kind: &str) -> Value {
    json!({ "id": Uuid::new_v4(), "type": kind, "lat": 19.0, "lng": 72.8 })
}

#[sqlx::test]
async fn riders_see_each_other_move(database: PgPool) {
    let app = TestApp::new(database);
    let address = app.listen().await;
    let host = adult(&app, "host").await;
    let friend = adult(&app, "friend").await;
    let (ride, _) = live_ride(&host, &friend).await;

    let mut a = Phone::connect(&address, &ride, &host.token).await.unwrap();
    let mut b = Phone::connect(&address, &ride, &friend.token)
        .await
        .unwrap();
    assert_eq!(a.expect("snapshot").await["locations"], json!([]));
    b.expect("snapshot").await;

    // Things the server can't use are ignored and don't break the connection.
    a.send(json!({ "type": "something_new" })).await;
    a.move_to(91.0, 0.0).await;
    a.move_to(19.05, 72.82).await;
    b.move_to(19.06, 72.83).await;
    let batch = b.expect("locations").await;
    let locations = batch["locations"].as_array().unwrap();
    assert_eq!(locations.len(), 2, "both riders in one message");
    let host_id = host.id().await;
    let hosts = locations.iter().find(|l| l["user_id"] == host_id).unwrap();
    assert_eq!(
        (&hosts["lat"], &hosts["heading"]),
        (&json!(19.05), &json!(90))
    );
    assert!(hosts["received_at"].is_string());
    assert!(!batch.to_string().contains("speed"));

    // Someone who connects later sees everyone at once.
    drop(b);
    let mut b = Phone::connect(&address, &ride, &friend.token)
        .await
        .unwrap();
    let snapshot = b.expect("snapshot").await;
    assert_eq!(snapshot["locations"].as_array().unwrap().len(), 2);
}

#[sqlx::test]
async fn only_riders_in_a_live_ride_can_connect(database: PgPool) {
    let app = TestApp::new(database);
    let address = app.listen().await;
    let host = adult(&app, "host").await;
    let outsider = adult(&app, "outsider").await;
    let (ride, invite) = create(&host, new_ride()).await;

    let refused = |result: Result<Phone, u16>| result.err().unwrap();
    assert_eq!(
        refused(Phone::connect(&address, &ride, "nonsense").await),
        401
    );
    assert_eq!(
        refused(Phone::connect(&address, &ride, &host.token).await),
        409
    );
    act(&host, &ride, "start").await;
    assert_eq!(
        refused(Phone::connect(&address, &ride, &outsider.token).await),
        404
    );
    crate::rides::tests::join(&outsider, &invite).await;
    assert_eq!(
        refused(Phone::connect(&address, &ride, &outsider.token).await),
        404,
        "asked, but not approved"
    );
}

#[sqlx::test]
async fn sharing_stops_when_the_ride_ends(database: PgPool) {
    let app = TestApp::new(database);
    let address = app.listen().await;
    let host = adult(&app, "host").await;
    let friend = adult(&app, "friend").await;
    let (ride, _) = live_ride(&host, &friend).await;
    let mut phone = Phone::connect(&address, &ride, &friend.token)
        .await
        .unwrap();
    phone.expect("snapshot").await;
    phone.move_to(19.0, 72.8).await;
    phone.expect("locations").await;
    assert_eq!(app.live_rides(), 1);

    act(&host, &ride, "end").await;
    phone.expect_goodbye("ride_ended").await;
    assert_eq!(app.live_rides(), 0, "locations are gone from memory");
    let again = Phone::connect(&address, &ride, &friend.token).await;
    assert_eq!(again.err(), Some(409));
}

#[sqlx::test]
async fn riders_who_are_out_disappear_at_once(database: PgPool) {
    let app = TestApp::new(database);
    let address = app.listen().await;
    let host = adult(&app, "host").await;
    for reason in ["leave", "removed", "block", "delete"] {
        let friend = adult(&app, reason).await;
        let id = friend.id().await;
        let (ride, _) = live_ride(&host, &friend).await;
        let mut a = Phone::connect(&address, &ride, &host.token).await.unwrap();
        let mut b = Phone::connect(&address, &ride, &friend.token)
            .await
            .unwrap();
        a.expect("snapshot").await;
        b.expect("snapshot").await;
        b.move_to(19.0, 72.8).await;
        a.expect("locations").await;
        b.expect("locations").await;

        match reason {
            "leave" => act(&friend, &ride, "leave").await,
            "removed" => {
                let path = format!("{ride}/members/{id}");
                host.send(PATCH, &path, json!({ "status": "removed" }))
                    .await
            }
            "block" => {
                friend
                    .send(POST, "/blocks", json!({ "user_id": host.id().await }))
                    .await
            }
            _ => friend.send(DELETE, "/me", Value::Null).await,
        };
        b.expect_goodbye("removed").await;
        a.expect("members_changed").await;
        let mut a = Phone::connect(&address, &ride, &host.token).await.unwrap();
        assert_eq!(
            a.expect("snapshot").await["locations"],
            json!([]),
            "{reason}"
        );
    }
}

#[sqlx::test]
async fn a_phone_that_reconnects_replaces_its_old_connection(database: PgPool) {
    let app = TestApp::new(database);
    let address = app.listen().await;
    let host = adult(&app, "host").await;
    let friend = adult(&app, "friend").await;
    let (ride, _) = live_ride(&host, &friend).await;
    let mut old = Phone::connect(&address, &ride, &host.token).await.unwrap();
    let mut other = Phone::connect(&address, &ride, &friend.token)
        .await
        .unwrap();
    old.expect("snapshot").await;
    other.expect("snapshot").await;

    let mut new = Phone::connect(&address, &ride, &host.token).await.unwrap();
    new.expect("snapshot").await;
    old.expect_goodbye("replaced").await;
    new.move_to(19.0, 72.8).await;
    new.expect("locations").await;
    other.expect("locations").await;
}

#[sqlx::test]
async fn signals_reach_the_group_once(database: PgPool) {
    let app = TestApp::new(database.clone());
    let address = app.listen().await;
    let host = adult(&app, "host").await;
    let friend = adult(&app, "friend").await;
    let outsider = adult(&app, "outsider").await;
    let (ride, _) = live_ride(&host, &friend).await;
    let path = format!("{ride}/signals");
    let mut phone = Phone::connect(&address, &ride, &host.token).await.unwrap();
    phone.expect("snapshot").await;

    let help = signal("help");
    let (code, sent) = friend.send(POST, &path, help.clone()).await;
    assert_eq!(code, StatusCode::CREATED);
    assert_eq!((&sent["lat"], &sent["lng"]), (&json!(19.0), &json!(72.8)));
    assert_eq!(phone.expect("signal").await["signal"], sent);
    // The reply got lost, so the app tries again.
    let (code, repeated) = friend.send(POST, &path, help.clone()).await;
    assert_eq!((code, &repeated), (StatusCode::OK, &sent));
    assert_eq!(
        host.send(POST, &path, help).await,
        error(StatusCode::BAD_REQUEST, "invalid_request"),
        "someone else's ID"
    );

    let (_, fuel) = friend.send(POST, &path, signal("fuel")).await;
    assert_eq!(fuel["lat"], Value::Null, "only help saves a location");
    assert_eq!(phone.expect("signal").await["signal"]["type"], "fuel");

    for bad_location in [json!(null), json!(500)] {
        let mut help = signal("help");
        help["lat"] = bad_location;
        let (code, help) = friend.send(POST, &path, help).await;
        assert_eq!(code, StatusCode::CREATED, "help works without GPS");
        assert_eq!(help["lng"], Value::Null);
    }

    let (_, list) = host.send(GET, &path, Value::Null).await;
    assert_eq!(list.as_array().unwrap().len(), 4);
    assert_eq!(list[3], sent, "newest first");
    assert_eq!(outsider.send(GET, &path, Value::Null).await, not_found());
    assert_eq!(
        outsider.send(POST, &path, signal("stop")).await,
        not_found()
    );

    act(&host, &ride, "end").await;
    let (_, list) = host.send(GET, &path, Value::Null).await;
    assert_eq!(list[3]["lat"], Value::Null, "hidden after the ride");
    assert_eq!(
        friend.send(POST, &path, signal("stop")).await,
        error(StatusCode::CONFLICT, "wrong_ride_state")
    );
}

#[sqlx::test]
async fn riders_can_say_that_they_are_ok_again(database: PgPool) {
    let app = TestApp::new(database);
    let address = app.listen().await;
    let host = adult(&app, "host").await;
    let friend = adult(&app, "friend").await;
    let (ride, _) = live_ride(&host, &friend).await;
    let path = format!("{ride}/signals");
    let (_, help) = friend.send(POST, &path, signal("help")).await;
    let id = help["id"].as_str().unwrap();
    let mut phone = Phone::connect(&address, &ride, &host.token).await.unwrap();
    phone.expect("snapshot").await;

    let one = format!("{path}/{id}");
    host.send(DELETE, &one, Value::Null).await;
    let (_, list) = host.send(GET, &path, Value::Null).await;
    assert_eq!(list.as_array().unwrap().len(), 1, "only its sender can");
    for _ in 0..2 {
        let (code, _) = friend.send(DELETE, &one, Value::Null).await;
        assert_eq!(code, StatusCode::NO_CONTENT);
    }
    assert_eq!(phone.expect("signal_over").await["id"], id);
    let (_, list) = host.send(GET, &path, Value::Null).await;
    assert_eq!(list, json!([]));
    phone.settle().await;
}

#[sqlx::test]
async fn signals_are_limited(database: PgPool) {
    let app = TestApp::new(database);
    let host = adult(&app, "host").await;
    let friend = adult(&app, "friend").await;
    let (ride, _) = live_ride(&host, &friend).await;
    let path = format!("{ride}/signals");
    for _ in 0..20 {
        let (code, _) = friend.send(POST, &path, signal("stop")).await;
        assert_eq!(code, StatusCode::CREATED);
    }
    assert_eq!(
        friend.send(POST, &path, signal("stop")).await,
        error(StatusCode::TOO_MANY_REQUESTS, "too_many_signals")
    );
    let (code, _) = host.send(POST, &path, signal("stop")).await;
    assert_eq!(code, StatusCode::CREATED, "others are not affected");
}

#[sqlx::test]
async fn the_host_sees_emergency_contacts_only_after_help(database: PgPool) {
    let app = TestApp::new(database.clone());
    let host = adult(&app, "host").await;
    let friend = adult(&app, "friend").await;
    let other = adult(&app, "other").await;
    let mother = json!({ "name": "Mother", "phone": "+919876543210" });
    friend.send(PUT, "/me/contacts/1", mother).await;
    let (ride, invite) = live_ride(&host, &friend).await;
    add(&host, &other, &invite).await;
    let contacts = format!("{ride}/members/{}/contacts", friend.id().await);
    let signals = format!("{ride}/signals");

    friend.send(POST, &signals, signal("stop")).await;
    assert_eq!(host.send(GET, &contacts, Value::Null).await, not_found());
    friend.send(POST, &signals, signal("help")).await;
    let (code, list) = host.send(GET, &contacts, Value::Null).await;
    assert_eq!(code, StatusCode::OK);
    assert_eq!(list[0]["name"], "Mother");
    assert_eq!(other.send(GET, &contacts, Value::Null).await, not_found());

    let (_, list) = friend.send(GET, &signals, Value::Null).await;
    let id = list[0]["id"].as_str().unwrap();
    friend
        .send(DELETE, &format!("{signals}/{id}"), Value::Null)
        .await;
    let hidden = host.send(GET, &contacts, Value::Null).await;
    assert_eq!(hidden, not_found(), "the friend is OK again");
    friend.send(POST, &signals, signal("help")).await;

    act(&host, &ride, "end").await;
    assert_eq!(
        host.send(GET, &contacts, Value::Null).await.0,
        StatusCode::OK
    );
    sqlx::query("UPDATE rides SET ended_at = ended_at - interval '25 hours'")
        .execute(&database)
        .await
        .unwrap();
    assert_eq!(host.send(GET, &contacts, Value::Null).await, not_found());
}

#[sqlx::test]
async fn the_host_and_lead_choose_where_to_regroup(database: PgPool) {
    let app = TestApp::new(database);
    let address = app.listen().await;
    let host = adult(&app, "host").await;
    let friend = adult(&app, "friend").await;
    let (ride, invite) = create(&host, new_ride()).await;
    add(&host, &friend, &invite).await;
    let path = format!("{ride}/regroup");
    let place = json!({ "lat": 18.99, "lng": 73.12, "name": "Fuel station" });
    let wrong_state = error(StatusCode::CONFLICT, "wrong_ride_state");
    assert_eq!(host.send(PUT, &path, place.clone()).await, wrong_state);
    act(&host, &ride, "start").await;
    assert_eq!(friend.send(PUT, &path, place.clone()).await, not_found());

    let mut phone = Phone::connect(&address, &ride, &friend.token)
        .await
        .unwrap();
    phone.expect("snapshot").await;
    let (code, _) = host.send(PUT, &path, place.clone()).await;
    assert_eq!(code, StatusCode::OK);
    phone.expect("members_changed").await;
    let (_, seen) = friend.send(GET, &ride, Value::Null).await;
    assert_eq!(seen["details"]["regroup"]["name"], "Fuel station");
    assert_eq!(seen["details"]["regroup"]["lat"], 18.99);

    let lead = format!("{ride}/members/{}", friend.id().await);
    host.send(PATCH, &lead, json!({ "role": "lead" })).await;
    let (code, cleared) = friend.send(DELETE, &path, Value::Null).await;
    assert_eq!(code, StatusCode::OK);
    assert_eq!(cleared["details"]["regroup"], Value::Null);

    host.send(PUT, &path, place).await;
    act(&host, &ride, "end").await;
    let (_, after) = host.send(GET, &ride, Value::Null).await;
    assert_eq!(
        after["details"]["regroup"],
        Value::Null,
        "hidden after the ride"
    );
}

#[sqlx::test]
async fn each_rider_saves_their_own_distance(database: PgPool) {
    let app = TestApp::new(database.clone());
    let host = adult(&app, "host").await;
    let friend = adult(&app, "friend").await;
    let outsider = adult(&app, "outsider").await;
    let (ride, invite) = create(&host, new_ride()).await;
    add(&host, &friend, &invite).await;
    let path = format!("{ride}/my-distance");
    let save = |meters: i64| json!({ "distance_m": meters });
    let wrong_state = error(StatusCode::CONFLICT, "wrong_ride_state");
    assert_eq!(friend.send(PUT, &path, save(1)).await, wrong_state);

    act(&host, &ride, "start").await;
    assert_eq!(
        friend.send(PUT, &path, save(5_000)).await.0,
        StatusCode::NO_CONTENT
    );
    assert_eq!(outsider.send(PUT, &path, save(5_000)).await, not_found());
    let invalid = error(StatusCode::BAD_REQUEST, "invalid_request");
    assert_eq!(friend.send(PUT, &path, save(-1)).await, invalid);
    assert_eq!(friend.send(PUT, &path, save(3_000_000)).await, invalid);

    act(&host, &ride, "end").await;
    assert_eq!(
        friend.send(PUT, &path, save(84_200)).await.0,
        StatusCode::NO_CONTENT
    );
    let (_, seen) = host.send(GET, &ride, Value::Null).await;
    let members = &seen["details"]["members"];
    assert_eq!(members[0]["distance_m"], Value::Null);
    assert_eq!(members[1]["distance_m"], 84_200);

    sqlx::query("UPDATE rides SET ended_at = ended_at - interval '8 days'")
        .execute(&database)
        .await
        .unwrap();
    assert_eq!(friend.send(PUT, &path, save(1)).await, wrong_state);
}

#[sqlx::test]
async fn totals_count_only_finished_rides(database: PgPool) {
    let app = TestApp::new(database);
    let host = adult(&app, "host").await;
    let friend = adult(&app, "friend").await;
    let empty = json!({ "rides": 0, "hosted": 0, "distance_m": 0, "longest_m": 0 });
    assert_eq!(friend.send(GET, "/me/totals", Value::Null).await.1, empty);

    for distance in [30_000, 50_000] {
        let (ride, _) = live_ride(&host, &friend).await;
        let path = format!("{ride}/my-distance");
        friend
            .send(PUT, &path, json!({ "distance_m": distance }))
            .await;
        act(&host, &ride, "end").await;
    }
    // Still going on, so it doesn't count yet.
    let (ride, _) = live_ride(&host, &friend).await;
    let path = format!("{ride}/my-distance");
    friend
        .send(PUT, &path, json!({ "distance_m": 90_000 }))
        .await;

    assert_eq!(
        friend.send(GET, "/me/totals", Value::Null).await.1,
        json!({ "rides": 2, "hosted": 0, "distance_m": 80_000, "longest_m": 50_000 })
    );
    assert_eq!(
        host.send(GET, "/me/totals", Value::Null).await.1,
        json!({ "rides": 2, "hosted": 2, "distance_m": 0, "longest_m": 0 })
    );
}

#[sqlx::test]
async fn one_account_cannot_flood_the_server(database: PgPool) {
    let app = TestApp::new(database);
    let rider = adult(&app, "rider").await;
    let other = adult(&app, "other").await;
    for _ in 0..MAX_REQUESTS_PER_MINUTE {
        rider.send(GET, "/blocks", Value::Null).await;
    }
    assert_eq!(
        rider.send(GET, "/blocks", Value::Null).await,
        error(StatusCode::TOO_MANY_REQUESTS, "too_many_requests")
    );
    assert_eq!(
        other.send(GET, "/blocks", Value::Null).await.0,
        StatusCode::OK
    );
    app.state().limits.reset();
    assert_eq!(
        rider.send(GET, "/blocks", Value::Null).await.0,
        StatusCode::OK
    );
}

/// Not part of the normal tests. Run it with:
/// `cargo test --release many_riders -- --ignored --nocapture`
#[sqlx::test]
#[ignore = "a speed test"]
async fn many_riders_at_once(database: PgPool) {
    const RIDES: usize = 100;
    const RIDERS: usize = 20;
    const ROUNDS: usize = 5;
    let app = TestApp::new(database.clone());
    let address = app.listen().await;
    let mut phones = vec![];
    for ride in 0..RIDES {
        let users: Vec<Uuid> = sqlx::query_scalar(
            "INSERT INTO users (google_id)
             SELECT $1 || '-' || n FROM generate_series(1, $2) n RETURNING id",
        )
        .bind(ride.to_string())
        .bind(RIDERS as i32)
        .fetch_all(&database)
        .await
        .unwrap();
        let ride: Uuid = sqlx::query_scalar(
            "INSERT INTO rides (host_id, title, start_point, start_name, end_point, end_name,
                 starts_at, max_riders, invite_code, status, started_at)
             VALUES ($1, 'x', 'POINT(0 0)', 'x', 'POINT(0 0)', 'x', now(), 50, $2, 'live', now())
             RETURNING id",
        )
        .bind(users[0])
        .bind(ride.to_string())
        .fetch_one(&database)
        .await
        .unwrap();
        sqlx::query(
            "INSERT INTO ride_members (ride_id, user_id, status)
             SELECT $1, unnest($2::uuid[]), 'approved'",
        )
        .bind(ride)
        .bind(&users)
        .execute(&database)
        .await
        .unwrap();
        for user in users {
            let token = access::create(SECRET, user, Uuid::new_v4()).unwrap();
            let path = format!("/rides/{ride}");
            let mut phone = Phone::connect(&address, &path, &token).await.unwrap();
            phone.expect("snapshot").await;
            phones.push((user, phone));
        }
    }
    println!("{} phones connected", phones.len());

    // Every phone sends its location every 3 seconds, at its own moment, and measures how
    // long it takes until the server sends that location back to the group.
    let count = phones.len();
    let tasks = phones
        .into_iter()
        .enumerate()
        .map(|(i, (user, mut phone))| {
            tokio::spawn(async move {
                tokio::time::sleep(Duration::from_millis((3000 * i / count) as u64)).await;
                let mut delays = vec![];
                let mut messages = 0;
                for round in 1..=ROUNDS {
                    let sent = Instant::now();
                    phone.move_to(round as f64, 0.0).await;
                    let id = user.to_string();
                    while sent.elapsed() < Duration::from_secs(3) {
                        let left = Duration::from_secs(3).saturating_sub(sent.elapsed());
                        let Ok(message) = timeout(left, phone.next()).await else {
                            break;
                        };
                        messages += 1;
                        let mine = message["locations"].as_array().unwrap().iter();
                        if mine
                            .clone()
                            .any(|l| l["user_id"] == id && l["lat"] == round as f64)
                            && delays.len() < round
                        {
                            delays.push(sent.elapsed());
                        }
                    }
                }
                (delays, messages)
            })
        });
    let started = Instant::now();
    let results = futures_util::future::join_all(tasks).await;
    let seconds = started.elapsed().as_secs_f64();
    let mut delays = vec![];
    let mut messages = 0;
    for result in results {
        let (more, count) = result.unwrap();
        delays.extend(more);
        messages += count;
    }
    delays.sort();
    let at = |part: f64| delays[((delays.len() - 1) as f64 * part) as usize].as_millis();
    println!(
        "{} of {} locations came back. Delay: half within {} ms, 99% within {} ms, worst {} ms",
        delays.len(),
        count * ROUNDS,
        at(0.5),
        at(0.99),
        at(1.0)
    );
    println!(
        "{:.0} messages a second received",
        messages as f64 / seconds
    );
    assert_eq!(delays.len(), count * ROUNDS, "no location was lost");
}
