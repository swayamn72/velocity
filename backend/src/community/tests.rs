use crate::rides::tests::{DELETE, GET, PATCH, POST, PUT, act, adult, create, new_ride, not_found};
use crate::test_support::{Rider, TestApp, error};
use axum::http::StatusCode;
use serde_json::{Value, json};
use sqlx::PgPool;

async fn get(rider: &Rider<'_>, path: &str) -> Value {
    let (status, body) = rider.send(GET, path, Value::Null).await;
    assert_eq!(status, StatusCode::OK, "{path}: {body}");
    body
}

fn count(list: &Value) -> usize {
    list.as_array().unwrap().len()
}

async fn new_club(owner: &Rider<'_>, name: &str) -> String {
    let info = json!({ "name": name, "about": "Sunday rides", "area": "Mumbai" });
    let (status, club) = owner.send(POST, "/clubs", info).await;
    assert_eq!(status, StatusCode::CREATED, "{club}");
    format!("/clubs/{}", club["id"].as_str().unwrap())
}

async fn add_member(owner: &Rider<'_>, rider: &Rider<'_>, club: &str) {
    act(rider, club, "join").await;
    let path = format!("{club}/members/{}", rider.id().await);
    let (status, _) = owner
        .send(PATCH, &path, json!({ "status": "approved" }))
        .await;
    assert_eq!(status, StatusCode::OK);
}

#[sqlx::test]
async fn a_public_profile_has_no_private_details(database: PgPool) {
    let app = TestApp::new(database);
    let asha = adult(&app, "asha").await;
    let kabir = adult(&app, "kabir").await;
    let bike = json!({ "make": "KTM", "model": "390", "engine_cc": 373 });
    asha.send(POST, "/me/bikes", bike).await;
    let contact = json!({ "name": "Mother", "phone": "+919876543210" });
    asha.send(PUT, "/me/contacts/1", contact).await;
    let (ride, _) = create(&asha, new_ride()).await;
    act(&asha, &ride, "start").await;
    act(&asha, &ride, "end").await;

    let seen = get(&kabir, &format!("/riders/{}", asha.id().await)).await;
    assert_eq!((&seen["rides"], &seen["hosted"]), (&json!(1), &json!(1)));
    assert_eq!(seen["bikes"][0]["make"], "KTM");
    let text = seen.to_string();
    assert!(!text.contains("rider@") && !text.contains("98765"));
}

#[sqlx::test]
async fn following_shows_someones_public_rides(database: PgPool) {
    let app = TestApp::new(database);
    let host = adult(&app, "host").await;
    let fan = adult(&app, "fan").await;
    let profile = format!("/riders/{}", host.id().await);
    let follow = format!("{profile}/follow");
    let mut public = new_ride();
    public["visibility"] = json!("public");
    create(&host, public).await;
    create(&host, new_ride()).await;

    assert_eq!(count(&get(&fan, "/me/following/rides").await), 0);
    for _ in 0..2 {
        let (status, _) = fan.send(PUT, &follow, Value::Null).await;
        assert_eq!(status, StatusCode::NO_CONTENT);
    }
    let rides = get(&fan, "/me/following/rides").await;
    assert_eq!(count(&rides), 1, "not the invite-only ride");
    assert_eq!(count(&get(&fan, "/me/following").await), 1);
    assert_eq!(count(&get(&host, "/me/followers").await), 1);
    let seen = get(&fan, &profile).await;
    assert_eq!(
        (&seen["followers"], &seen["i_follow"]),
        (&json!(1), &json!(true))
    );

    fan.send(DELETE, &follow, Value::Null).await;
    assert_eq!(count(&get(&fan, "/me/following/rides").await), 0);
    let myself = format!("/riders/{}/follow", fan.id().await);
    assert_eq!(
        fan.send(PUT, &myself, Value::Null).await,
        error(StatusCode::BAD_REQUEST, "invalid_request")
    );
}

#[sqlx::test]
async fn blocking_separates_two_riders_everywhere(database: PgPool) {
    let app = TestApp::new(database);
    let owner = adult(&app, "owner").await;
    let rider = adult(&app, "rider").await;
    let club = new_club(&owner, "Coast Riders").await;
    add_member(&owner, &rider, &club).await;
    let profile = format!("/riders/{}", owner.id().await);
    let follow = format!("{profile}/follow");
    rider.send(PUT, &follow, Value::Null).await;

    let block = json!({ "user_id": rider.id().await });
    owner.send(POST, "/blocks", block).await;
    assert_eq!(rider.send(GET, &profile, Value::Null).await, not_found());
    assert_eq!(rider.send(PUT, &follow, Value::Null).await, not_found());
    assert_eq!(rider.send(GET, &club, Value::Null).await, not_found());
    assert_eq!(count(&get(&owner, "/me/followers").await), 0);
    assert_eq!(count(&get(&owner, &format!("{club}/members")).await), 1);
    let search = json!({ "name": "coast" });
    assert_eq!(rider.send(POST, "/clubs/search", search).await.1, json!([]));
}

