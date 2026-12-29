use super::photos::{delete_unused, tests::jpeg};
use crate::rides::tests::{
    DELETE, GET, POST, PUT, act, add, adult, create, join, new_ride, not_found,
};
use crate::test_support::{Rider, TestApp, error};
use axum::http::StatusCode;
use serde_json::{Value, json};
use sqlx::PgPool;

async fn upload(app: &TestApp, rider: &Rider<'_>) -> Value {
    let (status, photo) = app.upload(&rider.token, jpeg(b"GPS")).await;
    assert_eq!(status, StatusCode::CREATED);
    photo["id"].clone()
}

/// Returns the address of the new post.
async fn write(author: &Rider<'_>, post: Value) -> String {
    let (status, post) = author.send(POST, "/posts", post).await;
    assert_eq!(status, StatusCode::CREATED, "{post}");
    format!("/posts/{}", post["id"].as_str().unwrap())
}

async fn texts(rider: &Rider<'_>, path: &str) -> Vec<String> {
    let (status, posts) = rider.send(GET, path, Value::Null).await;
    assert_eq!(status, StatusCode::OK, "{posts}");
    let posts = posts.as_array().unwrap().iter();
    posts
        .map(|post| post["text"].as_str().unwrap().to_owned())
        .collect()
}

async fn photos(database: &PgPool) -> i64 {
    sqlx::query_scalar("SELECT count(*) FROM photos")
        .fetch_one(database)
        .await
        .unwrap()
}

#[sqlx::test]
async fn a_post_shows_its_ride_photo_likes_and_comments(database: PgPool) {
    let app = TestApp::new(database);
    let asha = adult(&app, "asha").await;
    let kabir = adult(&app, "kabir").await;
    let (ride, invite) = create(&asha, new_ride()).await;
    add(&asha, &kabir, &invite).await;
    let ride_id = ride.trim_start_matches("/rides/");
    let mut post = json!({ "text": "What a day", "ride_id": ride_id });
    // Not before the ride is over.
    assert_eq!(asha.send(POST, "/posts", post.clone()).await, not_found());
    act(&asha, &ride, "start").await;
    let distance = json!({ "distance_m": 91_000 });
    asha.send(PUT, &format!("{ride}/my-distance"), distance)
        .await;
    act(&asha, &ride, "end").await;

    let photo = upload(&app, &asha).await;
    post["photo_id"] = photo.clone();
    let path = write(&asha, post.clone()).await;
    for _ in 0..2 {
        kabir.send(PUT, &format!("{path}/like"), Value::Null).await;
    }
    let comments = format!("{path}/comments");
    for text in ["First", "Second"] {
        let (status, _) = kabir.send(POST, &comments, json!({ "text": text })).await;
        assert_eq!(status, StatusCode::CREATED);
    }

    let (_, seen) = kabir.send(GET, &path, Value::Null).await;
    assert_eq!(seen["ride_title"], "Coffee run");
    assert_eq!(seen["ride_distance_m"], 91_000);
    assert_eq!(seen["photo_id"], photo);
    assert_eq!((&seen["likes"], &seen["comments"]), (&json!(1), &json!(2)));
    assert_eq!(seen["i_like"], true);
    let (_, seen) = asha.send(GET, &path, Value::Null).await;
    assert_eq!(seen["i_like"], false);
    let (_, list) = asha.send(GET, &comments, Value::Null).await;
    assert_eq!(list[0]["text"], "First");
    let photo_path = format!("/photos/{}", photo.as_str().unwrap());
    assert_eq!(
        kabir.send(GET, &photo_path, Value::Null).await.0,
        StatusCode::OK
    );
    assert_eq!(app.get_status(&photo_path).await, StatusCode::UNAUTHORIZED);

    // The author of the post can remove a comment, but only the author can remove the post.
    let comment = format!("/comments/{}", list[0]["id"].as_str().unwrap());
    assert_eq!(
        asha.send(DELETE, &comment, Value::Null).await.0,
        StatusCode::NO_CONTENT
    );
    assert_eq!(kabir.send(DELETE, &path, Value::Null).await, not_found());
    kabir
        .send(DELETE, &format!("{path}/like"), Value::Null)
        .await;
    let (_, seen) = kabir.send(GET, &path, Value::Null).await;
    assert_eq!((&seen["likes"], &seen["comments"]), (&json!(0), &json!(1)));
    asha.send(DELETE, &path, Value::Null).await;
    assert_eq!(kabir.send(GET, &path, Value::Null).await, not_found());
}

