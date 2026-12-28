use super::status::close_old_rides;
use crate::test_support::{Rider, TestApp, error};
use axum::http::{Method, StatusCode};
use chrono::{TimeDelta, Utc};
use serde_json::{Value, json};
use sqlx::PgPool;

const POST: Method = Method::POST;
const GET: Method = Method::GET;
const PATCH: Method = Method::PATCH;

fn new_ride() -> Value {
    json!({
        "title": "Coffee run",
        "start": { "lat": 19.0596, "lng": 72.8295, "name": "12 Hill Road", "area": "Bandra" },
        "end": { "lat": 18.7546, "lng": 73.4062, "name": "Tiger Point Cafe", "area": "Lonavala" },
        "starts_at": Utc::now() + TimeDelta::days(1),
        "max_riders": 5,
        "visibility": "invite_only",
    })
}

fn wrong_state() -> (StatusCode, Value) {
    error(StatusCode::CONFLICT, "wrong_ride_state")
}

fn not_found() -> (StatusCode, Value) {
    error(StatusCode::NOT_FOUND, "not_found")
}

/// Logs in and confirms being 18+, which rides need.
async fn adult<'a>(app: &'a TestApp, google_id: &str) -> Rider<'a> {
    let rider = Rider::log_in(app, google_id).await;
    let (status, _) = rider
        .send(PATCH, "/me", json!({ "age_confirmed": true }))
        .await;
    assert_eq!(status, StatusCode::OK);
    rider
}

/// Returns the address of a new ride and the address of its invite.
async fn create(host: &Rider<'_>, ride: Value) -> (String, String) {
    let (status, ride) = host.send(POST, "/rides", ride).await;
    assert_eq!(status, StatusCode::CREATED, "{ride}");
    (
        format!("/rides/{}", ride["id"].as_str().unwrap()),
        format!(
            "/invites/{}",
            ride["details"]["invite_code"].as_str().unwrap()
        ),
    )
}

async fn join(rider: &Rider<'_>, invite: &str) -> (StatusCode, Value) {
    rider.send(POST, &format!("{invite}/join"), json!({})).await
}

async fn act(rider: &Rider<'_>, ride: &str, action: &str) -> (StatusCode, Value) {
    rider
        .send(POST, &format!("{ride}/{action}"), Value::Null)
        .await
}

#[sqlx::test]
async fn the_host_sees_everything_about_a_new_ride(database: PgPool) {
    let app = TestApp::new(database);
    let host = adult(&app, "host").await;
    let bike = json!({ "make": "KTM", "model": "390 Adventure" });
    let (_, bike) = host.send(POST, "/me/bikes", bike).await;

    let mut ride = new_ride();
    ride["bike_id"] = bike["id"].clone();
    let (status, created) = host.send(POST, "/rides", ride.clone()).await;
    assert_eq!(status, StatusCode::CREATED);
    assert_eq!(created["status"], "scheduled");
    assert_eq!(created["rider_count"], 1);
    assert_eq!(created["my_role"], "host");
    assert_eq!(created["details"]["start"], ride["start"]);
    assert_eq!(created["details"]["end"], ride["end"]);
    assert_eq!(created["details"]["members"][0]["bike_make"], "KTM");
    assert_eq!(
        created["details"]["invite_code"].as_str().unwrap().len(),
        10
    );

    let path = format!("/rides/{}", created["id"].as_str().unwrap());
    assert_eq!(
        host.send(GET, &path, Value::Null).await,
        (StatusCode::OK, created)
    );
}

#[sqlx::test]
async fn rides_need_an_adult(database: PgPool) {
    let app = TestApp::new(database);
    let host = adult(&app, "host").await;
    let (_, invite) = create(&host, new_ride()).await;

    let unconfirmed = Rider::log_in(&app, "unconfirmed").await;
    let refused = error(StatusCode::FORBIDDEN, "age_not_confirmed");
    assert_eq!(
        unconfirmed.send(POST, "/rides", new_ride()).await,
        refused.clone()
    );
    assert_eq!(join(&unconfirmed, &invite).await, refused);
}

