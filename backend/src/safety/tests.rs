use crate::rides::tests::{DELETE, GET, POST, act, add, adult, create, join, new_ride, not_found};
use crate::test_support::{Rider, TestApp, error, google_claims, sign_like_google};
use axum::http::StatusCode;
use serde_json::{Value, json};
use sqlx::PgPool;

async fn block(rider: &Rider<'_>, other: &Rider<'_>) {
    let body = json!({ "user_id": other.id().await });
    let (status, _) = rider.send(POST, "/blocks", body).await;
    assert_eq!(status, StatusCode::NO_CONTENT);
}

#[sqlx::test]
async fn blocked_riders_cannot_find_or_join_each_other(database: PgPool) {
    let app = TestApp::new(database);
    let host = adult(&app, "host").await;
    let other = adult(&app, "other").await;
    let mut ride = new_ride();
    ride["visibility"] = json!("public");
    let (ride, invite) = create(&host, ride).await;
    let search = json!({ "lat": 19.06, "lng": 72.83, "radius_km": 10 });

    // It works in both directions, whoever did the blocking.
    for (blocker, blocked) in [(&host, &other), (&other, &host)] {
        block(blocker, blocked).await;
        assert_eq!(other.send(GET, &ride, Value::Null).await, not_found());
        assert_eq!(other.send(GET, &invite, Value::Null).await, not_found());
        assert_eq!(join(&other, &ride).await, not_found());
        assert_eq!(join(&other, &invite).await, not_found());
        let (_, page) = other.send(POST, "/rides/search", search.clone()).await;
        assert_eq!(page["rides"], json!([]));

        let (_, list) = blocker.send(GET, "/blocks", Value::Null).await;
        assert_eq!(list[0]["user_id"], blocked.id().await);
        let path = format!("/blocks/{}", blocked.id().await);
        let (status, _) = blocker.send(DELETE, &path, Value::Null).await;
        assert_eq!(status, StatusCode::NO_CONTENT);
    }
    let (_, page) = other.send(POST, "/rides/search", search).await;
    assert_eq!(page["rides"].as_array().unwrap().len(), 1);
    assert_eq!(join(&other, &ride).await.0, StatusCode::OK);
}

#[sqlx::test]
async fn blocking_ends_shared_rides(database: PgPool) {
    let app = TestApp::new(database);
    let me = adult(&app, "me").await;
    let other = adult(&app, "other").await;
    let (mine, invite) = create(&me, new_ride()).await;
    add(&me, &other, &invite).await;
    act(&me, &mine, "start").await;
    let (theirs, invite) = create(&other, new_ride()).await;
    add(&other, &me, &invite).await;
    let (past, invite) = create(&me, new_ride()).await;
    add(&me, &other, &invite).await;
    act(&me, &past, "start").await;
    act(&me, &past, "end").await;

    block(&me, &other).await;
    assert_eq!(other.send(GET, &mine, Value::Null).await, not_found());
    assert_eq!(me.send(GET, &theirs, Value::Null).await, not_found());
    let (status, _) = other.send(GET, &past, Value::Null).await;
    assert_eq!(status, StatusCode::OK, "past rides stay");
}

#[sqlx::test]
async fn blocks_need_a_real_other_rider(database: PgPool) {
    let app = TestApp::new(database);
    let me = adult(&app, "me").await;
    let myself = json!({ "user_id": me.id().await });
    assert_eq!(
        me.send(POST, "/blocks", myself).await,
        error(StatusCode::BAD_REQUEST, "invalid_request")
    );
    let nobody = json!({ "user_id": uuid::Uuid::new_v4() });
    assert_eq!(me.send(POST, "/blocks", nobody).await, not_found());
}

#[sqlx::test]
async fn riders_can_be_reported(database: PgPool) {
    let app = TestApp::new(database.clone());
    let me = adult(&app, "me").await;
    let other = adult(&app, "other").await;
    let (ride, invite) = create(&other, new_ride()).await;
    let ride_id = ride.trim_start_matches("/rides/").to_owned();
    let report = json!({
        "user_id": other.id().await,
        "ride_id": ride_id,
        "reason": "Rode dangerously.\nShouted at others.",
    });

    assert_eq!(
        me.send(POST, "/reports", report.clone()).await,
        not_found(),
        "a ride I was never in"
    );
    join(&me, &invite).await;
    for _ in 0..20 {
        let (status, _) = me.send(POST, "/reports", report.clone()).await;
        assert_eq!(status, StatusCode::NO_CONTENT);
    }
    assert_eq!(
        me.send(POST, "/reports", report).await,
        error(StatusCode::TOO_MANY_REQUESTS, "too_many_reports")
    );
    let empty = json!({ "user_id": me.id().await, "reason": " " });
    assert_eq!(
        other.send(POST, "/reports", empty).await,
        error(StatusCode::BAD_REQUEST, "invalid_request")
    );
    let saved: i64 = sqlx::query_scalar("SELECT count(*) FROM reports WHERE status = 'open'")
        .fetch_one(&database)
        .await
        .unwrap();
    assert_eq!(saved, 20);
}