#[sqlx::test]
async fn bad_posts_are_refused(database: PgPool) {
    let app = TestApp::new(database);
    let asha = adult(&app, "asha").await;
    let kabir = adult(&app, "kabir").await;
    let invalid = error(StatusCode::BAD_REQUEST, "invalid_request");
    for post in [
        json!({}),
        json!({ "text": " " }),
        json!({ "text": "x".repeat(1001) }),
    ] {
        assert_eq!(asha.send(POST, "/posts", post).await, invalid);
    }
    for image in [b"not a photo".to_vec(), vec![0xff; 1_500_001]] {
        assert_eq!(app.upload(&asha.token, image).await, invalid);
    }
    // Someone else's photo, and one that is already used.
    let photo = json!({ "photo_id": upload(&app, &asha).await });
    assert_eq!(kabir.send(POST, "/posts", photo.clone()).await, not_found());
    assert_eq!(
        kabir.send(PUT, "/me/photo", photo.clone()).await,
        not_found()
    );
    write(&asha, photo.clone()).await;
    assert_eq!(asha.send(POST, "/posts", photo).await, invalid);
    // A ride they only asked to join.
    let (ride, invite) = create(&asha, new_ride()).await;
    join(&kabir, &invite).await;
    act(&asha, &ride, "start").await;
    act(&asha, &ride, "end").await;
    let post = json!({ "text": "Me too", "ride_id": ride.trim_start_matches("/rides/") });
    assert_eq!(kabir.send(POST, "/posts", post).await, not_found());

    let young = Rider::log_in(&app, "young").await;
    assert_eq!(
        young.send(POST, "/posts", json!({ "text": "Hi" })).await,
        error(StatusCode::FORBIDDEN, "age_not_confirmed")
    );
    for number in 0..29 {
        write(&asha, json!({ "text": number.to_string() })).await;
    }
    assert_eq!(
        asha.send(POST, "/posts", json!({ "text": "One more" }))
            .await,
        error(StatusCode::TOO_MANY_REQUESTS, "too_many_posts")
    );
}

#[sqlx::test]
async fn the_feed_has_pages_and_can_show_only_followed_riders(database: PgPool) {
    let app = TestApp::new(database);
    let asha = adult(&app, "asha").await;
    let kabir = adult(&app, "kabir").await;
    let meera = adult(&app, "meera").await;
    let mut last = String::new();
    for number in 0..22 {
        last = write(&kabir, json!({ "text": format!("{number}") })).await;
    }
    write(&meera, json!({ "text": "Meera" })).await;
    write(&asha, json!({ "text": "Mine" })).await;

    let (_, page) = asha.send(GET, "/posts", Value::Null).await;
    assert_eq!(page.as_array().unwrap().len(), 20);
    assert_eq!(page[0]["text"], "Mine");
    let next = format!("/posts?before={}", page[19]["id"].as_str().unwrap());
    assert_eq!(texts(&asha, &next).await, ["3", "2", "1", "0"]);

    let kabir_id = kabir.id().await;
    assert_eq!(texts(&asha, "/posts?following=true").await, ["Mine"]);
    asha.send(PUT, &format!("/riders/{kabir_id}/follow"), Value::Null)
        .await;
    assert_eq!(
        texts(&asha, "/posts?following=true").await[..2],
        ["Mine", "21"]
    );
    let by_kabir = texts(&asha, &format!("/posts?author={kabir_id}")).await;
    assert_eq!(by_kabir[0], "21");

    // After a block neither sees the other, in posts or in comments.
    let on_meeras = {
        let (_, posts) = asha.send(GET, "/posts", Value::Null).await;
        format!("/posts/{}/comments", posts[1]["id"].as_str().unwrap())
    };
    kabir
        .send(POST, &on_meeras, json!({ "text": "Nice" }))
        .await;
    asha.send(POST, "/blocks", json!({ "user_id": kabir_id }))
        .await;
    assert_eq!(texts(&asha, "/posts").await, ["Mine", "Meera"]);
    assert!(!texts(&kabir, "/posts").await.contains(&"Mine".to_owned()));
    let (_, comments) = asha.send(GET, &on_meeras, Value::Null).await;
    assert_eq!(comments, json!([]));
    for (action, body) in [("like", Value::Null), ("comments", json!({ "text": "Hm" }))] {
        let method = if action == "like" { PUT } else { POST };
        let reply = asha.send(method, &format!("{last}/{action}"), body).await;
        assert_eq!(reply, not_found());
    }
    let bad = asha.send(GET, "/posts?before=x", Value::Null).await;
    assert_eq!(bad, error(StatusCode::BAD_REQUEST, "invalid_request"));
}