#[sqlx::test]
async fn bad_rides_are_refused(database: PgPool) {
    let app = TestApp::new(database);
    let host = adult(&app, "host").await;
    for (field, value) in [
        ("title", json!(" ")),
        ("start", json!({ "lat": 91, "lng": 0, "name": "Nowhere" })),
        ("end", json!({ "lat": 0, "lng": 181, "name": "Nowhere" })),
        ("end", json!({ "lat": 0, "lng": 0, "name": "" })),
        ("starts_at", json!(Utc::now() - TimeDelta::hours(1))),
        ("starts_at", json!(Utc::now() + TimeDelta::days(400))),
        ("max_riders", json!(1)),
        ("max_riders", json!(51)),
        ("visibility", json!("secret")),
    ] {
        let mut ride = new_ride();
        ride[field] = value.clone();
        assert_eq!(
            host.send(POST, "/rides", ride).await,
            error(StatusCode::BAD_REQUEST, "invalid_request"),
            "{field} {value}"
        );
    }

    let other = adult(&app, "other").await;
    let bike = json!({ "make": "KTM", "model": "390 Adventure" });
    let (_, bike) = other.send(POST, "/me/bikes", bike).await;
    let mut ride = new_ride();
    ride["bike_id"] = bike["id"].clone();
    assert_eq!(
        host.send(POST, "/rides", ride).await,
        not_found(),
        "someone else's bike"
    );
}

#[sqlx::test]
async fn outsiders_never_see_the_exact_places(database: PgPool) {
    let app = TestApp::new(database);
    let host = adult(&app, "host").await;
    let outsider = adult(&app, "outsider").await;
    let (private_ride, invite) = create(&host, new_ride()).await;
    let mut public = new_ride();
    public["visibility"] = json!("public");
    let (public_ride, _) = create(&host, public).await;

    assert_eq!(
        outsider.send(GET, &private_ride, Value::Null).await,
        not_found()
    );
    for path in [&public_ride, &invite] {
        let (status, ride) = outsider.send(GET, path, Value::Null).await;
        assert_eq!(status, StatusCode::OK);
        assert_eq!(ride["start_area"], "Bandra");
        let everything = ride.to_string();
        for secret in ["Hill Road", "Tiger Point", "19.05", "invite_code"] {
            assert!(!everything.contains(secret), "{path} shows {secret}");
        }
    }
}

#[sqlx::test]
async fn friends_join_with_the_invite(database: PgPool) {
    let app = TestApp::new(database);
    let host = adult(&app, "host").await;
    let friend = adult(&app, "friend").await;
    let (_, invite) = create(&host, new_ride()).await;

    let (status, ride) = join(&friend, &invite).await;
    assert_eq!(status, StatusCode::OK);
    assert_eq!(ride["rider_count"], 2);
    assert_eq!(ride["my_role"], "rider");
    assert_eq!(ride["details"]["start"]["name"], "12 Hill Road");
    assert_eq!(
        ride["details"]["invite_code"],
        Value::Null,
        "only for the host"
    );
    assert_eq!(join(&friend, &invite).await, (StatusCode::OK, ride));

    assert_eq!(join(&friend, "/invites/WRONGCODE2").await, not_found());
}

#[sqlx::test]
async fn the_last_place_is_given_only_once(database: PgPool) {
    let app = TestApp::new(database);
    let host = adult(&app, "host").await;
    let first = adult(&app, "first").await;
    let second = adult(&app, "second").await;
    let mut ride = new_ride();
    ride["max_riders"] = json!(2);
    let (_, invite) = create(&host, ride).await;

    let (a, b) = tokio::join!(join(&first, &invite), join(&second, &invite));
    let mut statuses = [a.0, b.0];
    statuses.sort();
    assert_eq!(statuses, [StatusCode::OK, StatusCode::CONFLICT]);
}

