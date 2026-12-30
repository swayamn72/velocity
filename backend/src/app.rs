use crate::auth::{self, provider::Provider};
use crate::community::{self, clubs, photos, posts};
use crate::limits::{LoginLimits, RequestLimits, limit_failed_logins};
use crate::live::{Live, signals, socket};
use crate::maps::{self, Maps};
use crate::profile::{self, bikes, contacts, reminders};
use crate::push::{self, Push, settings};
use crate::rides::{
    self, badges, expenses, invites, level, members, on_the_road, route, search, status, totals,
};
use crate::safety::{self, moderation};
use axum::Router;
use axum::extract::State;
use axum::http::StatusCode;
use axum::middleware::from_fn_with_state;
use axum::routing::{delete, get, patch, post, put};
use sqlx::PgPool;
use std::sync::Arc;

/// What every route can use. Each request gets a cheap copy that points to the same things.
#[derive(Clone)]
pub struct AppState {
    pub database: PgPool,
    pub auth_secret: Arc<str>,
    pub google: Arc<Provider>,
    pub apple: Arc<Provider>,
    pub live: Live,
    pub limits: RequestLimits,
    pub logins: LoginLimits,
    pub push: Push,
    pub maps: Maps,
}

/// Lists the server's routes. Tests use this same function without a real network port.
pub fn router(state: AppState) -> Router {
    let login = Router::new()
        .route("/auth/google", post(auth::log_in_with_google))
        .route("/auth/apple", post(auth::log_in_with_apple))
        .route("/auth/refresh", post(auth::refresh))
        .route_layer(from_fn_with_state(state.clone(), limit_failed_logins));
    Router::new()
        .merge(login)
        .route("/health", get(health))
        .route("/auth/logout", post(auth::logout))
        .route(
            "/me",
            get(profile::view)
                .patch(profile::edit)
                .delete(profile::delete),
        )
        .route(
            "/me/photo",
            put(photos::set_mine).delete(photos::remove_mine),
        )
        .route("/me/push-token", put(push::save_token))
        .route("/me/notifications", get(settings::show).put(settings::save))
        .route("/me/invites", get(invites::mine))
        .route("/me/invites/{ride_id}", delete(invites::decline))
        .route("/me/bikes", post(bikes::add))
        .route("/me/bikes/{id}", delete(bikes::remove))
        .route("/me/reminders", get(reminders::list))
        .route(
            "/me/bikes/{id}/reminders/{kind}",
            put(reminders::set).delete(reminders::remove),
        )
        .route(
            "/me/contacts/{slot}",
            put(contacts::set).delete(contacts::remove),
        )
        .route("/me/rides", get(rides::mine))
        .route("/me/totals", get(totals::show))
        .route("/me/badges", get(badges::list))
        .route("/me/level", get(level::show))
        .route("/rides", post(rides::create))
        .route("/rides/{id}", get(rides::show).patch(rides::edit))
        .route("/rides/search", post(search::search))
        .route("/rides/{id}/join", post(members::join))
        .route(
            "/rides/{id}/invites",
            get(invites::list).post(invites::invite),
        )
        .route("/rides/{id}/invites/{user_id}", delete(invites::withdraw))
        .route("/rides/{id}/requests", get(members::requests))
        .route("/rides/{id}/members/{user_id}", patch(members::change))
        .route(
            "/rides/{id}/members/{user_id}/contacts",
            get(signals::emergency_contacts),
        )
        .route("/rides/{id}/live", get(socket::connect))
        .route(
            "/rides/{id}/signals",
            get(signals::list).post(signals::send),
        )
        .route(
            "/rides/{id}/signals/{signal_id}",
            delete(signals::take_back),
        )
        .route("/rides/{id}/leave", post(members::leave))
        .route(
            "/rides/{id}/regroup",
            put(on_the_road::set_regroup).delete(on_the_road::clear_regroup),
        )
        .route("/rides/{id}/my-distance", put(on_the_road::save_distance))
        .route(
            "/rides/{id}/expenses",
            get(expenses::list).post(expenses::add),
        )
        .route(
            "/rides/{id}/expenses/{expense_id}",
            delete(expenses::remove),
        )
        .route("/rides/{id}/route", get(route::show))
        .route("/rides/{id}/start", post(status::start))
        .route("/rides/{id}/end", post(status::end))
        .route("/rides/{id}/cancel", post(status::cancel))
        .route("/invites/{code}", get(members::show_invite))
        .route("/invites/{code}/join", post(members::join_by_invite))
        .route("/maps/search", post(maps::search))
        .route("/maps/name", post(maps::name))
        .route("/maps/nearby", post(maps::nearby))
        .route("/maps/route", post(maps::route))
        .route("/riders/search", post(community::find_riders))
        .route("/riders/{id}", get(community::show_rider))
        .route(
            "/riders/{id}/follow",
            put(community::follow).delete(community::unfollow),
        )
        .route("/me/following", get(community::following))
        .route("/me/following/rides", get(community::followed_rides))
        .route("/me/followers", get(community::followers))
        .route("/me/clubs", get(clubs::mine))
        .route("/clubs", post(clubs::create))
        .route("/clubs/search", post(clubs::search))
        .route(
            "/clubs/{id}",
            get(clubs::show).put(clubs::edit).delete(clubs::delete),
        )
        .route("/clubs/{id}/join", post(clubs::join))
        .route("/clubs/{id}/leave", post(clubs::leave))
        .route("/clubs/{id}/rides", get(clubs::rides))
        .route("/clubs/{id}/members", get(clubs::members))
        .route("/clubs/{id}/members/{user_id}", patch(clubs::change_member))
        .route("/photos", post(photos::upload))
        .route("/photos/{id}", get(photos::show))
        .route("/posts", get(posts::list).post(posts::create))
        .route("/posts/{id}", get(posts::show).delete(posts::delete))
        .route("/posts/{id}/like", put(posts::like).delete(posts::unlike))
        .route(
            "/posts/{id}/comments",
            get(posts::comments).post(posts::add_comment),
        )
        .route("/comments/{id}", delete(posts::delete_comment))
        .route("/blocks", get(safety::list_blocks).post(safety::block))
        .route("/blocks/{user_id}", delete(safety::unblock))
        .route("/reports", post(safety::report))
        .route("/moderation/reports", get(moderation::reports))
        .route("/moderation/reports/{id}/close", post(moderation::close))
        .route("/moderation/suspensions", get(moderation::suspensions))
        .route(
            "/moderation/suspensions/{user_id}",
            delete(moderation::lift),
        )
        .with_state(state)
}

