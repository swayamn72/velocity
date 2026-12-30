//! Finding places and roads. The apps never talk to the map company themselves: they ask this
//! server. So its key stays secret, riders stay anonymous to it, and we can switch to another
//! company without a new version of the apps.
//!
//! - this file: what the apps can ask, and how much each rider may ask
//! - `geoapify`: the only file that knows the map company
//! - `cache`: remembers answers, because each one costs money
//! - `line`: makes the line of a road small enough for bad signal
//!
//! The planned road of a ride is in `rides/route.rs`.

mod cache;
pub mod geoapify;
mod line;
#[cfg(test)]
mod real_roads;
#[cfg(test)]
pub mod tests;

use crate::app::AppState;
use crate::auth::access::CurrentUser;
use crate::error::{ApiError, JsonBody};
use crate::text;
use axum::Json;
use axum::extract::State;
use cache::Cache;
use chrono::{NaiveDate, Utc};
use geoapify::Geoapify;
use serde::{Deserialize, Serialize};
use std::collections::{HashMap, HashSet};
use std::sync::{Arc, Mutex};
use uuid::Uuid;

/// A start, 10 stops and a destination.
const MAX_PLACES: usize = 12;
/// In a straight line. More than from Kanyakumari to Leh, with a detour.
const MAX_ROUTE_M: f64 = 5_000_000.0;

/// Planning a ride costs about 40 credits, and a new route after a wrong turn 2 to 5.
const RIDER_CREDITS_PER_DAY: u32 = 300;

#[derive(Serialize, Deserialize, Clone, Copy, PartialEq, Debug)]
pub struct Point {
    pub lat: f64,
    pub lng: f64,
}

/// A place on the map. `area` is rough enough to show to people who haven't joined a ride.
#[derive(Serialize)]
pub struct FoundPlace {
    #[serde(flatten)]
    pub point: Point,
    pub name: String,
    pub address: Option<String>,
    pub area: Option<String>,
}

#[derive(Serialize)]
pub struct NearbyPlace {
    #[serde(flatten)]
    pub place: FoundPlace,
    pub phone: Option<String>,
    /// As written on OpenStreetMap, such as "Mo-Su 06:00-22:00".
    pub opening_hours: Option<String>,
}

/// What a rider may need on the road.
#[derive(Deserialize, Clone, Copy, Debug)]
#[serde(rename_all = "snake_case")]
pub enum Kind {
    Fuel,
    Food,
    /// Also punctures.
    Repair,
    Hospital,
}

/// A road for motorcycles through some places.
#[derive(Serialize, Deserialize, Debug, PartialEq)]
pub struct Route {
    pub meters: u32,
    /// Without breaks, on a normal day. Nobody knows the traffic of the moment.
    pub seconds: u32,
    /// See `line`.
    pub line: String,
    /// One from each place to the next.
    pub legs: Vec<Leg>,
    pub turns: Vec<Turn>,
}

#[derive(Serialize, Deserialize, Debug, PartialEq)]
pub struct Leg {
    pub meters: u32,
    pub seconds: u32,
    /// The point of the line where this leg ends, counted from 0.
    pub ends_at: usize,
}

#[derive(Serialize, Deserialize, Debug, PartialEq)]
pub struct Turn {
    /// The point of the line where it is.
    pub at: usize,
    pub kind: TurnKind,
    /// To show and to say aloud, such as "Turn left onto Khopoli Road."
    pub text: String,
    /// The road after the turn.
    pub road: Option<String>,
    /// Which exit of a roundabout.
    pub exit: Option<u8>,
    /// From here to the next turn.
    pub meters: u32,
    pub seconds: u32,
}

/// Which arrow the app shows.
#[derive(Serialize, Deserialize, Clone, Copy, Debug, PartialEq)]
#[serde(rename_all = "snake_case")]
pub enum TurnKind {
    Start,
    Straight,
    SlightLeft,
    Left,
    SharpLeft,
    SlightRight,
    Right,
    SharpRight,
    TurnAround,
    KeepLeft,
    KeepRight,
    ExitLeft,
    ExitRight,
    Merge,
    Roundabout,
    Ferry,
    /// At a stop or at the destination.
    Arrive,
}

#[derive(Clone)]
pub struct Maps(Arc<Inner>);

struct Inner {
    /// Empty without a key.
    company: Option<Geoapify>,
    credits_per_day: u32,
    used: Mutex<Used>,
    searches: Cache<Vec<FoundPlace>>,
    names: Cache<Option<FoundPlace>>,
    nearby: Cache<Vec<NearbyPlace>>,
    routes: Cache<Route>,
}

/// The credits used today.
#[derive(Default)]
struct Used {
    day: NaiveDate,
    total: u32,
    riders: HashMap<Uuid, u32>,
}