#[sqlx::test]
async fn leaving_and_coming_back(database: PgPool) {
    let app = TestApp::new(database.clone());
    let host = adult(&app, "host").await;
    let friend = adult(&app, "friend").await;
    let (ride, invite) = create(&host, new_ride()).await;

    assert_eq!(act(&friend, &ride, "leave").await, not_found());
    join(&friend, &invite).await;
    assert_eq!(act(&friend, &ride, "leave").await.0, StatusCode::NO_CONTENT);
    assert_eq!(friend.send(GET, &ride, Value::Null).await, not_found());
    assert_eq!(join(&friend, &invite).await.0, StatusCode::OK);

    assert_eq!(
        act(&host, &ride, "leave").await,
        error(StatusCode::CONFLICT, "host_cannot_leave")
    );

    // Someone the host removed can't use the link again.
    sqlx::query("UPDATE ride_members SET status = 'removed' WHERE role <> 'host'")
        .execute(&database)
        .await
        .unwrap();
    assert_eq!(
        join(&friend, &invite).await,
        error(StatusCode::FORBIDDEN, "cannot_join")
    );
}

#[sqlx::test]
async fn a_ride_starts_then_ends(database: PgPool) {
    let app = TestApp::new(database);
    let host = adult(&app, "host").await;
    let friend = adult(&app, "friend").await;
    let late = adult(&app, "late").await;
    let (ride, invite) = create(&host, new_ride()).await;
    join(&friend, &invite).await;

    assert_eq!(act(&host, &ride, "end").await, wrong_state());
    let (status, live) = act(&host, &ride, "start").await;
    assert_eq!((status, &live["status"]), (StatusCode::OK, &json!("live")));
    assert!(live["started_at"].is_string());
    // A repeat after a lost reply changes nothing.
    assert_eq!(act(&host, &ride, "start").await, (StatusCode::OK, live));

    assert_eq!(act(&host, &ride, "cancel").await, wrong_state());
    assert_eq!(
        host.send(PATCH, &ride, json!({ "title": "New" })).await,
        wrong_state()
    );
    assert_eq!(join(&late, &invite).await.0, StatusCode::OK, "catching up");

    let (_, ended) = act(&host, &ride, "end").await;
    assert_eq!(ended["status"], "ended");
    assert!(ended["ended_at"].is_string());
    assert_eq!(act(&host, &ride, "start").await, wrong_state());
    assert_eq!(act(&friend, &ride, "leave").await, wrong_state());
    let stranger = adult(&app, "stranger").await;
    assert_eq!(join(&stranger, &invite).await, wrong_state());
}

#[sqlx::test]
async fn only_the_host_controls_a_ride(database: PgPool) {
    let app = TestApp::new(database);
    let host = adult(&app, "host").await;
    let friend = adult(&app, "friend").await;
    let (ride, invite) = create(&host, new_ride()).await;
    join(&friend, &invite).await;

    for action in ["start", "end", "cancel"] {
        assert_eq!(act(&friend, &ride, action).await, not_found(), "{action}");
    }
    assert_eq!(
        friend.send(PATCH, &ride, json!({ "title": "Mine" })).await,
        not_found()
    );
    let (status, cancelled) = act(&host, &ride, "cancel").await;
    assert_eq!(status, StatusCode::OK);
    assert_eq!(cancelled["status"], "cancelled");
}

#[sqlx::test]
async fn editing_a_ride_changes_only_what_was_sent(database: PgPool) {
    let app = TestApp::new(database);
    let host = adult(&app, "host").await;
    let (ride, invite) = create(&host, new_ride()).await;
    let (_, mut expected) = host.send(GET, &ride, Value::Null).await;

    let (status, edited) = host.send(PATCH, &ride, json!({ "title": "Tea run" })).await;
    assert_eq!(status, StatusCode::OK);
    expected["title"] = json!("Tea run");
    assert_eq!(edited, expected);

    // A new place without an area must not keep the old place's area.
    let start = json!({ "lat": 18.52, "lng": 73.85, "name": "FC Road", "area": null });
    let (_, edited) = host.send(PATCH, &ride, json!({ "start": start })).await;
    expected["details"]["start"] = start;
    expected["start_area"] = Value::Null;
    assert_eq!(edited, expected);

    for id in ["a", "b"] {
        join(&adult(&app, id).await, &invite).await;
    }
    assert_eq!(
        host.send(PATCH, &ride, json!({ "max_riders": 2 })).await,
        error(StatusCode::CONFLICT, "ride_full")
    );
}

