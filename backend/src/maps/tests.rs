use super::geoapify::Geoapify;
use super::{Maps, RIDER_CREDITS_PER_DAY};
use crate::rides::tests::{GET, PATCH, POST, add, adult, create, new_ride, not_found};
use crate::test_support::{Rider, TestApp, error};
use axum::extract::{Query, State};
use axum::http::StatusCode;
use axum::response::{IntoResponse, Response};
use axum::routing::get;
use axum::{Json, Router};
use serde_json::{Value, json};
use sqlx::PgPool;
use std::collections::HashMap;
use std::sync::{Arc, Mutex};

type Questions = Arc<Mutex<Vec<HashMap<String, String>>>>;

/// Plays the part of Geoapify, in the format of the examples in its documentation.
/// There is no road to places south of the equator, and it breaks north of 50 degrees.
pub async fn fake_geoapify() -> (Geoapify, Questions) {
    /// Like the real one, it knows only hotels in another city for "marine drive".
    async fn complete(
        State(questions): State<Questions>,
        Query(question): Query<HashMap<String, String>>,
    ) -> Json<Value> {
        let hotel = json!({ "lat": 19.79, "lon": 85.83, "name": "Swosti Premium",
            "street": "Marine Drive Road", "city": "Puri", "state": "Odisha" });
        let tiger = |lat: f64, name: &str| {
            json!({ "lat": lat, "lon": 73.4062, "name": name,
                "street": "Ambi Valley Road", "county": "Mawal Subdistrict",
                "state": "Maharashtra", "address_line2": "Ambi Valley Road, - 402114, MH" })
        };
        let results = if question["text"].starts_with("marine") {
            json!([hotel])
        } else {
            json!([
                tiger(15.4, "Kali Tiger Reserve"),
                tiger(18.7546, "Tiger Point"),
                tiger(18.7549, "Tiger point"),
            ])
        };
        questions.lock().unwrap().push(question);
        Json(json!({ "results": results }))
    }
    async fn find(
        State(questions): State<Questions>,
        Query(question): Query<HashMap<String, String>>,
    ) -> Json<Value> {
        questions.lock().unwrap().push(question);
        Json(json!({ "results": [
            { "lat": 18.9442, "lon": 72.8237, "name": "Marine Drive", "suburb": "C Ward",
              "street": "Marine Drive", "city": "Mumbai", "state": "Maharashtra" },
        ] }))
    }
    async fn reverse(
        State(questions): State<Questions>,
        Query(question): Query<HashMap<String, String>>,
    ) -> Json<Value> {
        let away = if question["lat"] == "18.7546" {
            20.5
        } else {
            80.0
        };
        questions.lock().unwrap().push(question);
        Json(json!({ "results": [
            { "lat": 18.7547, "lon": 73.4063, "name": "Udipi Refreshment", "distance": away,
              "street": "Old Highway", "city": "Lonavala", "state": "Maharashtra" },
        ] }))
    }
    async fn nearby(
        State(questions): State<Questions>,
        Query(question): Query<HashMap<String, String>>,
    ) -> Json<Value> {
        questions.lock().unwrap().push(question);
        let feature = |name: Option<&str>, lat: f64, more: Value| {
            let mut properties = json!({ "lat": lat, "lon": 73.4, "name": name });
            properties
                .as_object_mut()
                .unwrap()
                .extend(more.as_object().unwrap().clone());
            json!({ "type": "Feature", "properties": properties })
        };
        Json(json!({ "type": "FeatureCollection", "features": [
            feature(Some("HP Khopoli"), 18.8, json!({ "address_line2": "Khopoli" })),
            feature(Some("Indian Oil"), 18.76, json!({
                "opening_hours": "24/7", "contact": { "phone": 912212345678_u64 } })),
            feature(None, 18.75, json!({})),
        ] }))
    }
    async fn road(
        State(questions): State<Questions>,
        Query(question): Query<HashMap<String, String>>,
    ) -> Response {
        let places: Vec<(f64, f64)> = question["waypoints"]
            .split('|')
            .map(|place| place.split_once(',').unwrap())
            .map(|(lat, lng)| (lat.parse().unwrap(), lng.parse().unwrap()))
            .collect();
        questions.lock().unwrap().push(question);
        if places.iter().any(|(lat, _)| *lat > 50.0) {
            return StatusCode::BAD_GATEWAY.into_response();
        }
        if places.iter().any(|(lat, _)| *lat < 0.0) {
            let problem = json!({ "statusCode": 400, "error": "Bad Request",
                "message": "No path could be found for input" });
            return (StatusCode::BAD_REQUEST, Json(problem)).into_response();
        }
        let step = |from: usize, kind: &str, text: &str, meters: f64| {
            json!({ "from_index": from, "to_index": from + 1, "distance": meters, "time": 60.4,
                "instruction": { "text": text, "type": kind, "streets": ["Khopoli Road"],
                    "transition_instruction": text } })
        };
        let legs: Vec<_> = places
            .windows(2)
            .map(|_| {
                json!({ "distance": 1000.4, "time": 120.8, "steps": [
                    step(0, "StartAtRight", "Drive east.", 600.0),
                    step(1, "Left", "Turn left onto Khopoli Road.", 400.4),
                    step(2, "DestinationReached", "You have arrived.", 0.0),
                ] })
            })
            .collect();
        let position = |lat: f64, lng: f64| json!({ "lon": lng, "lat": lat });
        let geometry: Vec<_> = places
            .windows(2)
            .map(|pair| {
                let ((a, b), (c, d)) = (pair[0], pair[1]);
                let middle = position((a + c) / 2.0, (b + d) / 2.0);
                json!([position(a, b), middle, position(c, d)])
            })
            .collect();
        Json(json!({ "results": [{
            "mode": "motorcycle", "distance": 1000.4 * legs.len() as f64, "time": 120.8,
            "legs": legs, "geometry": geometry,
        }] }))
        .into_response()
    }
    let questions = Questions::default();
    let routes = Router::new()
        .route("/v1/geocode/autocomplete", get(complete))
        .route("/v1/geocode/search", get(find))
        .route("/v1/geocode/reverse", get(reverse))
        .route("/v2/places", get(nearby))
        .route("/v1/routing", get(road))
        .with_state(questions.clone());
    let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
    let url = format!("http://{}", listener.local_addr().unwrap());
    tokio::spawn(axum::serve(listener, routes).into_future());
    (Geoapify::new(&url, "secret-key".into()).unwrap(), questions)
}