impl Maps {
    pub fn new(company: Option<Geoapify>, credits_per_day: u32) -> Self {
        Self(Arc::new(Inner {
            company,
            credits_per_day,
            used: Mutex::default(),
            searches: Cache::new(10_000),
            names: Cache::new(2_000),
            nearby: Cache::new(2_000),
            // A long route can take 100 kB.
            routes: Cache::new(200),
        }))
    }

    /// The best road for motorcycles through these places.
    pub async fn route(&self, rider: Uuid, places: &[Point]) -> Result<Arc<Route>, ApiError> {
        if !(2..=MAX_PLACES).contains(&places.len()) || !places.iter().all(Point::is_valid) {
            return Err(ApiError::InvalidRequest);
        }
        let straight: f64 = places
            .windows(2)
            .map(|pair| pair[0].meters_to(pair[1]))
            .sum();
        if straight > MAX_ROUTE_M {
            return Err(ApiError::NoRoute);
        }
        let key = places
            .iter()
            .map(|place| format!("{:.5},{:.5}", place.lat, place.lng))
            .collect::<Vec<_>>()
            .join("|");
        // One for each leg, one for each 500 km and one for staying off ferries.
        let credits = places.len() as u32 + (straight / 500_000.0) as u32;
        self.0
            .routes
            .get_or_ask(key, async { self.ask(rider, credits)?.route(places).await })
            .await
    }

    async fn search(
        &self,
        rider: Uuid,
        text: &str,
        near: Option<Point>,
    ) -> Result<Arc<Vec<FoundPlace>>, ApiError> {
        // About 10 km is enough to prefer places nearby. Riders close to each other then share
        // the answers, and the company never learns exactly where someone is.
        let near = near.map(|near| near.rounded(10.0));
        let text = text.to_lowercase();
        let key = format!("{text} {near:?}");
        self.0
            .searches
            .get_or_ask(key, async {
                let mut places = self.ask(rider, 1)?.complete(&text, near).await?;
                if !places
                    .iter()
                    .any(|place| rank(place, &text) <= ALL_WORDS_IN_NAME)
                {
                    places.extend(self.ask(rider, 1)?.find(&text, near).await?);
                }
                Ok(best(places, &text, near))
            })
            .await
    }

    async fn name_of(
        &self,
        rider: Uuid,
        point: Point,
    ) -> Result<Arc<Option<FoundPlace>>, ApiError> {
        // About 10 metres.
        let point = point.rounded(10_000.0);
        self.0
            .names
            .get_or_ask(format!("{point:?}"), async {
                self.ask(rider, 1)?.name_of(point).await
            })
            .await
    }

    async fn nearby(
        &self,
        rider: Uuid,
        kind: Kind,
        near: Point,
    ) -> Result<Arc<Vec<NearbyPlace>>, ApiError> {
        // About 1 km, for the same reasons as in `search`.
        let near = near.rounded(100.0);
        self.0
            .nearby
            .get_or_ask(format!("{kind:?} {near:?}"), async {
                self.ask(rider, 1)?.nearby(kind, near).await
            })
            .await
    }

    /// Call it before every question to the company. It counts the credits, so that one rider
    /// can't use up everyone's, and a mistake of ours can't become expensive.
    fn ask(&self, rider: Uuid, credits: u32) -> Result<&Geoapify, ApiError> {
        let company = self.0.company.as_ref().ok_or(ApiError::MapsUnavailable)?;
        let mut used = self.0.used.lock().unwrap();
        let today = Utc::now().date_naive();
        if used.day != today {
            *used = Used {
                day: today,
                ..Used::default()
            };
        }
        if used.total + credits > self.0.credits_per_day {
            tracing::error!("all map credits of today are used");
            return Err(ApiError::MapsUnavailable);
        }
        let by_rider = used.riders.entry(rider).or_default();
        if *by_rider + credits > RIDER_CREDITS_PER_DAY {
            return Err(ApiError::TooManyRequests);
        }
        *by_rider += credits;
        used.total += credits;
        Ok(company)
    }
}

/// How many places the app shows for a search.
const MAX_FOUND: usize = 8;
/// See `rank`.
const ALL_WORDS_IN_NAME: u8 = 2;
const SOME_WORDS: u8 = 4;

/// How well a place fits what the rider typed. 0 is best.
fn rank(place: &FoundPlace, text: &str) -> u8 {
    // "Lion's" and "Lions" are the same to riders.
    let simple = |text: &str| text.to_lowercase().replace(['\'', '’'], "");
    let (text, name) = (simple(text), simple(&place.name));
    let has_all_words = |place: &str| text.split_whitespace().all(|word| place.contains(word));
    if name == text {
        0
    } else if name.starts_with(&text) {
        1
    } else if has_all_words(&name) {
        ALL_WORDS_IN_NAME
    } else {
        let address = simple(place.address.as_deref().unwrap_or_default());
        if has_all_words(&format!("{name} {address}")) {
            3
        } else {
            SOME_WORDS
        }
    }
}

