use super::tests::{DELETE, GET, PATCH, POST, adult, create, join, new_ride, not_found};
use crate::test_support::{Rider, TestApp, error};
use axum::http::StatusCode;
use serde_json::{Value, json};
use sqlx::PgPool;

async fn invite(host: &Rider<'_>, ride: &str, rider: &Rider<'_>) -> (StatusCode, Value) {
    let body = json!({ "user_id": rider.id().await });
    host.send(POST, &format!("{ride}/invites"), body).await
}

async fn count(rider: &Rider<'_>, path: &str) -> usize {
    let (status, list) = rider.send(GET, path, Value::Null).await;
    assert_eq!(status, StatusCode::OK, "{list}");
    list.as_array().unwrap().len()
}

#[sqlx::test]
async fn an_invited_rider_is_in_as_soon_as_they_say_yes(database: PgPool) {
    let app = TestApp::new(database);
    let host = adult(&app, "host").await;
    let friend = adult(&app, "friend").await;
    let (ride, _) = create(&host, new_ride()).await;
    let ride_id = ride.trim_start_matches("/rides/");

    // A private ride can't be seen before the invitation.
    assert_eq!(friend.send(GET, &ride, Value::Null).await, not_found());
    assert_eq!(join(&friend, &ride).await, not_found());
    assert_eq!(invite(&friend, &ride, &host).await, not_found());
    for _ in 0..2 {
        let (status, _) = invite(&host, &ride, &friend).await;
        assert_eq!(status, StatusCode::NO_CONTENT);
    }
    assert_eq!(count(&host, &format!("{ride}/invites")).await, 1);
    let (_, invites) = friend.send(GET, "/me/invites", Value::Null).await;
    assert_eq!(invites[0]["id"], ride_id);
    assert_eq!(invites[0]["invited"], true);
    // The exact places only come after saying yes.
    let (_, seen) = friend.send(GET, &ride, Value::Null).await;
    assert_eq!(seen["details"], Value::Null);

    let (status, joined) = join(&friend, &ride).await;
    assert_eq!(status, StatusCode::OK);
    assert_eq!(joined["my_status"], "approved");
    assert_eq!(joined["details"]["members"].as_array().unwrap().len(), 2);
    assert_eq!(count(&friend, "/me/invites").await, 0);
    assert_eq!(count(&host, &format!("{ride}/invites")).await, 0);
}

#[sqlx::test]
async fn an_invitation_can_be_refused_or_taken_back(database: PgPool) {
    let app = TestApp::new(database);
    let host = adult(&app, "host").await;
    let friend = adult(&app, "friend").await;
    let (ride, _) = create(&host, new_ride()).await;
    let ride_id = ride.trim_start_matches("/rides/");
    let withdraw = format!("{ride}/invites/{}", friend.id().await);

    invite(&host, &ride, &friend).await;
    host.send(DELETE, &withdraw, Value::Null).await;
    assert_eq!(join(&friend, &ride).await, not_found());
    invite(&host, &ride, &friend).await;
    assert_eq!(count(&friend, "/me/invites").await, 1);

    let decline = format!("/me/invites/{ride_id}");
    friend.send(DELETE, &decline, Value::Null).await;
    // Asking again doesn't bother someone who said no.
    invite(&host, &ride, &friend).await;
    assert_eq!(count(&friend, "/me/invites").await, 0);
    let (_, list) = host
        .send(GET, &format!("{ride}/invites"), Value::Null)
        .await;
    assert_eq!(list[0]["status"], "declined");
}

#[sqlx::test]
async fn invitations_respect_requests_places_and_blocks(database: PgPool) {
    let app = TestApp::new(database);
    let host = adult(&app, "host").await;
    let first = adult(&app, "first").await;
    let second = adult(&app, "second").await;
    let third = adult(&app, "third").await;
    let mut small = new_ride();
    small["max_riders"] = json!(2);
    let (ride, code) = create(&host, small).await;

    // They asked already, so the host approves them instead.
    join(&first, &code).await;
    assert_eq!(
        invite(&host, &ride, &first).await,
        error(StatusCode::CONFLICT, "already_asked")
    );
    // After a no, an invitation lets them in again.
    let member = format!("{ride}/members/{}", first.id().await);
    host.send(PATCH, &member, json!({ "status": "declined" }))
        .await;
    assert_eq!(
        join(&first, &code).await,
        error(StatusCode::FORBIDDEN, "cannot_join")
    );
    invite(&host, &ride, &first).await;
    invite(&host, &ride, &second).await;
    let (_, joined) = join(&first, &ride).await;
    assert_eq!(joined["my_status"], "approved");
    assert_eq!(
        join(&second, &ride).await,
        error(StatusCode::CONFLICT, "ride_full")
    );
    // The invitation is still there if a place becomes free.
    assert_eq!(count(&second, "/me/invites").await, 1);

    let block = json!({ "user_id": host.id().await });
    second.send(POST, "/blocks", block.clone()).await;
    assert_eq!(count(&second, "/me/invites").await, 0);
    third.send(POST, "/blocks", block).await;
    assert_eq!(invite(&host, &ride, &third).await, not_found());
}

#[sqlx::test]
async fn riders_find_each_other_by_name_or_username(database: PgPool) {
    let app = TestApp::new(database);
    let asha = adult(&app, "asha").await;
    let kabir = adult(&app, "kabir").await;
    let (_, profile) = kabir
        .send(
            PATCH,
            "/me",
            json!({ "name": "Kabir Shah", "username": "@Kabir_390" }),
        )
        .await;
    assert_eq!(profile["username"], "kabir_390");
    let take = |name: &str| json!({ "username": name });
    let taken = error(StatusCode::CONFLICT, "username_taken");
    assert_eq!(asha.send(PATCH, "/me", take("KABIR_390")).await, taken);
    assert_eq!(asha.send(PATCH, "/me", take("support")).await, taken);
    for bad in ["ab", "with space", "énorme", "a-b-c", ""] {
        assert_eq!(
            asha.send(PATCH, "/me", take(bad)).await,
            error(StatusCode::BAD_REQUEST, "invalid_username")
        );
    }

    let find = async |text: &str| {
        let body = json!({ "text": text });
        let (status, list) = asha.send(POST, "/riders/search", body).await;
        assert_eq!(status, StatusCode::OK);
        list.as_array().unwrap().len()
    };
    for text in ["shah", "KABIR", "@kabir_", "r_3"] {
        assert_eq!(find(text).await, 1, "{text}");
    }
    // Signs from the search language are just text, and the email is never searched.
    for text in ["%%", "r%3", "example.com"] {
        assert_eq!(find(text).await, 0, "{text}");
    }
    let one = json!({ "text": "k" });
    assert_eq!(
        asha.send(POST, "/riders/search", one).await,
        error(StatusCode::BAD_REQUEST, "invalid_request")
    );

    let block = json!({ "user_id": asha.id().await });
    kabir.send(POST, "/blocks", block).await;
    assert_eq!(find("kabir").await, 0);
    // Someone else can have the username after the account is gone.
    kabir.send(DELETE, "/me", Value::Null).await;
    let (status, _) = asha.send(PATCH, "/me", take("kabir_390")).await;
    assert_eq!(status, StatusCode::OK);
}