async fn app(database: PgPool) -> (TestApp, Questions) {
    let (geoapify, questions) = fake_geoapify().await;
    let maps = Maps::new(Some(geoapify), 1000);
    (TestApp::with_maps(database, maps), questions)
}

async fn ask(rider: &Rider<'_>, what: &str, body: Value) -> Value {
    let (status, reply) = rider.send(POST, &format!("/maps/{what}"), body).await;
    assert_eq!(status, StatusCode::OK, "{reply}");
    reply
}

fn no_route() -> (StatusCode, Value) {
    error(StatusCode::NOT_FOUND, "no_route")
}

fn unavailable() -> (StatusCode, Value) {
    error(StatusCode::SERVICE_UNAVAILABLE, "maps_unavailable")
}

#[sqlx::test]
async fn places_are_found_by_name_and_remembered(database: PgPool) {
    let (app, questions) = app(database).await;
    let asha = Rider::log_in(&app, "asha").await;
    let ravi = Rider::log_in(&app, "ravi").await;

    let search = json!({ "text": " Tiger ", "near": { "lat": 19.0596, "lng": 72.8295 } });
    let places = ask(&asha, "search", search).await;
    // The one that starts with "Tiger" comes first, and only once.
    assert_eq!(
        places,
        json!([
            { "lat": 18.7546, "lng": 73.4062, "name": "Tiger Point",
              "address": "Ambi Valley Road, Mawal, Maharashtra", "area": "Mawal" },
            { "lat": 15.4, "lng": 73.4062, "name": "Kali Tiger Reserve",
              "address": "Ambi Valley Road, Mawal, Maharashtra", "area": "Mawal" },
        ])
    );

    // Someone a few streets away types the same.
    let search = json!({ "text": "tiger", "near": { "lat": 19.0701, "lng": 72.8412 } });
    assert_eq!(ask(&ravi, "search", search).await, places);

    let questions = questions.lock().unwrap();
    let [question] = &questions[..] else {
        panic!("asked {} times", questions.len());
    };
    assert_eq!(question["text"], "tiger");
    // Longitude first, and only roughly where the rider is.
    assert_eq!(question["bias"], "proximity:72.8,19.1");
    assert_eq!(question["filter"], "countrycode:in,np,bt");
    assert_eq!(question["apiKey"], "secret-key");
}