/// Hosting services call this to check that the server and database both work.
async fn health(State(state): State<AppState>) -> (StatusCode, &'static str) {
    match sqlx::query("SELECT 1").execute(&state.database).await {
        Ok(_) => (StatusCode::OK, "ok"),
        Err(error) => {
            tracing::error!(%error, "database check failed");
            (StatusCode::SERVICE_UNAVAILABLE, "database unavailable")
        }
    }
}

/// `sqlx::test` gives each test its own temporary database with all migrations applied.
#[cfg(test)]
mod tests {
    use crate::test_support::TestApp;
    use axum::http::StatusCode;
    use sqlx::PgPool;

    #[sqlx::test]
    async fn health_is_ok_when_the_database_works(database: PgPool) {
        let app = TestApp::new(database);
        assert_eq!(app.get_status("/health").await, StatusCode::OK);
    }

    #[sqlx::test]
    async fn health_reports_a_problem_when_the_database_is_closed(database: PgPool) {
        let app = TestApp::new(database.clone());
        database.close().await;
        assert_eq!(
            app.get_status("/health").await,
            StatusCode::SERVICE_UNAVAILABLE
        );
    }

    #[sqlx::test]
    async fn migrations_create_the_rides_table(database: PgPool) {
        let rides: i64 = sqlx::query_scalar("SELECT count(*) FROM rides")
            .fetch_one(&database)
            .await
            .unwrap();
        assert_eq!(rides, 0);
    }
}
