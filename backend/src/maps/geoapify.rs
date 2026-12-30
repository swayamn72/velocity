//! Geoapify finds places and roads with the open data of OpenStreetMap. Its free plan needs
//! "Powered by Geoapify" in the apps. The formats are on https://apidocs.geoapify.com.

use super::{FoundPlace, Kind, Leg, NearbyPlace, Point, Route, Turn, TurnKind, line};
use crate::error::ApiError;
use reqwest::{StatusCode, Url};
use serde::Deserialize;
use serde::de::DeserializeOwned;
use serde_json::Value;
use std::time::Duration;

pub const URL: &str = "https://api.geoapify.com";

/// India, and the countries people ride to from there: Nepal and Bhutan.
const COUNTRIES: &str = "countrycode:in,np,bt";
const NEARBY_RADIUS_M: u32 = 30_000;

pub struct Geoapify {
    http: reqwest::Client,
    url: String,
    /// A real secret: whoever has it can use up our credits.
    key: String,
}

impl Geoapify {
    pub fn new(url: &str, key: String) -> anyhow::Result<Self> {
        Ok(Self {
            http: reqwest::Client::builder()
                .timeout(Duration::from_secs(10))
                .build()?,
            url: url.to_owned(),
            key,
        })
    }

    /// Fits half a word too, such as "khop", but misses some places.
    pub async fn complete(
        &self,
        text: &str,
        near: Option<Point>,
    ) -> Result<Vec<FoundPlace>, ApiError> {
        self.search("/v1/geocode/autocomplete", text, near).await
    }

    /// Only for whole words, but finds more.
    pub async fn find(&self, text: &str, near: Option<Point>) -> Result<Vec<FoundPlace>, ApiError> {
        self.search("/v1/geocode/search", text, near).await
    }

    async fn search(
        &self,
        path: &str,
        text: &str,
        near: Option<Point>,
    ) -> Result<Vec<FoundPlace>, ApiError> {
        let mut query = vec![
            ("text", text.to_owned()),
            ("filter", COUNTRIES.to_owned()),
            ("lang", "en".to_owned()),
            ("limit", "10".to_owned()),
            ("format", "json".to_owned()),
        ];
        if let Some(near) = near {
            query.push(("bias", format!("proximity:{},{}", near.lng, near.lat)));
        }
        let found: Results = self.get(path, &query).await?.map_err(refused)?;
        Ok(found.results.iter().filter_map(to_place).collect())
    }

    /// What is at this point.
    pub async fn name_of(&self, point: Point) -> Result<Option<FoundPlace>, ApiError> {
        let query = [
            ("lat", point.lat.to_string()),
            ("lon", point.lng.to_string()),
            ("lang", "en".to_owned()),
            ("limit", "1".to_owned()),
            ("format", "json".to_owned()),
        ];
        let found: Results = self
            .get("/v1/geocode/reverse", &query)
            .await?
            .map_err(refused)?;
        let Some(closest) = found.results.first() else {
            return Ok(None);
        };
        let mut place = to_place(closest);
        // The name of a shop further away would be wrong for this pin, but its street is right.
        if closest["distance"].as_f64().is_some_and(|away| away > 50.0)
            && let Some(place) = &mut place
            && let Some(street) = text(closest, "street")
        {
            place.name = street;
        }
        Ok(place)
    }

    /// The 20 closest places, because more would cost more credits.
    pub async fn nearby(&self, kind: Kind, near: Point) -> Result<Vec<NearbyPlace>, ApiError> {
        #[derive(Deserialize)]
        struct Found {
            features: Vec<Feature>,
        }
        #[derive(Deserialize)]
        struct Feature {
            properties: Value,
        }
        let categories = match kind {
            Kind::Fuel => "service.vehicle.fuel",
            Kind::Food => "catering.restaurant,catering.cafe,catering.fast_food",
            Kind::Repair => "service.vehicle.repair",
            Kind::Hospital => "healthcare.hospital",
        };
        let Point { lat, lng } = near;
        let query = [
            ("categories", categories.to_owned()),
            ("filter", format!("circle:{lng},{lat},{NEARBY_RADIUS_M}")),
            ("bias", format!("proximity:{lng},{lat}")),
            ("lang", "en".to_owned()),
            ("limit", "20".to_owned()),
        ];
        let found: Found = self.get("/v2/places", &query).await?.map_err(refused)?;
        let places = found.features.iter().filter_map(|Feature { properties }| {
            Some(NearbyPlace {
                place: to_place(properties)?,
                opening_hours: text(properties, "opening_hours"),
                phone: text(&properties["contact"], "phone"),
            })
        });
        Ok(places.collect())
    }

