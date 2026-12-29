use crate::test_support::{Rider, TestApp, error};
use axum::http::{Method, StatusCode};
use serde_json::{Value, json};
use sqlx::PgPool;

#[sqlx::test]
async fn a_new_profile_starts_with_googles_details(database: PgPool) {
    let app = TestApp::new(database);
    let rider = Rider::log_in(&app, "rider-1").await;
    let mut profile = rider.profile().await;
    assert!(profile.as_object_mut().unwrap().remove("id").is_some());
    assert_eq!(
        profile,
        json!({
            "name": "Asha",
            "email": "rider@example.com",
            "photo_url": "https://example.com/asha.jpg",
            "username": null,
            "photo_id": null,
            "age_confirmed": false,
            "is_moderator": false,
            "bikes": [],
            "emergency_contacts": [],
        })
    );
}

#[sqlx::test]
async fn profile_routes_need_a_login(database: PgPool) {
    let app = TestApp::new(database);
    for (method, path) in [
        (Method::GET, "/me"),
        (Method::PATCH, "/me"),
        (Method::DELETE, "/me"),
        (Method::POST, "/me/bikes"),
        (Method::DELETE, "/me/bikes/1"),
        (Method::PUT, "/me/contacts/1"),
        (Method::DELETE, "/me/contacts/1"),
    ] {
        assert_eq!(
            app.send_as("nonsense", method, path, json!({})).await,
            error(StatusCode::UNAUTHORIZED, "not_logged_in"),
            "{path}"
        );
    }
}

#[sqlx::test]
async fn editing_changes_only_what_was_sent(database: PgPool) {
    let app = TestApp::new(database);
    let rider = Rider::log_in(&app, "rider-1").await;

    let (status, profile) = rider
        .send(Method::PATCH, "/me", json!({ "name": "  Ash  " }))
        .await;
    assert_eq!(status, StatusCode::OK);
    assert_eq!(profile["name"], "Ash");
    assert_eq!(profile["age_confirmed"], false);

    let (_, profile) = rider
        .send(Method::PATCH, "/me", json!({ "age_confirmed": true }))
        .await;
    assert_eq!(profile["name"], "Ash");
    assert_eq!(profile["age_confirmed"], true);

    let too_long = "x".repeat(51);
    for body in [
        json!({ "name": "   " }),
        json!({ "name": too_long }),
        json!({ "name": "a\u{0}b" }),
        json!({ "age_confirmed": false }),
    ] {
        assert_eq!(
            rider.send(Method::PATCH, "/me", body).await,
            error(StatusCode::BAD_REQUEST, "invalid_request")
        );
    }
    assert_eq!(rider.profile().await, profile);
}

#[sqlx::test]
async fn bikes_can_be_added_and_removed(database: PgPool) {
    let app = TestApp::new(database);
    let rider = Rider::log_in(&app, "rider-1").await;

    let himalayan = json!({ "make": "Royal Enfield", "model": "Himalayan", "engine_cc": 452 });
    let (status, bike) = rider.send(Method::POST, "/me/bikes", himalayan).await;
    assert_eq!(status, StatusCode::CREATED);
    // Electric bikes have no engine size.
    let electric = json!({ "make": "Ather", "model": "450X" });
    let (_, ather) = rider.send(Method::POST, "/me/bikes", electric).await;
    assert_eq!(ather["engine_cc"], Value::Null);
    assert_eq!(rider.profile().await["bikes"], json!([bike, ather]));

    let path = format!("/me/bikes/{}", bike["id"].as_str().unwrap());
    let other = Rider::log_in(&app, "rider-2").await;
    let not_found = error(StatusCode::NOT_FOUND, "not_found");
    assert_eq!(
        other.send(Method::DELETE, &path, Value::Null).await,
        not_found,
        "someone else's bike"
    );
    assert_eq!(
        rider.send(Method::DELETE, &path, Value::Null).await.0,
        StatusCode::NO_CONTENT
    );
    for path in [path.as_str(), "/me/bikes/not-an-id"] {
        assert_eq!(
            rider.send(Method::DELETE, path, Value::Null).await,
            not_found
        );
    }
    assert_eq!(rider.profile().await["bikes"], json!([ather]));
}

#[sqlx::test]
async fn bikes_are_checked_and_limited(database: PgPool) {
    let app = TestApp::new(database);
    let rider = Rider::log_in(&app, "rider-1").await;

    for body in [
        json!({ "make": "", "model": "Himalayan" }),
        json!({ "make": "Royal Enfield" }),
        json!({ "make": "Royal Enfield", "model": "Himalayan", "engine_cc": 0 }),
    ] {
        assert_eq!(
            rider.send(Method::POST, "/me/bikes", body).await,
            error(StatusCode::BAD_REQUEST, "invalid_request")
        );
    }

    let bike = json!({ "make": "KTM", "model": "390 Adventure", "engine_cc": 399 });
    for _ in 0..9 {
        let (status, _) = rider.send(Method::POST, "/me/bikes", bike.clone()).await;
        assert_eq!(status, StatusCode::CREATED);
    }
    // There is room for one more, and two arrive together.
    let (first, second) = tokio::join!(
        rider.send(Method::POST, "/me/bikes", bike.clone()),
        rider.send(Method::POST, "/me/bikes", bike.clone())
    );
    let mut statuses = [first.0, second.0];
    statuses.sort();
    assert_eq!(statuses, [StatusCode::CREATED, StatusCode::CONFLICT]);
}

