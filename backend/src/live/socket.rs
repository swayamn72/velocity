use super::{Event, Live, LiveRide, Location, Message};
use crate::app::AppState;
use crate::auth::access::CurrentUser;
use crate::error::{ApiError, PathPart};
use axum::extract::State;
use axum::extract::ws::{Message as Frame, Utf8Bytes, WebSocket, WebSocketUpgrade};
use axum::response::Response;
use chrono::Utc;
use serde::Deserialize;
use std::sync::Arc;
use std::time::Duration;
use tokio::sync::broadcast::{Receiver, error::RecvError};
use tokio::time::{Instant, interval, timeout, timeout_at};
use uuid::Uuid;

/// A ping makes a healthy phone answer, even when the rider stands still.
const PING_EVERY: Duration = Duration::from_secs(30);
/// Without any sign of life for this long, the phone has lost its connection.
const GIVE_UP_AFTER: Duration = Duration::from_secs(90);
const SEND_TIMEOUT: Duration = Duration::from_secs(10);
/// The app sends every 3 seconds. Anything much faster is ignored.
const MIN_TIME_BETWEEN_LOCATIONS: Duration = Duration::from_millis(500);
const MAX_MESSAGE_BYTES: usize = 1024;

/// What phones send. There is only one kind of message, because signals are normal
/// requests, which the app can repeat until they arrive.
#[derive(Deserialize)]
#[serde(tag = "type", rename_all = "snake_case")]
enum FromPhone {
    Location {
        lat: f64,
        lng: f64,
        heading: Option<u16>,
    },
}

struct Connection {
    id: Uuid,
    user_id: Uuid,
    ride: Arc<LiveRide>,
    events: Receiver<Event>,
}

/// `GET /rides/{id}/live`: becomes a WebSocket.
pub async fn connect(
    State(state): State<AppState>,
    user: CurrentUser,
    PathPart(ride_id): PathPart<Uuid>,
    upgrade: WebSocketUpgrade,
) -> Result<Response, ApiError> {
    // Listen first and check second. If the rider is removed in between, the news about
    // it is already waiting for this connection.
    let connection = Connection::open(&state.live, ride_id, &user);
    if check_member(&state, ride_id, user.user_id).await? != "live" {
        return Err(ApiError::WrongRideState);
    }

    Ok(upgrade
        .max_message_size(MAX_MESSAGE_BYTES)
        .on_upgrade(move |socket| connection.run(socket, user.session_id)))
}

/// Returns the ride's status, or "not found" if this person is not in the ride.
pub async fn check_member(
    state: &AppState,
    ride_id: Uuid,
    user_id: Uuid,
) -> Result<String, ApiError> {
    sqlx::query_scalar(
        "SELECT r.status FROM rides r JOIN ride_members m ON m.ride_id = r.id
         WHERE r.id = $1 AND m.user_id = $2 AND m.status = 'approved'",
    )
    .bind(ride_id)
    .bind(user_id)
    .fetch_optional(&state.database)
    .await?
    .ok_or(ApiError::NotFound)
}

impl Connection {
    fn open(live: &Live, ride_id: Uuid, user: &CurrentUser) -> Self {
        let (ride, events) = live.ride(ride_id);
        Self {
            id: Uuid::new_v4(),
            user_id: user.user_id,
            ride,
            events,
        }
    }

    async fn run(mut self, mut socket: WebSocket, session_id: Uuid) {
        self.ride.tell(Event::Replaced {
            session_id,
            by: self.id,
        });
        if !send(&mut socket, self.ride.snapshot()).await {
            return;
        }

        let mut pings = interval(PING_EVERY);
        let mut last_heard = Instant::now();
        let mut last_location: Option<Instant> = None;
        loop {
            // Waits for whichever happens first.
            let keep_going = tokio::select! {
                frame = timeout_at(last_heard + GIVE_UP_AFTER, socket.recv()) => {
                    last_heard = Instant::now();
                    match frame {
                        Ok(Some(Ok(Frame::Text(text)))) => {
                            let too_soon = last_location
                                .is_some_and(|time| time.elapsed() < MIN_TIME_BETWEEN_LOCATIONS);
                            if !too_soon && self.save_location(&text) {
                                last_location = Some(last_heard);
                            }
                            true
                        }
                        Ok(Some(Ok(Frame::Close(_)))) => false,
                        Ok(Some(Ok(_))) => true,
                        // An error, the end, or silence for too long.
                        _ => false,
                    }
                }
                event = self.events.recv() => {
                    self.pass_on(event, &mut socket, session_id).await
                }
                _ = pings.tick() => {
                    let ping = socket.send(Frame::Ping(Default::default()));
                    matches!(timeout(SEND_TIMEOUT, ping).await, Ok(Ok(())))
                }
            };
            if !keep_going {
                break;
            }
        }
    }

    /// Returns whether the connection should stay open.
    async fn pass_on(
        &self,
        event: Result<Event, RecvError>,
        socket: &mut WebSocket,
        session_id: Uuid,
    ) -> bool {
        let goodbye = match event {
            Ok(Event::Send(text)) => return send(socket, text).await,
            // This phone was too slow and missed something.
            Err(RecvError::Lagged(_)) => {
                return send(socket, self.ride.snapshot()).await
                    && send(socket, Message::MembersChanged.to_text()).await;
            }
            Ok(Event::Ended) => Message::RideEnded,
            Ok(Event::Removed { user_id }) if user_id == self.user_id => {
                // A last location may have arrived after the first time it was forgotten.
                self.ride.forget(self.user_id);
                Message::Removed
            }
            Ok(Event::Replaced {
                session_id: other,
                by,
            }) if other == session_id && by != self.id => Message::Replaced,
            Ok(_) => return true,
            Err(RecvError::Closed) => return false,
        };
        if send(socket, goodbye.to_text()).await {
            let _ = timeout(SEND_TIMEOUT, socket.send(Frame::Close(None))).await;
        }
        false
    }

    /// Messages we don't understand are ignored, so a newer app still works.
    fn save_location(&self, text: &str) -> bool {
        let Ok(FromPhone::Location { lat, lng, heading }) = serde_json::from_str(text) else {
            return false;
        };
        if !(-90.0..=90.0).contains(&lat) || !(-180.0..=180.0).contains(&lng) {
            return false;
        }
        self.ride.update(Location {
            user_id: self.user_id,
            lat,
            lng,
            heading: heading.filter(|degrees| *degrees < 360),
            received_at: Utc::now(),
        });
        true
    }
}

async fn send(socket: &mut WebSocket, text: Utf8Bytes) -> bool {
    matches!(
        timeout(SEND_TIMEOUT, socket.send(Frame::Text(text))).await,
        Ok(Ok(()))
    )
}