#[sqlx::test]
async fn a_search_that_finds_nothing_good_looks_further(database: PgPool) {
    let (app, questions) = app(database).await;
    let asha = Rider::log_in(&app, "asha").await;
    let places = ask(&asha, "search", json!({ "text": "Marine Drive" })).await;
    assert_eq!(
        places[0],
        json!({ "lat": 18.9442, "lng": 72.8237, "name": "Marine Drive",
            "address": "Mumbai, Maharashtra", "area": "Mumbai" })
    );
    assert_eq!(places[1]["name"], "Swosti Premium");
    assert_eq!(questions.lock().unwrap().len(), 2);

    // The hotel in Puri has only some of these words, and is far away.
    let search = json!({ "text": "marine lines", "near": { "lat": 19.06, "lng": 72.83 } });
    let places = ask(&asha, "search", search).await;
    assert_eq!(places.as_array().unwrap().len(), 1);
    assert_eq!(places[0]["name"], "Marine Drive");
}

#[sqlx::test]
async fn a_pin_gets_a_name(database: PgPool) {
    let (app, questions) = app(database).await;
    let asha = Rider::log_in(&app, "asha").await;
    let named = ask(&asha, "name", json!({ "lat": 18.75461, "lng": 73.40622 })).await;
    assert_eq!(
        named,
        json!({ "name": "Udipi Refreshment", "address": "Old Highway, Lonavala, Maharashtra",
            "area": "Lonavala" })
    );
    // 80 metres away it is something else, but still the same street.
    let named = ask(&asha, "name", json!({ "lat": 18.7554, "lng": 73.40622 })).await;
    assert_eq!(named["name"], "Old Highway");
    let questions = questions.lock().unwrap();
    assert_eq!(
        (&*questions[0]["lat"], &*questions[0]["lon"]),
        ("18.7546", "73.4062")
    );
}

#[sqlx::test]
async fn nearby_places_come_closest_first(database: PgPool) {
    let (app, questions) = app(database).await;
    let asha = Rider::log_in(&app, "asha").await;
    let ravi = Rider::log_in(&app, "ravi").await;

    let need = json!({ "kind": "fuel", "lat": 18.7501, "lng": 73.4001 });
    let places = ask(&asha, "nearby", need).await;
    // The one without a name is left out.
    assert_eq!(places.as_array().unwrap().len(), 2);
    assert_eq!(places[0]["name"], "Indian Oil");
    // It was a number, not text.
    assert_eq!(places[0]["phone"], "912212345678");
    assert_eq!(places[0]["opening_hours"], "24/7");
    assert_eq!(places[1]["name"], "HP Khopoli");
    let distance = places[0]["distance_m"].as_i64().unwrap();
    assert!((1090..1110).contains(&distance), "{distance}");

    // Someone 400 metres away gets the same answer, but their own distances.
    let need = json!({ "kind": "fuel", "lat": 18.7537, "lng": 73.4001 });
    let places = ask(&ravi, "nearby", need).await;
    let distance = places[0]["distance_m"].as_i64().unwrap();
    assert!((690..710).contains(&distance), "{distance}");

    let questions = questions.lock().unwrap();
    assert_eq!(questions.len(), 1);
    assert_eq!(questions[0]["categories"], "service.vehicle.fuel");
    assert_eq!(questions[0]["filter"], "circle:73.4,18.75,30000");
}