    pub async fn route(&self, places: &[Point]) -> Result<Route, ApiError> {
        let waypoints: Vec<_> = places
            .iter()
            .map(|place| format!("{},{}", place.lat, place.lng))
            .collect();
        let query = [
            ("waypoints", waypoints.join("|")),
            // Unlike a car, it stays off roads where motorcycles are not allowed, such as the
            // Mumbai-Pune Expressway.
            ("mode", "motorcycle".to_owned()),
            // Otherwise it takes a boat trip to an island for a place near a pier.
            ("avoid", "ferries".to_owned()),
            // Its guess for a normal day. Without it, times are for empty roads.
            ("traffic", "approximated".to_owned()),
            ("details", "instruction_details".to_owned()),
            ("lang", "en".to_owned()),
            ("format", "json".to_owned()),
        ];
        let found: Results<Road> = self.get("/v1/routing", &query).await?.map_err(|message| {
            tracing::info!(message, "no route");
            ApiError::NoRoute
        })?;
        let road = found.results.into_iter().next().ok_or(ApiError::NoRoute)?;
        Ok(road.into_route())
    }

    /// The inner error is the company's explanation when it can't answer this question.
    async fn get<T: DeserializeOwned>(
        &self,
        path: &str,
        query: &[Pair],
    ) -> Result<Result<T, String>, ApiError> {
        let key = [("apiKey", self.key.clone())];
        let url = Url::parse_with_params(&format!("{}{path}", self.url), query.iter().chain(&key))
            .map_err(|error| {
                tracing::error!(%error, "the address of the map service is wrong");
                ApiError::Internal
            })?;
        let answer = async {
            let reply = self.http.get(url).send().await?;
            if reply.status() == StatusCode::BAD_REQUEST {
                return Ok(Err(reply.text().await?));
            }
            reply.error_for_status()?.json().await.map(Ok)
        };
        answer.await.map_err(|error: reqwest::Error| {
            // The address has our key, so it must not get into the log.
            tracing::error!(error = %error.without_url(), path, "the map service did not answer");
            ApiError::MapsUnavailable
        })
    }
}

