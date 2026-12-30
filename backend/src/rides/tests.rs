use super::status::close_old_rides;
use crate::test_support::{Rider, TestApp, error};
use axum::http::{Method, StatusCode};
use chrono::{TimeDelta, Utc};
use serde_json::{Value, json};
use sqlx::PgPool;

pub const POST: Method = Method::POST;
pub const GET: Method = Method::GET;
pub const PATCH: Method = Method::PATCH;
pub const DELETE: Method = Method::DELETE;
pub const PUT: Method = Method::PUT;

pub fn new_ride() -> Value {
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

pub fn not_found() -> (StatusCode, Value) {
    error(StatusCode::NOT_FOUND, "not_found")
}

/// Logs in and confirms being 18+, which rides need.
pub async fn adult<'a>(app: &'a TestApp, google_id: &str) -> Rider<'a> {
    let rider = Rider::log_in(app, google_id).await;
    let (status, _) = rider
        .send(PATCH, "/me", json!({ "age_confirmed": true }))
        .await;
    assert_eq!(status, StatusCode::OK);
    rider
}

/// Returns the address of a new ride and the address of its invite.
pub async fn create(host: &Rider<'_>, ride: Value) -> (String, String) {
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

/// Asks to join, with the address of a public ride or of an invite.
pub async fn join(rider: &Rider<'_>, path: &str) -> (StatusCode, Value) {
    rider.send(POST, &format!("{path}/join"), json!({})).await
}

/// The host decides about someone, with `{"status": ...}` or `{"role": ...}`.
async fn decide(
    host: &Rider<'_>,
    ride: &str,
    rider: &Rider<'_>,
    change: Value,
) -> (StatusCode, Value) {
    let path = format!("{ride}/members/{}", rider.id().await);
    host.send(PATCH, &path, change).await
}

fn status(name: &str) -> Value {
    json!({ "status": name })
}

/// Asks to join and is approved.
pub async fn add(host: &Rider<'_>, rider: &Rider<'_>, invite: &str) {
    let (_, ride) = join(rider, invite).await;
    let ride = format!("/rides/{}", ride["id"].as_str().unwrap());
    let (status, _) = decide(host, &ride, rider, status("approved")).await;
    assert_eq!(status, StatusCode::OK);
}

pub async fn act(rider: &Rider<'_>, ride: &str, action: &str) -> (StatusCode, Value) {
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
        ("pace", json!("fast")),
        ("min_engine_cc", json!(-1)),
        ("min_engine_cc", json!(2501)),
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
async fn an_invite_still_needs_the_hosts_approval(database: PgPool) {
    let app = TestApp::new(database);
    let host = adult(&app, "host").await;
    let friend = adult(&app, "friend").await;
    let (ride, invite) = create(&host, new_ride()).await;
    let requests = format!("{ride}/requests");

    let (code, asked) = join(&friend, &invite).await;
    assert_eq!(code, StatusCode::OK);
    assert_eq!(asked["my_status"], "requested");
    assert_eq!(asked["details"], Value::Null, "nothing private yet");
    assert_eq!(asked["rider_count"], 1);
    assert_eq!(join(&friend, &invite).await, (StatusCode::OK, asked));

    let (_, seen) = host.send(GET, &ride, Value::Null).await;
    assert_eq!(seen["details"]["request_count"], 1);
    let (_, waiting) = host.send(GET, &requests, Value::Null).await;
    assert_eq!(waiting[0]["user_id"], friend.id().await);
    assert_eq!(friend.send(GET, &requests, Value::Null).await, not_found());

    // Nobody can approve themselves.
    assert_eq!(
        decide(&friend, &ride, &friend, status("approved")).await.0,
        StatusCode::CONFLICT
    );
    let (_, seen) = decide(&host, &ride, &friend, status("approved")).await;
    assert_eq!(seen["rider_count"], 2);
    assert_eq!(seen["details"]["request_count"], 0);

    let (_, joined) = friend.send(GET, &ride, Value::Null).await;
    assert_eq!(joined["my_role"], "rider");
    assert_eq!(joined["details"]["start"]["name"], "12 Hill Road");
    assert_eq!(joined["details"]["invite_code"], Value::Null);
    assert_eq!(joined["details"]["request_count"], Value::Null);

    assert_eq!(join(&friend, "/invites/WRONGCODE2").await, not_found());
}

#[sqlx::test]
async fn only_public_rides_can_be_joined_without_a_link(database: PgPool) {
    let app = TestApp::new(database);
    let host = adult(&app, "host").await;
    let rider = adult(&app, "rider").await;
    let (private_ride, _) = create(&host, new_ride()).await;
    let mut public = new_ride();
    public["visibility"] = json!("public");
    let (public_ride, _) = create(&host, public).await;

    assert_eq!(join(&rider, &private_ride).await, not_found());
    let (code, asked) = join(&rider, &public_ride).await;
    assert_eq!(code, StatusCode::OK);
    assert_eq!(asked["my_status"], "requested");
    assert_eq!(asked["details"], Value::Null);
}

#[sqlx::test]
async fn followers_find_rides_that_are_open_to_them(database: PgPool) {
    let app = TestApp::new(database);
    let host = adult(&app, "host").await;
    let fan = adult(&app, "fan").await;
    let stranger = adult(&app, "stranger").await;
    let mut ride = new_ride();
    ride["visibility"] = json!("followers");
    let (path, _) = create(&host, ride).await;

    let follow = format!("/riders/{}/follow", host.id().await);
    assert_eq!(join(&fan, &path).await, not_found());
    fan.send(PUT, &follow, Value::Null).await;
    let (_, rides) = fan.send(GET, "/me/following/rides", Value::Null).await;
    assert_eq!(rides[0]["visibility"], "followers");
    let (code, seen) = fan.send(GET, &path, Value::Null).await;
    assert_eq!((code, &seen["details"]), (StatusCode::OK, &Value::Null));
    assert_eq!(join(&fan, &path).await.0, StatusCode::OK);

    assert_eq!(stranger.send(GET, &path, Value::Null).await, not_found());
    assert_eq!(join(&stranger, &path).await, not_found());
    assert!(titles(&search(&stranger, json!({})).await).is_empty());
}

#[sqlx::test]
async fn the_last_place_is_given_only_once(database: PgPool) {
    let app = TestApp::new(database);
    let host = adult(&app, "host").await;
    let first = adult(&app, "first").await;
    let second = adult(&app, "second").await;
    let late = adult(&app, "late").await;
    let mut ride = new_ride();
    ride["max_riders"] = json!(2);
    let (ride, invite) = create(&host, ride).await;
    join(&first, &invite).await;
    join(&second, &invite).await;

    let (a, b) = tokio::join!(
        decide(&host, &ride, &first, status("approved")),
        decide(&host, &ride, &second, status("approved"))
    );
    let mut codes = [a.0, b.0];
    codes.sort();
    assert_eq!(codes, [StatusCode::OK, StatusCode::CONFLICT]);
    assert_eq!(
        join(&late, &invite).await,
        error(StatusCode::CONFLICT, "ride_full")
    );
}

#[sqlx::test]
async fn the_host_can_say_no_and_change_their_mind(database: PgPool) {
    let app = TestApp::new(database);
    let host = adult(&app, "host").await;
    let rider = adult(&app, "rider").await;
    let (ride, invite) = create(&host, new_ride()).await;
    let cannot_join = error(StatusCode::FORBIDDEN, "cannot_join");

    assert_eq!(
        decide(&host, &ride, &rider, status("approved")).await,
        not_found(),
        "they never asked"
    );
    join(&rider, &invite).await;
    decide(&host, &ride, &rider, status("declined")).await;
    assert_eq!(join(&rider, &invite).await, cannot_join);
    assert_eq!(rider.send(GET, &ride, Value::Null).await, not_found());

    for change in ["approved", "removed"] {
        let (code, _) = decide(&host, &ride, &rider, status(change)).await;
        assert_eq!(code, StatusCode::OK, "{change}");
    }
    assert_eq!(join(&rider, &invite).await, cannot_join);
    assert_eq!(rider.send(GET, &ride, Value::Null).await, not_found());
}

#[sqlx::test]
async fn a_ride_has_one_lead_and_one_sweep(database: PgPool) {
    let app = TestApp::new(database);
    let host = adult(&app, "host").await;
    let first = adult(&app, "first").await;
    let second = adult(&app, "second").await;
    let (ride, invite) = create(&host, new_ride()).await;
    add(&host, &first, &invite).await;
    add(&host, &second, &invite).await;

    decide(&host, &ride, &first, json!({ "role": "lead" })).await;
    let (_, seen) = decide(&host, &ride, &second, json!({ "role": "lead" })).await;
    let roles: Vec<&str> = seen["details"]["members"]
        .as_array()
        .unwrap()
        .iter()
        .map(|member| member["role"].as_str().unwrap())
        .collect();
    assert_eq!(roles, ["host", "rider", "lead"]);

    assert_eq!(
        decide(&host, &ride, &first, json!({ "role": "host" })).await,
        error(StatusCode::BAD_REQUEST, "invalid_request")
    );
    let waiting = adult(&app, "waiting").await;
    join(&waiting, &invite).await;
    assert_eq!(
        decide(&host, &ride, &waiting, json!({ "role": "sweep" })).await,
        not_found(),
        "not approved yet"
    );
}

#[sqlx::test]
async fn leaving_and_coming_back(database: PgPool) {
    let app = TestApp::new(database);
    let host = adult(&app, "host").await;
    let friend = adult(&app, "friend").await;
    let (ride, invite) = create(&host, new_ride()).await;

    assert_eq!(act(&friend, &ride, "leave").await, not_found());
    add(&host, &friend, &invite).await;
    assert_eq!(act(&friend, &ride, "leave").await.0, StatusCode::NO_CONTENT);
    assert_eq!(friend.send(GET, &ride, Value::Null).await, not_found());
    let (_, asked) = join(&friend, &invite).await;
    assert_eq!(asked["my_status"], "requested", "approval is needed again");

    assert_eq!(
        act(&host, &ride, "leave").await,
        error(StatusCode::CONFLICT, "host_cannot_leave")
    );
}

/// Searches near Bandra, where `new_ride` starts.
async fn search(rider: &Rider<'_>, more: Value) -> Value {
    let mut body = json!({ "lat": 19.06, "lng": 72.83, "radius_km": 10 });
    body.as_object_mut()
        .unwrap()
        .extend(more.as_object().unwrap().clone());
    let (code, page) = rider.send(POST, "/rides/search", body).await;
    assert_eq!(code, StatusCode::OK, "{page}");
    page
}

fn titles(page: &Value) -> Vec<&str> {
    let rides = page["rides"].as_array().unwrap();
    rides
        .iter()
        .map(|ride| ride["title"].as_str().unwrap())
        .collect()
}

#[sqlx::test]
async fn search_finds_upcoming_public_rides_nearby(database: PgPool) {
    let app = TestApp::new(database);
    let host = adult(&app, "host").await;
    let rider = adult(&app, "rider").await;
    let public = |title: &str, days: i64| {
        let mut ride = new_ride();
        ride["title"] = json!(title);
        ride["visibility"] = json!("public");
        ride["starts_at"] = json!(Utc::now() + TimeDelta::days(days));
        ride
    };
    create(&host, new_ride()).await;
    create(&host, public("Later", 5)).await;
    create(&host, public("Sooner", 2)).await;
    let mut far = public("Pune", 1);
    far["start"] = json!({ "lat": 18.52, "lng": 73.85, "name": "FC Road" });
    create(&host, far).await;
    let (cancelled, _) = create(&host, public("Cancelled", 1)).await;
    act(&host, &cancelled, "cancel").await;
    let (started, _) = create(&host, public("Started", 1)).await;
    act(&host, &started, "start").await;

    let page = search(&rider, json!({})).await;
    assert_eq!(titles(&page), ["Sooner", "Later"]);
    assert_eq!(page["next"], Value::Null);
    assert!(page["rides"][0]["distance_km"].as_i64().unwrap() <= 2);
    // The cafe is at 18.7546, 73.4062. The map only gets a place near it.
    let near = |name: &str| page["rides"][0][name].as_f64().unwrap();
    assert!((near("end_lat") - 18.75).abs() < 1e-9, "{page}");
    assert!((near("end_lng") - 73.4).abs() < 1e-9, "{page}");
    for secret in ["Hill Road", "19.05", "73.40", "invite_code", "details"] {
        assert!(!page.to_string().contains(secret), "shows {secret}");
    }

    let wide = search(&rider, json!({ "radius_km": 200 })).await;
    assert_eq!(titles(&wide), ["Pune", "Sooner", "Later"]);
    let from = Utc::now() + TimeDelta::days(3);
    assert_eq!(
        titles(&search(&rider, json!({ "from": from })).await),
        ["Later"]
    );
    assert_eq!(
        titles(&search(&rider, json!({ "to": from })).await),
        ["Sooner"]
    );

    for bad in [
        json!({ "lat": 91, "lng": 0, "radius_km": 10 }),
        json!({ "lat": 0, "lng": 0, "radius_km": 201 }),
    ] {
        assert_eq!(
            rider.send(POST, "/rides/search", bad).await,
            error(StatusCode::BAD_REQUEST, "invalid_request")
        );
    }
}

#[sqlx::test]
async fn the_distance_does_not_give_away_the_start(database: PgPool) {
    let app = TestApp::new(database);
    let host = adult(&app, "host").await;
    // Two streets in the same square of the grid look exactly the same from anywhere.
    for (lat, lng) in [(19.0596, 72.8295), (19.0651, 72.8210)] {
        let mut ride = new_ride();
        ride["visibility"] = json!("public");
        ride["start"] = json!({ "lat": lat, "lng": lng, "name": "Secret" });
        create(&host, ride).await;
    }
    for (lat, lng) in [(19.0, 72.8), (19.1, 72.9), (19.05, 72.7), (19.2, 72.84)] {
        for radius_km in 1..=20 {
            let place = json!({ "lat": lat, "lng": lng, "radius_km": radius_km });
            let page = search(&host, place).await;
            let distances: Vec<_> = page["rides"]
                .as_array()
                .unwrap()
                .iter()
                .map(|ride| ride["distance_km"].as_i64())
                .collect();
            assert!(distances.is_empty() || distances.len() == 2);
            assert_eq!(distances.first(), distances.last());
        }
    }
}

#[sqlx::test]
async fn search_results_come_in_pages(database: PgPool) {
    let app = TestApp::new(database);
    let rider = adult(&app, "rider").await;
    let same_time = Utc::now() + TimeDelta::days(1);
    for host in ["a", "b", "c"] {
        let host = adult(&app, host).await;
        for number in 0..15 {
            let mut ride = new_ride();
            ride["title"] = json!(format!("{number}"));
            ride["visibility"] = json!("public");
            ride["starts_at"] = json!(same_time);
            create(&host, ride).await;
        }
    }

    let mut found = std::collections::HashSet::new();
    let mut page = search(&rider, json!({})).await;
    let mut sizes = vec![];
    loop {
        let rides = page["rides"].as_array().unwrap();
        sizes.push(rides.len());
        found.extend(rides.iter().map(|ride| ride["id"].to_string()));
        if page["next"].is_null() {
            break;
        }
        page = search(&rider, json!({ "after": page["next"] })).await;
    }
    assert_eq!(sizes, [20, 20, 5]);
    assert_eq!(found.len(), 45, "every ride exactly once");
}

#[sqlx::test]
async fn one_host_cannot_flood_the_search(database: PgPool) {
    let app = TestApp::new(database);
    let host = adult(&app, "host").await;
    for _ in 0..20 {
        create(&host, new_ride()).await;
    }
    assert_eq!(
        host.send(POST, "/rides", new_ride()).await,
        error(StatusCode::CONFLICT, "too_many_rides")
    );
}

#[sqlx::test]
async fn a_ride_starts_then_ends(database: PgPool) {
    let app = TestApp::new(database);
    let host = adult(&app, "host").await;
    let friend = adult(&app, "friend").await;
    let late = adult(&app, "late").await;
    let (ride, invite) = create(&host, new_ride()).await;
    add(&host, &friend, &invite).await;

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
    add(&host, &friend, &invite).await;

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
        add(&host, &adult(&app, id).await, &invite).await;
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

    close_old_rides(app.state()).await.unwrap();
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
    add(&leaver, &friend, &invite).await;
    let (live, invite) = create(&leaver, new_ride()).await;
    add(&leaver, &friend, &invite).await;
    act(&leaver, &live, "start").await;
    let (friends_ride, invite) = create(&friend, new_ride()).await;
    add(&friend, &leaver, &invite).await;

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

#[sqlx::test]
async fn a_ride_can_have_stops_on_the_way(database: PgPool) {
    let app = TestApp::new(database);
    let host = adult(&app, "host").await;
    let stop = |name: &str| json!({ "lat": 18.9, "lng": 73.2, "name": name });
    let mut ride = new_ride();
    ride["visibility"] = json!("public");
    ride["stops"] = json!([stop("Fuel"), stop("Breakfast")]);
    let (path, _) = create(&host, ride).await;

    let names = |ride: &Value| -> Vec<String> {
        let stops = ride["details"]["stops"].as_array().unwrap().iter();
        stops
            .map(|stop| stop["name"].as_str().unwrap().to_owned())
            .collect()
    };
    let (_, seen) = host.send(GET, &path, Value::Null).await;
    assert_eq!(names(&seen), ["Fuel", "Breakfast"]);
    assert_eq!(seen["details"]["stops"][0]["lng"], 73.2);

    // Editing something else keeps them.
    let (_, seen) = host.send(PATCH, &path, json!({ "title": "New" })).await;
    assert_eq!(names(&seen), ["Fuel", "Breakfast"]);
    let changes = json!({ "stops": [stop("Breakfast"), stop("Viewpoint"), stop("Fuel")] });
    let (_, seen) = host.send(PATCH, &path, changes).await;
    assert_eq!(names(&seen), ["Breakfast", "Viewpoint", "Fuel"]);
    let (_, seen) = host.send(PATCH, &path, json!({ "stops": [] })).await;
    assert!(names(&seen).is_empty());

    let too_many = json!({ "stops": vec![stop("Tea"); 11] });
    assert_eq!(
        host.send(PATCH, &path, too_many).await,
        error(StatusCode::BAD_REQUEST, "invalid_request")
    );
    let outsider = adult(&app, "outsider").await;
    let (_, seen) = outsider.send(GET, &path, Value::Null).await;
    assert_eq!(seen["details"], Value::Null, "stops are private too");
}

#[sqlx::test]
async fn costs_are_split_to_the_last_paisa(database: PgPool) {
    let app = TestApp::new(database);
    let host = adult(&app, "host").await;
    let (ride, invite) = create(&host, new_ride()).await;
    let costs = format!("{ride}/expenses");
    let friends = [adult(&app, "a").await, adult(&app, "b").await];
    for friend in &friends {
        assert_eq!(friend.send(GET, &costs, Value::Null).await, not_found());
        add(&host, friend, &invite).await;
    }
    let ids = [
        host.id().await,
        friends[0].id().await,
        friends[1].id().await,
    ];

    let fuel = json!({ "title": "Fuel", "amount": 10_000 });
    let (code, list) = host.send(POST, &costs, fuel).await;
    assert_eq!(code, StatusCode::CREATED);
    let paid: i64 = list["payments"]
        .as_array()
        .unwrap()
        .iter()
        .map(|payment| payment["amount"].as_i64().unwrap())
        .sum();
    // Someone pays the odd paisa, depending on the order of the IDs.
    assert!([6_666, 6_667].contains(&paid), "{list}");

    // One friend pays for the other alone.
    let lunch = json!({ "title": "Lunch", "amount": 50_000, "split_between": [ids[2]] });
    let (_, list) = friends[0].send(POST, &costs, lunch).await;
    assert_eq!(list["total"], 60_000);
    let payments = list["payments"].as_array().unwrap();
    assert!(
        payments
            .iter()
            .all(|payment| payment["from"] == ids[2].as_str())
    );
    assert_eq!(payments.len(), 2);

    // Only the one who paid it, or the host, can take it back.
    let first = format!("{costs}/{}", list["expenses"][1]["id"].as_str().unwrap());
    let second = format!("{costs}/{}", list["expenses"][0]["id"].as_str().unwrap());
    assert_eq!(
        friends[0].send(DELETE, &first, Value::Null).await,
        not_found()
    );
    assert_eq!(
        host.send(DELETE, &second, Value::Null).await.0,
        StatusCode::OK
    );
    let (_, list) = host.send(DELETE, &first, Value::Null).await;
    assert_eq!(list, json!({ "total": 0, "expenses": [], "payments": [] }));
}

#[sqlx::test]
async fn wrong_costs_are_refused(database: PgPool) {
    let app = TestApp::new(database);
    let host = adult(&app, "host").await;
    let stranger = adult(&app, "stranger").await;
    let (ride, _) = create(&host, new_ride()).await;
    let costs = format!("{ride}/expenses");
    let fuel = json!({ "title": "Fuel", "amount": 100 });
    assert_eq!(stranger.send(POST, &costs, fuel.clone()).await, not_found());
    for (field, value) in [
        ("title", json!(" ")),
        ("amount", json!(0)),
        ("amount", json!(-5)),
        ("amount", json!(100_000_001)),
        ("split_between", json!([])),
        ("split_between", json!([stranger.id().await])),
    ] {
        let mut cost = fuel.clone();
        cost[field] = value;
        assert_eq!(
            host.send(POST, &costs, cost).await,
            error(StatusCode::BAD_REQUEST, "invalid_request"),
            "{field}"
        );
    }
    act(&host, &ride, "cancel").await;
    assert_eq!(host.send(POST, &costs, fuel).await, wrong_state());
}

#[sqlx::test]
async fn badges_count_only_finished_rides(database: PgPool) {
    let app = TestApp::new(database);
    let host = adult(&app, "host").await;
    let (finished, _) = create(&host, new_ride()).await;
    create(&host, new_ride()).await;
    act(&host, &finished, "start").await;
    let distance = json!({ "distance_m": 150_900 });
    host.send(PUT, &format!("{finished}/my-distance"), distance)
        .await;
    act(&host, &finished, "end").await;

    let (_, badges) = host.send(GET, "/me/badges", Value::Null).await;
    let progress = |kind: &str, goal: i64| {
        let mut all = badges.as_array().unwrap().iter();
        let badge = all.find(|badge| badge["kind"] == kind && badge["goal"] == goal);
        badge.unwrap()["progress"].as_i64().unwrap()
    };
    assert_eq!(progress("distance_km", 100), 100);
    assert_eq!(progress("distance_km", 1_000), 150);
    assert_eq!(progress("rides", 10), 1);
    assert_eq!(progress("hosted", 1), 1);
    assert_eq!(progress("places", 3), 1);
}

#[sqlx::test]
async fn riders_find_rides_that_suit_them(database: PgPool) {
    let app = TestApp::new(database);
    let host = adult(&app, "host").await;
    let rider = adult(&app, "rider").await;
    let mut easy = new_ride();
    easy["title"] = json!("Easy");
    easy["visibility"] = json!("public");
    let mut hard = easy.clone();
    hard["title"] = json!("Hard");
    hard["starts_at"] = json!(Utc::now() + TimeDelta::days(2));
    hard["pace"] = json!("steady");
    hard["experience"] = json!("experienced");
    hard["min_engine_cc"] = json!(350);
    create(&host, easy).await;
    let (hard, _) = create(&host, hard).await;

    for (wish, expected) in [
        (json!({}), vec!["Easy", "Hard"]),
        (json!({ "pace": "steady" }), vec!["Hard"]),
        (json!({ "pace": "relaxed" }), vec!["Easy"]),
        (json!({ "experience": "some" }), vec!["Easy"]),
        (json!({ "experience": "experienced" }), vec!["Easy", "Hard"]),
        (json!({ "engine_cc": 349 }), vec!["Easy"]),
        (json!({ "engine_cc": 350 }), vec!["Easy", "Hard"]),
    ] {
        assert_eq!(
            titles(&search(&rider, wish.clone()).await),
            expected,
            "{wish}"
        );
    }

    let change = json!({ "experience": "anyone", "min_engine_cc": 0 });
    let (_, ride) = host.send(PATCH, &hard, change).await;
    assert_eq!(ride["pace"], "steady");
    assert_eq!(ride["experience"], "anyone");
    let page = search(&rider, json!({ "experience": "anyone", "engine_cc": 100 })).await;
    assert_eq!(titles(&page), ["Easy", "Hard"]);
}

#[sqlx::test]
async fn only_the_host_sees_what_riders_fill_in(database: PgPool) {
    let app = TestApp::new(database.clone());
    let host = adult(&app, "host").await;
    let rider = adult(&app, "rider").await;
    let other = adult(&app, "other").await;
    let (ride, invite) = create(&host, new_ride()).await;
    add(&host, &other, &invite).await;

    let form =
        json!({ "phone": true, "licence": true, "questions": [" Where will you meet us? "] });
    let (_, edited) = host.send(PATCH, &ride, json!({ "join_form": form })).await;
    let question = "Where will you meet us?";
    assert_eq!(
        edited["join_form"],
        json!({ "phone": true, "licence": true, "questions": [question] })
    );
    // Riders have to know the questions before they ask to join.
    let (_, seen) = rider.send(GET, &invite, Value::Null).await;
    assert_eq!(seen["join_form"], edited["join_form"]);

    let answers = json!({
        "phone": "+919876543210",
        "has_licence": true,
        "questions": [{ "question": question, "answer": "Panvel" }],
    });
    let path = format!("{invite}/join");
    let changed = error(StatusCode::CONFLICT, "join_form_changed");
    assert_eq!(join(&rider, &invite).await, changed);
    for (field, value, expected) in [
        ("phone", Value::Null, changed.clone()),
        ("has_licence", json!(false), changed.clone()),
        ("questions", json!([]), changed.clone()),
        (
            "questions",
            json!([{ "question": "Another one?", "answer": "Yes" }]),
            changed,
        ),
        (
            "questions",
            json!([{ "question": question, "answer": " " }]),
            error(StatusCode::BAD_REQUEST, "invalid_request"),
        ),
        (
            "phone",
            json!("98765"),
            error(StatusCode::BAD_REQUEST, "invalid_phone"),
        ),
    ] {
        let mut bad = answers.clone();
        bad[field] = value;
        let reply = rider.send(POST, &path, json!({ "answers": bad })).await;
        assert_eq!(reply, expected, "{field}");
    }

    let (status, _) = rider.send(POST, &path, json!({ "answers": answers })).await;
    assert_eq!(status, StatusCode::OK);
    let (_, requests) = host
        .send(GET, &format!("{ride}/requests"), Value::Null)
        .await;
    assert_eq!(requests[0]["answers"], answers);
    let (_, approved) = decide(&host, &ride, &rider, self::status("approved")).await;
    assert_eq!(approved["details"]["members"][2]["answers"], answers);
    // Not even the rider who wrote them, so no other rider can either.
    for rider in [&rider, &other] {
        let (_, seen) = rider.send(GET, &ride, Value::Null).await;
        for member in seen["details"]["members"].as_array().unwrap() {
            assert_eq!(member["answers"], Value::Null);
        }
    }

    decide(&host, &ride, &rider, self::status("removed")).await;
    assert_eq!(saved_answers(&database).await, 0);
}

#[sqlx::test]
async fn answers_are_deleted_when_they_are_no_longer_needed(database: PgPool) {
    let app = TestApp::new(database.clone());
    let host = adult(&app, "host").await;
    let mut asking = new_ride();
    asking["join_form"] = json!({ "phone": true });
    let (ride, invite) = create(&host, asking.clone()).await;
    let path = format!("{invite}/join");
    let answers = json!({ "answers": { "phone": "+919876543210" } });

    let leaver = adult(&app, "leaver").await;
    leaver.send(POST, &path, answers.clone()).await;
    assert_eq!(saved_answers(&database).await, 1);
    act(&leaver, &ride, "leave").await;
    assert_eq!(saved_answers(&database).await, 0);

    let deleted = adult(&app, "deleted").await;
    deleted.send(POST, &path, answers.clone()).await;
    assert_eq!(saved_answers(&database).await, 1);
    deleted.send(DELETE, "/me", Value::Null).await;
    assert_eq!(saved_answers(&database).await, 0);

    let blocked = adult(&app, "blocked").await;
    blocked.send(POST, &path, answers.clone()).await;
    assert_eq!(saved_answers(&database).await, 1);
    let block = json!({ "user_id": blocked.id().await });
    host.send(POST, "/blocks", block).await;
    assert_eq!(saved_answers(&database).await, 0);

    let stays = adult(&app, "stays").await;
    stays.send(POST, &path, answers).await;
    act(&host, &ride, "start").await;
    act(&host, &ride, "end").await;
    for (days, expected) in [(29, 1), (31, 0)] {
        sqlx::query("UPDATE rides SET ended_at = now() - make_interval(days => $1)")
            .bind(days)
            .execute(&database)
            .await
            .unwrap();
        super::join_form::delete_old_answers(&database)
            .await
            .unwrap();
        assert_eq!(saved_answers(&database).await, expected);
    }

    // A form that asks nothing is no form.
    let (other, invite) = create(&host, asking).await;
    let (_, edited) = host.send(PATCH, &other, json!({ "join_form": {} })).await;
    assert_eq!(edited["join_form"], Value::Null);
    let newcomer = adult(&app, "newcomer").await;
    assert_eq!(join(&newcomer, &invite).await.0, StatusCode::OK);
}

async fn saved_answers(database: &PgPool) -> i64 {
    sqlx::query_scalar("SELECT count(*) FROM ride_members WHERE answers IS NOT NULL")
        .fetch_one(database)
        .await
        .unwrap()
}

#[sqlx::test]
async fn xp_comes_from_distance_hosting_and_new_places(database: PgPool) {
    let app = TestApp::new(database);
    let host = adult(&app, "host").await;
    let rider = adult(&app, "rider").await;
    let (_, nothing) = host.send(GET, "/me/level", Value::Null).await;
    assert_eq!(
        nothing,
        json!({ "level": 1, "xp": 0, "from_xp": 0, "next_xp": 100, "last_ride": null })
    );

    // With someone else, alone, too short, and very long.
    for (meters, with_rider) in [
        (50_900, true),
        (20_000, false),
        (4_999, true),
        (450_000, false),
    ] {
        let (ride, invite) = create(&host, new_ride()).await;
        if with_rider {
            add(&host, &rider, &invite).await;
        }
        act(&host, &ride, "start").await;
        let distance = json!({ "distance_m": meters });
        host.send(PUT, &format!("{ride}/my-distance"), distance)
            .await;
        act(&host, &ride, "end").await;
    }
    let (_, level) = host.send(GET, "/me/level", Value::Null).await;
    // 50 + 40 + 25, then 20, nothing, and 300.
    assert_eq!(level["xp"], 435);
    assert_eq!(level["level"], 3);
    assert_eq!(level["next_xp"], 600);
    assert_eq!(
        level["last_ride"],
        json!({ "title": "Coffee run", "end_area": "Lonavala", "distance": 300, "hosting": 0,
                "new_place": 0 })
    );
    // The rider's phone never sent a distance.
    let (_, level) = rider.send(GET, "/me/level", Value::Null).await;
    assert_eq!(level["xp"], 0);
}
