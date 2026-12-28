//! The live map. While a ride is live, each phone keeps one connection (a WebSocket) open.
//! - this file: remembers the latest locations and passes news to everyone in a ride
//! - `socket`: the conversation with one phone
//! - `signals`: fuel, stop and help
//!
//! Locations are only ever kept here, in memory. They are gone when the ride ends or the
//! server restarts. It also means that all phones must be connected to the same server.

pub mod signals;
pub mod socket;
#[cfg(test)]
mod tests;

use axum::extract::ws::Utf8Bytes;
use chrono::{DateTime, Utc};
use serde::Serialize;
use signals::Signal;
use std::collections::{HashMap, HashSet};
use std::sync::{Arc, Mutex};
use std::time::Duration;
use tokio::sync::broadcast;
use uuid::Uuid;

/// Locations are collected for this long and sent together. With 50 riders that is
/// 1 message a second to each phone instead of about 17.
const BATCH_TIME: Duration = Duration::from_secs(1);

/// How many events a slow phone may fall behind before it gets a fresh snapshot instead.
const MAX_WAITING_EVENTS: usize = 64;

#[derive(Clone, Serialize)]
struct Location {
    user_id: Uuid,
    lat: f64,
    lng: f64,
    /// Direction in degrees, where 0 is north. Empty when standing still.
    heading: Option<u16>,
    /// When the server got it, so the apps can show how old a location is.
    received_at: DateTime<Utc>,
}

/// What the server sends to phones.
#[derive(Serialize)]
#[serde(tag = "type", rename_all = "snake_case")]
enum Message<'a> {
    /// Every known location. Sent first, and again if the phone fell behind.
    Snapshot {
        locations: Vec<Location>,
    },
    /// Only the locations that changed.
    Locations {
        locations: Vec<Location>,
    },
    Signal {
        signal: &'a Signal,
    },
    /// Someone joined, left or got a role, or the regroup point changed. The app should
    /// load the ride again.
    MembersChanged,
    /// The next three are followed by the end of the connection.
    RideEnded,
    Removed,
    Replaced,
}

impl Message<'_> {
    fn to_text(&self) -> Utf8Bytes {
        serde_json::to_string(self)
            .expect("messages can always be written as JSON")
            .into()
    }
}

/// News inside the server, for every connection of a ride.
#[derive(Clone)]
enum Event {
    /// Already written as JSON, so that happens once and not once per phone.
    Send(Utf8Bytes),
    Ended,
    Removed {
        user_id: Uuid,
    },
    /// This phone connected again, so its older connection should close.
    Replaced {
        session_id: Uuid,
        by: Uuid,
    },
}

/// All live rides that have, or had, a phone connected.
#[derive(Clone, Default)]
pub struct Live {
    rides: Arc<Mutex<HashMap<Uuid, Arc<LiveRide>>>>,
}

struct LiveRide {
    events: broadcast::Sender<Event>,
    locations: Mutex<Locations>,
}

#[derive(Default)]
struct Locations {
    latest: HashMap<Uuid, Location>,
    /// Riders whose location still has to be sent.
    changed: HashSet<Uuid>,
    batch_planned: bool,
}

impl Live {
    fn ride(&self, ride_id: Uuid) -> (Arc<LiveRide>, broadcast::Receiver<Event>) {
        let mut rides = self.rides.lock().unwrap();
        let ride = rides.entry(ride_id).or_default().clone();
        let events = ride.events.subscribe();
        (ride, events)
    }

    fn find(&self, ride_id: Uuid) -> Option<Arc<LiveRide>> {
        self.rides.lock().unwrap().get(&ride_id).cloned()
    }

    #[cfg(test)]
    pub fn count(&self) -> usize {
        self.rides.lock().unwrap().len()
    }

    /// Forgets all locations of the ride and closes its connections.
    pub fn end(&self, ride_id: Uuid) {
        let ride = self.rides.lock().unwrap().remove(&ride_id);
        if let Some(ride) = ride {
            ride.tell(Event::Ended);
        }
    }

    /// Someone is no longer in the ride: they must not see the group, nor the group them.
    pub fn remove(&self, ride_id: Uuid, user_id: Uuid) {
        if let Some(ride) = self.find(ride_id) {
            ride.forget(user_id);
            ride.tell(Event::Removed { user_id });
            ride.send(&Message::MembersChanged);
        }
    }

    pub fn members_changed(&self, ride_id: Uuid) {
        if let Some(ride) = self.find(ride_id) {
            ride.send(&Message::MembersChanged);
        }
    }

    fn signal(&self, ride_id: Uuid, signal: &Signal) {
        if let Some(ride) = self.find(ride_id) {
            ride.send(&Message::Signal { signal });
        }
    }

    /// Drops rides that nobody is connected to and that have nothing to remember.
    pub fn tidy(&self) {
        self.rides.lock().unwrap().retain(|_, ride| {
            ride.events.receiver_count() > 0 || !ride.locations.lock().unwrap().latest.is_empty()
        });
    }
}

impl Default for LiveRide {
    fn default() -> Self {
        Self {
            events: broadcast::Sender::new(MAX_WAITING_EVENTS),
            locations: Mutex::default(),
        }
    }
}

impl LiveRide {
    fn tell(&self, event: Event) {
        // This only fails when nobody is connected, and then nobody needs to know.
        let _ = self.events.send(event);
    }

    fn send(&self, message: &Message) {
        self.tell(Event::Send(message.to_text()));
    }

    fn snapshot(&self) -> Utf8Bytes {
        let locations = self.locations.lock().unwrap();
        let locations = locations.latest.values().cloned().collect();
        Message::Snapshot { locations }.to_text()
    }

    /// Saves a location. The first change plans a batch, and later ones join it, so a ride
    /// where nobody moves costs nothing.
    fn update(self: &Arc<Self>, location: Location) {
        let mut locations = self.locations.lock().unwrap();
        locations.changed.insert(location.user_id);
        locations.latest.insert(location.user_id, location);
        if !locations.batch_planned {
            locations.batch_planned = true;
            let ride = self.clone();
            tokio::spawn(async move {
                tokio::time::sleep(BATCH_TIME).await;
                ride.send_batch();
            });
        }
    }

    fn send_batch(&self) {
        let mut locations = self.locations.lock().unwrap();
        locations.batch_planned = false;
        let changed = std::mem::take(&mut locations.changed);
        let locations: Vec<_> = changed
            .iter()
            .filter_map(|user_id| locations.latest.get(user_id).cloned())
            .collect();
        if !locations.is_empty() {
            self.send(&Message::Locations { locations });
        }
    }

    fn forget(&self, user_id: Uuid) {
        self.locations.lock().unwrap().latest.remove(&user_id);
    }
}