#[sqlx::test]
async fn a_route_has_one_line_and_its_turns(database: PgPool) {
    let (app, questions) = app(database).await;
    let asha = Rider::log_in(&app, "asha").await;
    let places = json!({ "places": [
        { "lat": 38.5, "lng": -120.2 },
        { "lat": 40.7, "lng": -120.95 },
        { "lat": 43.252, "lng": -126.453 },
    ] });
    let route = ask(&asha, "route", places.clone()).await;
    assert_eq!(
        (&route["meters"], &route["seconds"]),
        (&json!(2001), &json!(121))
    );
    assert_eq!(
        route["legs"],
        json!([
            { "meters": 1000, "seconds": 121, "ends_at": 2 },
            { "meters": 1000, "seconds": 121, "ends_at": 4 },
        ])
    );
    let turns: Vec<_> = route["turns"]
        .as_array()
        .unwrap()
        .iter()
        .map(|turn| (turn["at"].as_i64().unwrap(), turn["kind"].as_str().unwrap()))
        .collect();
    // The place in the middle is in the line once, although both legs have it.
    assert_eq!(
        turns,
        [
            (0, "start"),
            (1, "left"),
            (2, "arrive"),
            (2, "start"),
            (3, "left"),
            (4, "arrive"),
        ]
    );
    assert_eq!(
        route["turns"][1],
        json!({ "at": 1, "kind": "left", "text": "Turn left onto Khopoli Road.",
            "road": "Khopoli Road", "exit": null, "meters": 400, "seconds": 60 })
    );

    ask(&asha, "route", places).await;
    let questions = questions.lock().unwrap();
    assert_eq!(questions.len(), 1);
    assert_eq!(questions[0]["mode"], "motorcycle");
    assert_eq!(questions[0]["avoid"], "ferries");
    assert_eq!(
        questions[0]["waypoints"],
        "38.5,-120.2|40.7,-120.95|43.252,-126.453"
    );
}

#[sqlx::test]
async fn everyone_in_a_ride_follows_the_same_saved_road(database: PgPool) {
    let (maps, questions) = app(database.clone()).await;
    let host = adult(&maps, "host").await;
    let friend = adult(&maps, "friend").await;
    let stranger = adult(&maps, "stranger").await;
    let (ride, invite) = create(&host, new_ride()).await;
    let path = format!("{ride}/route");

    let (status, route) = host.send(GET, &path, Value::Null).await;
    assert_eq!(status, StatusCode::OK);
    assert_eq!(stranger.send(GET, &path, Value::Null).await, not_found());
    add(&host, &friend, &invite).await;
    assert_eq!(
        friend.send(GET, &path, Value::Null).await,
        (StatusCode::OK, route.clone())
    );
    assert_eq!(questions.lock().unwrap().len(), 1);

    // It is in the database, so it doesn't need the map company any more.
    let offline = TestApp::new(database);
    let again = Rider::log_in(&offline, "friend").await;
    assert_eq!(
        again.send(GET, &path, Value::Null).await,
        (StatusCode::OK, route.clone())
    );

    // A new title keeps it. A new stop doesn't.
    host.send(PATCH, &ride, json!({ "title": "Chai run" }))
        .await;
    host.send(GET, &path, Value::Null).await;
    assert_eq!(questions.lock().unwrap().len(), 1);
    let stop = json!({ "lat": 18.7866, "lng": 73.3458, "name": "Khopoli" });
    let km = |ride: &Value| ride["road_km"].as_i64();
    let (_, before) = friend.send(GET, &ride, Value::Null).await;
    let meters = route["meters"].as_f64().unwrap();
    assert_eq!(km(&before), Some((meters / 1000.0).round() as i64));
    let (_, changed) = host.send(PATCH, &ride, json!({ "stops": [stop] })).await;
    assert_eq!(km(&changed), None, "the old road is gone");
    let (_, route) = friend.send(GET, &path, Value::Null).await;
    assert_eq!(route["legs"].as_array().unwrap().len(), 2);
    assert_eq!(
        questions.lock().unwrap()[1]["waypoints"],
        "19.0596,72.8295|18.7866,73.3458|18.7546,73.4062"
    );
    assert_eq!(again.send(GET, &path, Value::Null).await.1, route);
}