async fn log_in_status(app: &TestApp, google_id: &str) -> (StatusCode, Value) {
    let token = sign_like_google(&google_claims(google_id));
    let body = json!({ "id_token": token, "platform": "ios" });
    app.post("/auth/google", body).await
}

#[sqlx::test]
async fn a_moderator_can_lock_a_rider_out_and_let_them_back_in(database: PgPool) {
    let app = TestApp::new(database.clone());
    let moderator = adult(&app, "moderator").await;
    let bad = adult(&app, "bad").await;
    let victim = adult(&app, "victim").await;
    let (ride, invite) = create(&bad, new_ride()).await;
    add(&bad, &victim, &invite).await;
    let report = json!({ "user_id": bad.id().await, "reason": "Threats" });
    for _ in 0..2 {
        victim.send(POST, "/reports", report.clone()).await;
    }

    // For everyone else it looks as if there is no such page.
    let reports = "/moderation/reports";
    assert_eq!(moderator.send(GET, reports, Value::Null).await, not_found());
    sqlx::query("UPDATE users SET is_moderator = true WHERE google_id = 'moderator'")
        .execute(&database)
        .await
        .unwrap();
    assert_eq!(victim.send(GET, reports, Value::Null).await, not_found());
    assert_eq!(moderator.profile().await["is_moderator"], true);

    let (_, list) = moderator.send(GET, reports, Value::Null).await;
    assert_eq!(list.as_array().unwrap().len(), 2);
    assert_eq!(list[0]["reason"], "Threats");
    assert_eq!(list[0]["reporters"], 1);
    let close = format!("{reports}/{}/close", list[0]["id"].as_str().unwrap());
    let suspend = json!({ "suspend": true });
    assert_eq!(
        victim.send(POST, &close, suspend.clone()).await,
        not_found()
    );
    let (status, _) = moderator.send(POST, &close, suspend).await;
    assert_eq!(status, StatusCode::NO_CONTENT);

    // The rider is out at once, and the second report is dealt with too.
    let suspended = error(StatusCode::FORBIDDEN, "suspended");
    assert_eq!(log_in_status(&app, "bad").await, suspended);
    let (status, _) = bad.send(POST, "/rides", new_ride()).await;
    assert_eq!(status, StatusCode::UNAUTHORIZED);
    let (_, seen) = victim.send(GET, &ride, Value::Null).await;
    assert_eq!(seen["status"], "cancelled");
    let (_, list) = moderator.send(GET, reports, Value::Null).await;
    assert_eq!(list, json!([]));

    let (_, list) = moderator
        .send(GET, "/moderation/suspensions", Value::Null)
        .await;
    let path = format!(
        "/moderation/suspensions/{}",
        list[0]["user_id"].as_str().unwrap()
    );
    assert_eq!(victim.send(DELETE, &path, Value::Null).await, not_found());
    moderator.send(DELETE, &path, Value::Null).await;
    assert_eq!(log_in_status(&app, "bad").await.0, StatusCode::OK);
}

#[sqlx::test]
async fn a_moderator_cannot_be_locked_out(database: PgPool) {
    let app = TestApp::new(database.clone());
    let moderator = adult(&app, "moderator").await;
    let rider = adult(&app, "rider").await;
    sqlx::query("UPDATE users SET is_moderator = true WHERE google_id = 'moderator'")
        .execute(&database)
        .await
        .unwrap();
    let report = json!({ "user_id": moderator.id().await, "reason": "Unfair" });
    rider.send(POST, "/reports", report).await;
    let (_, list) = moderator
        .send(GET, "/moderation/reports", Value::Null)
        .await;
    let close = format!(
        "/moderation/reports/{}/close",
        list[0]["id"].as_str().unwrap()
    );
    let reply = moderator
        .send(POST, &close, json!({ "suspend": true }))
        .await;
    assert_eq!(reply, error(StatusCode::BAD_REQUEST, "invalid_request"));
    let (status, _) = moderator
        .send(POST, &close, json!({ "suspend": false }))
        .await;
    assert_eq!(status, StatusCode::NO_CONTENT);
}