type Pair = (&'static str, String);

/// We only ask for places in a way that always has an answer, even if it is an empty list.
fn refused(message: String) -> ApiError {
    tracing::error!(message, "the map service refused our question");
    ApiError::MapsUnavailable
}

#[derive(Deserialize)]
struct Results<T = Value> {
    results: Vec<T>,
}

/// Anyone can edit OpenStreetMap, so a phone "number" is sometimes text, and a name can be a
/// number. This accepts both.
fn text(properties: &Value, name: &str) -> Option<String> {
    match &properties[name] {
        Value::String(text) if !text.trim().is_empty() => Some(text.trim().to_owned()),
        Value::Number(number) => Some(number.to_string()),
        _ => None,
    }
}

/// Nothing if it has no position or no name at all.
fn to_place(found: &Value) -> Option<FoundPlace> {
    // Nobody in Mumbai says "H/W Ward" for Bandra.
    let suburb = text(found, "suburb").filter(|suburb| !suburb.ends_with("Ward"));
    let town = text(found, "city").or_else(|| {
        let county = text(found, "county")?;
        let short = county.trim_end_matches(" District");
        Some(short.trim_end_matches(" Subdistrict").to_owned())
    });
    let name = text(found, "name").or_else(|| text(found, "address_line1"))?;

    let mut address: Vec<String> = vec![];
    for part in [
        text(found, "street"),
        suburb.clone(),
        town.clone(),
        text(found, "state"),
    ] {
        if let Some(part) = part.filter(|part| *part != name && !address.contains(part)) {
            address.push(part);
        }
    }
    Some(FoundPlace {
        point: Point {
            lat: found["lat"].as_f64()?,
            lng: found["lon"].as_f64()?,
        },
        name,
        address: (!address.is_empty()).then(|| address.join(", ")),
        area: suburb.or(town),
    })
}

#[derive(Deserialize)]
struct Road {
    distance: f64,
    time: f64,
    legs: Vec<RoadLeg>,
    /// One line for each leg.
    geometry: Vec<Vec<Position>>,
}

#[derive(Deserialize, PartialEq, Clone, Copy)]
struct Position {
    lat: f64,
    lon: f64,
}

#[derive(Deserialize)]
struct RoadLeg {
    distance: f64,
    time: f64,
    #[serde(default)]
    steps: Vec<Step>,
}

#[derive(Deserialize)]
struct Step {
    from_index: usize,
    distance: f64,
    time: f64,
    instruction: Instruction,
}

#[derive(Deserialize)]
struct Instruction {
    text: String,
    #[serde(rename = "type", default)]
    kind: String,
    #[serde(default)]
    streets: Vec<String>,
    roundabout_exit: Option<u8>,
}

impl Road {
    /// Joins the legs into one line.
    fn into_route(self) -> Route {
        let mut points: Vec<Position> = vec![];
        let mut legs = vec![];
        let mut turns = vec![];
        for (leg, part) in self.legs.into_iter().zip(self.geometry) {
            // A leg starts where the one before ended, so that point is there already.
            let is_joined = points.last().is_some_and(|last| part.first() == Some(last));
            let first = points.len() - usize::from(is_joined);
            points.extend(part.into_iter().skip(usize::from(is_joined)));
            turns.extend(leg.steps.into_iter().map(|step| Turn {
                at: first + step.from_index,
                kind: turn_kind(&step.instruction.kind),
                text: step.instruction.text,
                road: step.instruction.streets.into_iter().next(),
                exit: step.instruction.roundabout_exit,
                meters: whole(step.distance),
                seconds: whole(step.time),
            }));
            legs.push(Leg {
                meters: whole(leg.distance),
                seconds: whole(leg.time),
                ends_at: points.len().saturating_sub(1),
            });
        }
        let points: Vec<_> = points
            .into_iter()
            .map(|position| Point {
                lat: position.lat,
                lng: position.lon,
            })
            .collect();
        Route {
            meters: whole(self.distance),
            seconds: whole(self.time),
            line: line::encode(&points),
            legs,
            turns,
        }
    }
}

fn whole(number: f64) -> u32 {
    number.round() as u32
}

/// An arrow straight ahead is the safest for something we don't know.
fn turn_kind(name: &str) -> TurnKind {
    match name {
        "StartAt" | "StartAtRight" | "StartAtLeft" => TurnKind::Start,
        "SlightRight" => TurnKind::SlightRight,
        "Right" => TurnKind::Right,
        "SharpRight" => TurnKind::SharpRight,
        "SlightLeft" => TurnKind::SlightLeft,
        "Left" => TurnKind::Left,
        "SharpLeft" => TurnKind::SharpLeft,
        "TurnAroundRight" | "TurnAroundLeft" => TurnKind::TurnAround,
        "StayRight" => TurnKind::KeepRight,
        "StayLeft" => TurnKind::KeepLeft,
        "ExitRight" => TurnKind::ExitRight,
        "ExitLeft" => TurnKind::ExitLeft,
        "Merge" | "MergeRight" | "MergeLeft" => TurnKind::Merge,
        "Roundabout" => TurnKind::Roundabout,
        "FerryEnter" | "FerryExit" => TurnKind::Ferry,
        "DestinationReached" | "DestinationReachedRight" | "DestinationReachedLeft" => {
            TurnKind::Arrive
        }
        _ => TurnKind::Straight,
    }
}