#[sqlx::test]
async fn problems_have_their_own_names(database: PgPool) {
    let (with_maps, _) = app(database.clone()).await;
    let asha = Rider::log_in(&with_maps, "asha").await;
    let to =
        |lat: f64| json!({ "places": [{ "lat": 19.0, "lng": 72.8 }, { "lat": lat, "lng": 73.0 }] });
    assert_eq!(asha.send(POST, "/maps/route", to(-1.0)).await, no_route());
    assert_eq!(
        asha.send(POST, "/maps/route", to(51.0)).await,
        unavailable()
    );
    // Too far away to ask at all.
    let far = json!({ "places": [{ "lat": 8.0, "lng": 77.0 }, { "lat": 60.0, "lng": 10.0 }] });
    assert_eq!(asha.send(POST, "/maps/route", far).await, no_route());

    let invalid = error(StatusCode::BAD_REQUEST, "invalid_request");
    let one = json!({ "places": [{ "lat": 19.0, "lng": 72.8 }] });
    for (what, body) in [
        ("route", one),
        ("route", to(91.0)),
        ("search", json!({ "text": " " })),
        (
            "nearby",
            json!({ "kind": "beer", "lat": 19.0, "lng": 72.8 }),
        ),
        ("name", json!({ "lat": 19.0, "lng": 181.0 })),
    ] {
        let reply = asha.send(POST, &format!("/maps/{what}"), body).await;
        assert_eq!(reply, invalid, "{what}");
    }

    let without_key = TestApp::new(database);
    let asha = Rider::log_in(&without_key, "asha").await;
    let search = json!({ "text": "tiger" });
    assert_eq!(asha.send(POST, "/maps/search", search).await, unavailable());
}

#[sqlx::test]
async fn nobody_can_use_up_all_credits(database: PgPool) {
    let (geoapify, _) = fake_geoapify().await;
    let maps = Maps::new(Some(geoapify), RIDER_CREDITS_PER_DAY + 1);
    let app = TestApp::with_maps(database, maps);
    let asha = Rider::log_in(&app, "asha").await;
    let ravi = Rider::log_in(&app, "ravi").await;
    let pin = |number: u32| json!({ "lat": 10.0 + f64::from(number) / 100.0, "lng": 73.0 });
    for number in 0..RIDER_CREDITS_PER_DAY {
        // The limit on all requests is counted by the minute.
        app.state().limits.reset();
        ask(&asha, "name", pin(number)).await;
    }
    app.state().limits.reset();
    assert_eq!(
        asha.send(POST, "/maps/name", pin(1000)).await,
        error(StatusCode::TOO_MANY_REQUESTS, "too_many_requests")
    );
    // What is already known costs nothing.
    ask(&asha, "name", pin(1)).await;

    // One credit is left for everyone else, and then the day is over.
    ask(&ravi, "name", pin(1000)).await;
    assert_eq!(
        ravi.send(POST, "/maps/name", pin(1001)).await,
        unavailable()
    );
}