#[sqlx::test]
async fn photos_go_when_nothing_uses_them(database: PgPool) {
    let app = TestApp::new(database.clone());
    let asha = adult(&app, "asha").await;
    let profile = json!({ "photo_id": upload(&app, &asha).await });
    let (status, _) = asha.send(PUT, "/me/photo", profile.clone()).await;
    assert_eq!(status, StatusCode::NO_CONTENT);
    assert_eq!(asha.profile().await["photo_id"], profile["photo_id"]);
    let photo = json!({ "photo_id": upload(&app, &asha).await });
    write(&asha, photo).await;
    upload(&app, &asha).await;
    delete_unused(&database).await.unwrap();
    assert_eq!(photos(&database).await, 3, "new photos may still be used");

    sqlx::query("UPDATE photos SET created_at = now() - interval '2 days'")
        .execute(&database)
        .await
        .unwrap();
    delete_unused(&database).await.unwrap();
    assert_eq!(photos(&database).await, 2);
    asha.send(DELETE, "/me/photo", Value::Null).await;
    delete_unused(&database).await.unwrap();
    assert_eq!(photos(&database).await, 1);

    let (status, _) = asha.send(DELETE, "/me", Value::Null).await;
    assert_eq!(status, StatusCode::NO_CONTENT);
    assert_eq!(photos(&database).await, 0);
}

#[sqlx::test]
async fn a_moderator_can_delete_a_reported_post(database: PgPool) {
    let app = TestApp::new(database.clone());
    let author = adult(&app, "author").await;
    let reader = adult(&app, "reader").await;
    let moderator = adult(&app, "moderator").await;
    sqlx::query("UPDATE users SET is_moderator = true WHERE google_id = 'moderator'")
        .execute(&database)
        .await
        .unwrap();
    let path = write(&author, json!({ "text": "Something rude" })).await;
    let post_id = path.trim_start_matches("/posts/");
    let mut report = json!({
        "user_id": moderator.id().await, "post_id": post_id, "reason": "Rude",
    });
    // The post must be by the reported rider.
    assert_eq!(
        reader.send(POST, "/reports", report.clone()).await,
        not_found()
    );
    report["user_id"] = json!(author.id().await);
    let (status, _) = reader.send(POST, "/reports", report).await;
    assert_eq!(status, StatusCode::NO_CONTENT);

    let (_, reports) = moderator
        .send(GET, "/moderation/reports", Value::Null)
        .await;
    assert_eq!(reports[0]["post_text"], "Something rude");
    let close = format!(
        "/moderation/reports/{}/close",
        reports[0]["id"].as_str().unwrap()
    );
    let decision = json!({ "suspend": false, "delete_post": true });
    let (status, _) = moderator.send(POST, &close, decision).await;
    assert_eq!(status, StatusCode::NO_CONTENT);
    assert_eq!(reader.send(GET, &path, Value::Null).await, not_found());
}