#[sqlx::test]
async fn my_rides_lists_only_mine(database: PgPool) {
    let app = TestApp::new(database);
    let host = adult(&app, "host").await;
    let friend = adult(&app, "friend").await;
    let mut public = new_ride();
    public["visibility"] = json!("public");
    create(&host, public).await;
    let (ride, invite) = create(&host, new_ride()).await;
    join(&friend, &invite).await;

    let (status, rides) = friend.send(GET, "/me/rides", Value::Null).await;
    assert_eq!(status, StatusCode::OK);
    assert_eq!(rides.as_array().unwrap().len(), 1);
    assert!(ride.ends_with(rides[0]["id"].as_str().unwrap()));

    act(&friend, &ride, "leave").await;
    let (_, rides) = friend.send(GET, "/me/rides", Value::Null).await;
    assert_eq!(rides, json!([]));
}

#[sqlx::test]
async fn forgotten_rides_are_closed(database: PgPool) {
    let app = TestApp::new(database.clone());
    let host = adult(&app, "host").await;
    let mut rides = vec![];
    for start in [true, true, false, false] {
        let (ride, _) = create(&host, new_ride()).await;
        if start {
            act(&host, &ride, "start").await;
        }
        rides.push(ride);
    }
    // The first of each pair is just over 12 hours old, the second just under.
    for (ride, minutes) in rides.iter().zip([721, 719, 721, 719]) {
        sqlx::query(
            "UPDATE rides SET starts_at = now() - make_interval(mins => $2),
                 started_at = CASE WHEN status = 'live' THEN now() - make_interval(mins => $2) END
             WHERE id = $1::uuid",
        )
        .bind(ride.trim_start_matches("/rides/"))
        .bind(minutes)
        .execute(&database)
        .await
        .unwrap();
    }

    close_old_rides(&database).await.unwrap();
    for (ride, expected) in rides
        .iter()
        .zip(["ended", "live", "cancelled", "scheduled"])
    {
        let (_, ride) = host.send(GET, ride, Value::Null).await;
        assert_eq!(ride["status"], expected);
    }
}

#[sqlx::test]
async fn deleting_an_account_closes_and_leaves_rides(database: PgPool) {
    let app = TestApp::new(database);
    let leaver = adult(&app, "leaver").await;
    let friend = adult(&app, "friend").await;
    let (scheduled, invite) = create(&leaver, new_ride()).await;
    join(&friend, &invite).await;
    let (live, invite) = create(&leaver, new_ride()).await;
    join(&friend, &invite).await;
    act(&leaver, &live, "start").await;
    let (friends_ride, invite) = create(&friend, new_ride()).await;
    join(&leaver, &invite).await;

    let (status, _) = leaver.send(Method::DELETE, "/me", Value::Null).await;
    assert_eq!(status, StatusCode::NO_CONTENT);

    let (_, ride) = friend.send(GET, &scheduled, Value::Null).await;
    assert_eq!(ride["status"], "cancelled");
    assert_eq!(ride["host_name"], Value::Null);
    let (_, ride) = friend.send(GET, &live, Value::Null).await;
    assert_eq!(ride["status"], "ended");
    let (_, ride) = friend.send(GET, &friends_ride, Value::Null).await;
    assert_eq!(ride["rider_count"], 1);

    assert_eq!(
        leaver.send(POST, "/rides", new_ride()).await,
        error(StatusCode::UNAUTHORIZED, "not_logged_in")
    );
}