#[sqlx::test]
async fn emergency_contacts_have_three_slots(database: PgPool) {
    let app = TestApp::new(database);
    let rider = Rider::log_in(&app, "rider-1").await;
    let mother = json!({ "name": "Mother", "phone": "+919876543210" });
    let friend = json!({ "name": "Friend", "phone": "+919876543211" });

    for contact in [&mother, &friend] {
        let (status, _) = rider
            .send(Method::PUT, "/me/contacts/2", contact.clone())
            .await;
        assert_eq!(status, StatusCode::OK);
    }
    assert_eq!(
        rider.profile().await["emergency_contacts"],
        json!([{ "slot": 2, "name": "Friend", "phone": "+919876543211" }]),
        "the second contact replaces the first"
    );

    let not_found = error(StatusCode::NOT_FOUND, "not_found");
    for path in ["/me/contacts/0", "/me/contacts/4", "/me/contacts/x"] {
        assert_eq!(
            rider.send(Method::PUT, path, mother.clone()).await,
            not_found,
            "{path}"
        );
    }
    for phone in ["9876543210", "+0123456789", "+12", "+91 98765 43210", ""] {
        let body = json!({ "name": "Mother", "phone": phone });
        assert_eq!(
            rider.send(Method::PUT, "/me/contacts/1", body).await,
            error(StatusCode::BAD_REQUEST, "invalid_phone"),
            "{phone}"
        );
    }

    let (status, _) = rider
        .send(Method::DELETE, "/me/contacts/2", Value::Null)
        .await;
    assert_eq!(status, StatusCode::NO_CONTENT);
    assert_eq!(
        rider
            .send(Method::DELETE, "/me/contacts/2", Value::Null)
            .await,
        not_found
    );
}

#[sqlx::test]
async fn deleting_an_account_removes_personal_details(database: PgPool) {
    let app = TestApp::new(database.clone());
    let rider = Rider::log_in(&app, "rider-1").await;
    let other = Rider::log_in(&app, "rider-2").await;
    let bike = json!({ "make": "KTM", "model": "390 Adventure" });
    let contact = json!({ "name": "Mother", "phone": "+919876543210" });
    for person in [&rider, &other] {
        person.send(Method::POST, "/me/bikes", bike.clone()).await;
        person
            .send(Method::PUT, "/me/contacts/1", contact.clone())
            .await;
    }
    let old_id = rider.profile().await["id"].clone();
    let others_profile = other.profile().await;

    let (status, _) = rider.send(Method::DELETE, "/me", Value::Null).await;
    assert_eq!(status, StatusCode::NO_CONTENT);

    let left: String = sqlx::query_scalar(
        "SELECT concat(google_id, apple_id, email, name, photo_url, age_confirmed_at)
         FROM users WHERE deleted_at IS NOT NULL",
    )
    .fetch_one(&database)
    .await
    .unwrap();
    assert_eq!(left, "");
    for sql in [
        "SELECT count(*) FROM sessions",
        "SELECT count(*) FROM bikes",
        "SELECT count(*) FROM emergency_contacts",
    ] {
        let rows: i64 = sqlx::query_scalar(sql).fetch_one(&database).await.unwrap();
        assert_eq!(rows, 1, "only the other rider's row is left: {sql}");
    }
    assert_eq!(other.profile().await, others_profile);

    // The access token hasn't expired yet, but must be useless.
    for (method, path, body) in [
        (Method::GET, "/me", Value::Null),
        (Method::PATCH, "/me", json!({ "name": "Ghost" })),
        (Method::POST, "/me/bikes", bike),
        (Method::PUT, "/me/contacts/1", contact),
        (Method::DELETE, "/me", Value::Null),
    ] {
        assert_eq!(
            rider.send(method, path, body).await,
            error(StatusCode::UNAUTHORIZED, "not_logged_in"),
            "{path}"
        );
    }

    // The same Google account can start again with a new account.
    let again = Rider::log_in(&app, "rider-1").await;
    assert_ne!(again.profile().await["id"], old_id);
}

#[sqlx::test]
async fn reminders_belong_to_the_owner_of_the_bike(database: PgPool) {
    let app = TestApp::new(database);
    let rider = Rider::log_in(&app, "rider-1").await;
    let other = Rider::log_in(&app, "rider-2").await;
    let bike = json!({ "make": "KTM", "model": "390 Duke" });
    let (_, bike) = rider.send(Method::POST, "/me/bikes", bike).await;
    let bike = bike["id"].as_str().unwrap();
    let path = format!("/me/bikes/{bike}/reminders");
    let insurance = format!("{path}/insurance");
    let due = |date: &str| json!({ "due_on": date });

    for date in ["2027-05-01", "2027-03-01"] {
        let (status, _) = rider.send(Method::PUT, &insurance, due(date)).await;
        assert_eq!(status, StatusCode::NO_CONTENT);
    }
    assert_eq!(
        other.send(Method::PUT, &insurance, due("2027-01-01")).await,
        error(StatusCode::NOT_FOUND, "not_found")
    );
    other.send(Method::DELETE, &insurance, Value::Null).await;
    for (kind, date) in [("insurance", "1027-01-01"), ("insurance", "soon")] {
        let reply = rider
            .send(Method::PUT, &format!("{path}/{kind}"), due(date))
            .await;
        assert_eq!(reply, error(StatusCode::BAD_REQUEST, "invalid_request"));
    }
    let (_, list) = rider.send(Method::GET, "/me/reminders", Value::Null).await;
    let expected = json!([{ "bike_id": bike, "kind": "insurance", "due_on": "2027-03-01" }]);
    assert_eq!(list, expected);
    let (_, list) = other.send(Method::GET, "/me/reminders", Value::Null).await;
    assert_eq!(list, json!([]));

    rider.send(Method::DELETE, &insurance, Value::Null).await;
    let (_, list) = rider.send(Method::GET, "/me/reminders", Value::Null).await;
    assert_eq!(list, json!([]));
}
