use super::voice::{Channel, Content, MAX_SOUND_BYTES, Voice};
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
const _: () = assert!(MAX_SOUND_BYTES <= MAX_MESSAGE_BYTES);

/// Stops a phone from asking for a turn over and over.
const MIN_TIME_BETWEEN_TURNS: Duration = Duration::from_millis(200);

/// What phones send, apart from sound. Signals are normal requests, which the app can repeat
/// until they arrive.
#[derive(Deserialize)]
#[serde(tag = "type", rename_all = "snake_case")]
enum FromPhone {
    Location {
        lat: f64,
        lng: f64,
        heading: Option<u16>,
    },
    /// Turns the walkie-talkie on or off. While it is off, no sound is sent to this phone.
    Listen {
        on: bool,
    },
    Talk {
        channel: Channel,
    },
    TalkEnd,
}

struct Connection {
    id: Uuid,
    user_id: Uuid,
    ride_id: Uuid,
    ride: Arc<LiveRide>,
    events: Receiver<Event>,
    voices: Receiver<Voice>,
    is_listening: bool,
    is_talking: bool,
    in_closed_channel: bool,
    last_location: Option<Instant>,
    last_turn: Option<Instant>,
}

/// However the connection ends, the turn is free again.
impl Drop for Connection {
    fn drop(&mut self) {
        self.ride.stop_talking(self.id);
    }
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
    let mut connection = Connection::open(&state.live, ride_id, &user);
    let (status, in_closed_channel) = check_channels(&state, ride_id, user.user_id).await?;
    if status != "live" {
        return Err(ApiError::WrongRideState);
    }
    connection.in_closed_channel = in_closed_channel;

    Ok(upgrade
        .max_message_size(MAX_MESSAGE_BYTES)
        .on_upgrade(move |socket| connection.run(state, socket, user.session_id)))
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

/// The ride's status, and whether this rider is in the closed channel.
async fn check_channels(
    state: &AppState,
    ride_id: Uuid,
    user_id: Uuid,
) -> Result<(String, bool), ApiError> {
    sqlx::query_as(
        "SELECT r.status, m.role = 'host' OR m.in_closed_channel
         FROM rides r JOIN ride_members m ON m.ride_id = r.id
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
            ride_id,
            voices: ride.voices.subscribe(),
            ride,
            events,
            is_listening: false,
            is_talking: false,
            in_closed_channel: false,
            last_location: None,
            last_turn: None,
        }
    }

    async fn run(mut self, state: AppState, mut socket: WebSocket, session_id: Uuid) {
        self.ride.tell(Event::Replaced {
            session_id,
            by: self.id,
        });
        if !send(&mut socket, self.ride.snapshot()).await {
            return;
        }

        let mut pings = interval(PING_EVERY);
        let mut last_heard = Instant::now();
        loop {
            // Waits for whichever happens first. When several are ready, voice comes last.
            let keep_going = tokio::select! {
                biased;
                event = self.events.recv() => {
                    self.pass_on(event, &state, &mut socket, session_id).await
                }
                frame = timeout_at(last_heard + GIVE_UP_AFTER, socket.recv()) => {
                    last_heard = Instant::now();
                    match frame {
                        Ok(Some(Ok(Frame::Text(text)))) => {
                            self.answer(&text, &mut socket).await
                        }
                        Ok(Some(Ok(Frame::Binary(sound)))) => {
                            let had_turn = self.is_talking;
                            self.is_talking = had_turn && self.ride.pass_sound(self.id, &sound);
                            // The phone is told once that its turn is over.
                            !had_turn
                                || self.is_talking
                                || send(&mut socket, Message::TalkOver.to_text()).await
                        }
                        Ok(Some(Ok(Frame::Close(_)))) => false,
                        Ok(Some(Ok(_))) => true,
                        // An error, the end, or silence for too long.
                        _ => false,
                    }
                }
                _ = pings.tick() => {
                    let ping = socket.send(Frame::Ping(Default::default()));
                    matches!(timeout(SEND_TIMEOUT, ping).await, Ok(Ok(())))
                }
                voice = self.voices.recv() => self.pass_voice(voice, &mut socket).await,
            };
            if !keep_going {
                break;
            }
        }
    }

    /// Returns whether the connection should stay open.
    async fn pass_on(
        &mut self,
        event: Result<Event, RecvError>,
        state: &AppState,
        socket: &mut WebSocket,
        session_id: Uuid,
    ) -> bool {
        let goodbye = match event {
            Ok(Event::Send(text)) => return send(socket, text).await,
            Ok(Event::ClosedChannel { user_id, is_in }) => {
                if user_id == self.user_id {
                    self.in_closed_channel = is_in;
                    if !is_in {
                        self.ride.stop_talking(self.id);
                    }
                }
                return true;
            }
            // This phone was too slow and missed something, perhaps that it was removed.
            Err(RecvError::Lagged(_)) => {
                match check_channels(state, self.ride_id, self.user_id).await {
                    Ok((status, is_in)) if status == "live" => self.in_closed_channel = is_in,
                    // The app connects again, and then hears what is wrong.
                    _ => return false,
                }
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

    /// Returns whether the connection should stay open.
    async fn pass_voice(&self, voice: Result<Voice, RecvError>, socket: &mut WebSocket) -> bool {
        let voice = match voice {
            Ok(voice) => voice,
            // Too slow. What was missed is not worth hearing any more.
            Err(RecvError::Lagged(_)) => return true,
            Err(RecvError::Closed) => return false,
        };
        if voice.from == self.id
            || !self.is_listening
            || (voice.channel == Channel::Closed && !self.in_closed_channel)
        {
            return true;
        }
        let frame = match voice.content {
            Content::News(text) => Frame::Text(text),
            Content::Sound(sound) => Frame::Binary(sound),
        };
        matches!(timeout(SEND_TIMEOUT, socket.send(frame)).await, Ok(Ok(())))
    }

    /// Messages we don't understand are ignored, so a newer app still works.
    async fn answer(&mut self, text: &str, socket: &mut WebSocket) -> bool {
        let now = Instant::now();
        let is_soon = |last: Option<Instant>, wait| last.is_some_and(|time| now - time < wait);
        match serde_json::from_str(text) {
            Ok(FromPhone::Location { lat, lng, heading }) => {
                if !is_soon(self.last_location, MIN_TIME_BETWEEN_LOCATIONS)
                    && self.save_location(lat, lng, heading)
                {
                    self.last_location = Some(now);
                }
            }
            Ok(FromPhone::Listen { on }) => {
                self.is_listening = on;
                if !on {
                    self.ride.stop_talking(self.id);
                }
            }
            Ok(FromPhone::Talk { channel }) => {
                if is_soon(self.last_turn, MIN_TIME_BETWEEN_TURNS) {
                    return true;
                }
                self.last_turn = Some(now);
                let reply = if channel == Channel::Closed && !self.in_closed_channel {
                    Message::TalkRefused { channel, by: None }
                } else {
                    match self.ride.start_talking(channel, self.id, self.user_id) {
                        Ok(()) => Message::TalkAllowed { channel },
                        Err(by) => Message::TalkRefused {
                            channel,
                            by: Some(by),
                        },
                    }
                };
                self.is_talking = matches!(reply, Message::TalkAllowed { .. });
                return send(socket, reply.to_text()).await;
            }
            Ok(FromPhone::TalkEnd) => {
                self.is_talking = false;
                self.ride.stop_talking(self.id);
            }
            Err(_) => {}
        }
        true
    }

    fn save_location(&self, lat: f64, lng: f64, heading: Option<u16>) -> bool {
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