#[sqlx::test]
async fn the_owner_decides_who_is_in_a_club(database: PgPool) {
    let app = TestApp::new(database);
    let owner = adult(&app, "owner").await;
    let rider = adult(&app, "rider").await;
    let club = new_club(&owner, "Coast Riders").await;
    let members = format!("{club}/members");
    assert_eq!(rider.send(GET, &members, Value::Null).await, not_found());

    for _ in 0..2 {
        let (_, seen) = rider.send(POST, &format!("{club}/join"), Value::Null).await;
        assert_eq!(seen["my_status"], "requested");
        assert_eq!(seen["request_count"], Value::Null, "only for the owner");
    }
    assert_eq!(rider.send(GET, &members, Value::Null).await, not_found());
    assert_eq!(get(&owner, &club).await["request_count"], 1);

    let path = format!("{members}/{}", rider.id().await);
    let approve = json!({ "status": "approved" });
    assert_eq!(rider.send(PATCH, &path, approve.clone()).await, not_found());
    let (_, seen) = owner.send(PATCH, &path, approve).await;
    assert_eq!(seen["member_count"], 2);
    assert_eq!(count(&get(&rider, &members).await), 2);

    owner
        .send(PATCH, &path, json!({ "status": "removed" }))
        .await;
    assert_eq!(rider.send(GET, &members, Value::Null).await, not_found());
    assert_eq!(
        rider.send(POST, &format!("{club}/join"), Value::Null).await,
        error(StatusCode::FORBIDDEN, "cannot_join")
    );
    assert_eq!(
        owner
            .send(POST, &format!("{club}/leave"), Value::Null)
            .await,
        error(StatusCode::CONFLICT, "host_cannot_leave")
    );
}

#[sqlx::test]
async fn members_see_the_private_rides_of_their_club(database: PgPool) {
    let app = TestApp::new(database);
    let owner = adult(&app, "owner").await;
    let member = adult(&app, "member").await;
    let outsider = adult(&app, "outsider").await;
    let club = new_club(&owner, "Coast Riders").await;
    let mut ride = new_ride();
    ride["club_id"] = json!(club.trim_start_matches("/clubs/"));
    assert_eq!(
        outsider.send(POST, "/rides", ride.clone()).await,
        not_found()
    );
    let (ride, _) = create(&owner, ride).await;
    let rides = format!("{club}/rides");

    assert_eq!(member.send(GET, &ride, Value::Null).await, not_found());
    act(&member, &club, "join").await;
    assert_eq!(
        member.send(GET, &ride, Value::Null).await,
        not_found(),
        "not approved yet"
    );
    add_member(&owner, &member, &club).await;
    assert_eq!(count(&get(&member, &rides).await), 1);
    let seen = get(&member, &ride).await;
    assert_eq!(seen["club_name"], "Coast Riders");
    assert_eq!(
        seen["details"],
        Value::Null,
        "the host still approves everyone"
    );
    let (_, seen) = member.send(POST, &format!("{ride}/join"), json!({})).await;
    assert_eq!(seen["my_status"], "requested");

    assert_eq!(outsider.send(GET, &rides, Value::Null).await, not_found());
    assert_eq!(
        outsider
            .send(POST, &format!("{ride}/join"), json!({}))
            .await,
        not_found()
    );
    owner.send(DELETE, &club, Value::Null).await;
    assert_eq!(
        get(&owner, &ride).await["club_id"],
        Value::Null,
        "the ride stays"
    );
}

#[sqlx::test]
async fn clubs_are_found_by_a_part_of_the_name(database: PgPool) {
    let app = TestApp::new(database);
    let owner = adult(&app, "owner").await;
    let club = new_club(&owner, "Coast Riders").await;
    new_club(&owner, "100% Himalayan").await;
    let search = async |name: &str| {
        let (_, found) = owner
            .send(POST, "/clubs/search", json!({ "name": name }))
            .await;
        count(&found)
    };
    assert_eq!(search("RIDE").await, 1);
    assert_eq!(search("%").await, 1, "a normal letter here");
    assert_eq!(search("_").await, 0);
    assert_eq!(count(&get(&owner, "/me/clubs").await), 2);

    let info = json!({ "name": "Hill Riders", "about": "", "area": null });
    let (_, seen) = owner.send(PUT, &club, info.clone()).await;
    assert_eq!(
        (&seen["name"], &seen["about"]),
        (&json!("Hill Riders"), &Value::Null)
    );
    let other = adult(&app, "other").await;
    assert_eq!(other.send(PUT, &club, info).await, not_found());
    for number in 0..3 {
        new_club(&owner, &format!("Club {number}")).await;
    }
    assert_eq!(
        owner.send(POST, "/clubs", json!({ "name": "Sixth" })).await,
        error(StatusCode::CONFLICT, "too_many_clubs")
    );
}

#[sqlx::test]
async fn a_club_survives_its_owner(database: PgPool) {
    let app = TestApp::new(database);
    let owner = adult(&app, "owner").await;
    let first = adult(&app, "first").await;
    let second = adult(&app, "second").await;
    let club = new_club(&owner, "Coast Riders").await;
    let empty = new_club(&owner, "Just me").await;
    add_member(&owner, &first, &club).await;
    add_member(&owner, &second, &club).await;
    first
        .send(
            PUT,
            &format!("/riders/{}/follow", owner.id().await),
            Value::Null,
        )
        .await;

    owner.send(DELETE, "/me", Value::Null).await;
    let seen = get(&second, &club).await;
    assert_eq!(
        seen["owner_id"],
        json!(first.id().await),
        "the longest member"
    );
    assert_eq!(seen["member_count"], 2);
    assert_eq!(second.send(GET, &empty, Value::Null).await, not_found());
    assert_eq!(count(&get(&first, "/me/following").await), 0);
}