/// The best first, each place once. Places that fit equally well stay in the company's order,
/// which prefers closer ones.
fn best(mut places: Vec<FoundPlace>, text: &str, near: Option<Point>) -> Vec<FoundPlace> {
    // Something with only a few of the words can still be right, but not on the other side
    // of the country.
    places.retain(|place| {
        rank(place, text) < SOME_WORDS
            || near.is_none_or(|near| near.meters_to(place.point) < 200_000.0)
    });
    places.sort_by_key(|place| rank(place, text));
    let mut seen = HashSet::new();
    // A long road comes back in many pieces.
    places.retain(|place| seen.insert((place.name.to_lowercase(), place.area.clone())));
    places.truncate(MAX_FOUND);
    places
}

impl Point {
    pub fn is_valid(&self) -> bool {
        (-90.0..=90.0).contains(&self.lat) && (-180.0..=180.0).contains(&self.lng)
    }

    fn check(self) -> Result<Self, ApiError> {
        if self.is_valid() {
            Ok(self)
        } else {
            Err(ApiError::InvalidRequest)
        }
    }

    /// With 10 steps in a degree, the result is at most about 5 km away.
    fn rounded(self, steps: f64) -> Self {
        Self {
            lat: (self.lat * steps).round() / steps,
            lng: (self.lng * steps).round() / steps,
        }
    }

    /// In a straight line.
    pub fn meters_to(self, other: Self) -> f64 {
        const EARTH_RADIUS_M: f64 = 6_371_000.0;
        let (a, b) = (self.lat.to_radians(), other.lat.to_radians());
        let half_lat = (b - a) / 2.0;
        let half_lng = (other.lng - self.lng).to_radians() / 2.0;
        let h = half_lat.sin().powi(2) + a.cos() * b.cos() * half_lng.sin().powi(2);
        2.0 * EARTH_RADIUS_M * h.sqrt().min(1.0).asin()
    }
}

#[derive(Deserialize)]
pub struct Search {
    text: String,
    near: Option<Point>,
}

/// `POST /maps/search`: places whose name or address starts like this text.
pub async fn search(
    State(state): State<AppState>,
    user: CurrentUser,
    JsonBody(search): JsonBody<Search>,
) -> Result<Json<Arc<Vec<FoundPlace>>>, ApiError> {
    let text = text::clean(&search.text, 100)?;
    let near = search.near.map(Point::check).transpose()?;
    let places = state.maps.search(user.user_id, &text, near).await?;
    Ok(Json(places))
}

/// `POST /maps/name`: what is at this point, for a pin that someone drops on the map. The
/// reply is `null` if nobody knows.
pub async fn name(
    State(state): State<AppState>,
    user: CurrentUser,
    JsonBody(point): JsonBody<Point>,
) -> Result<Json<Option<NamedPoint>>, ApiError> {
    let point = point.check()?;
    let place = state.maps.name_of(user.user_id, point).await?;
    let named = Option::as_ref(&place).map(|place| NamedPoint {
        name: place.name.clone(),
        address: place.address.clone(),
        area: place.area.clone(),
    });
    Ok(Json(named))
}

/// Without a position, because the pin stays exactly where the rider dropped it.
#[derive(Serialize)]
pub struct NamedPoint {
    name: String,
    address: Option<String>,
    area: Option<String>,
}

#[derive(Deserialize)]
pub struct Need {
    kind: Kind,
    #[serde(flatten)]
    near: Point,
}

#[derive(Serialize)]
pub struct WithDistance<'a> {
    #[serde(flatten)]
    place: &'a NearbyPlace,
    /// In a straight line.
    distance_m: u32,
}

/// `POST /maps/nearby`: the closest places of one kind.
pub async fn nearby(
    State(state): State<AppState>,
    user: CurrentUser,
    JsonBody(need): JsonBody<Need>,
) -> Result<Json<serde_json::Value>, ApiError> {
    let here = need.near.check()?;
    let places = state.maps.nearby(user.user_id, need.kind, here).await?;
    // The remembered answer is for a point close by, so the distances are worked out here.
    let mut places: Vec<_> = places
        .iter()
        .map(|place| WithDistance {
            place,
            distance_m: here.meters_to(place.place.point).round() as u32,
        })
        .collect();
    places.sort_by_key(|place| place.distance_m);
    Ok(Json(serde_json::json!(places)))
}

#[derive(Deserialize)]
pub struct Places {
    places: Vec<Point>,
}

/// `POST /maps/route`: for planning a ride, and for finding the way back after a wrong turn.
pub async fn route(
    State(state): State<AppState>,
    user: CurrentUser,
    JsonBody(Places { places }): JsonBody<Places>,
) -> Result<Json<Arc<Route>>, ApiError> {
    Ok(Json(state.maps.route(user.user_id, &places).await?))
}
