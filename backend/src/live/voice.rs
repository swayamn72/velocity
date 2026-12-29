//! The walkie-talkie. Phones send small pieces of sound over the live connection, and the
//! server passes them on. It never looks inside them and never keeps them.
//!
//! One rider at a time has the turn in a channel. The turn ends when they let go of the
//! button, when their connection goes quiet, or after a minute.

use super::{LiveRide, Message};
use axum::body::Bytes;
use axum::extract::ws::Utf8Bytes;
use serde::{Deserialize, Serialize};
use std::time::Duration;
use tokio::time::Instant;
use uuid::Uuid;

/// A tenth of a second of speech is about 300 bytes.
pub const MAX_SOUND_BYTES: usize = 800;
/// How many pieces a slow phone may fall behind. Older sound is skipped, because nobody wants
/// to hear what was said long ago.
pub const MAX_WAITING_SOUNDS: usize = 32;
const LONGEST_TURN: Duration = Duration::from_secs(60);
/// Without sound for this long, someone else may talk.
const QUIET_AFTER: Duration = Duration::from_secs(3);
/// Phones send 10 pieces a second, but after bad signal several arrive at once.
const SOUNDS_PER_SECOND: f64 = 15.0;
const EXTRA_SOUNDS: f64 = 40.0;

#[derive(Clone, Copy, PartialEq, Eq, Debug, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum Channel {
    /// Everyone in the ride.
    Group,
    /// The host, and the riders the host chose.
    Closed,
}

/// Who has the turn in one channel.
pub struct Turn {
    /// A rider may have two phones, so this is the connection and not the rider.
    connection: Uuid,
    user_id: Uuid,
    since: Instant,
    last_sound: Instant,
    sounds: f64,
}

impl Turn {
    fn is_over(&self) -> bool {
        self.last_sound.elapsed() > QUIET_AFTER || self.since.elapsed() > LONGEST_TURN
    }
}

#[derive(Default)]
pub struct Turns {
    group: Option<Turn>,
    closed: Option<Turn>,
}

impl Turns {
    fn of(&mut self, channel: Channel) -> &mut Option<Turn> {
        match channel {
            Channel::Group => &mut self.group,
            Channel::Closed => &mut self.closed,
        }
    }
}

/// Something for the phones that have their walkie-talkie on.
#[derive(Clone)]
pub struct Voice {
    pub channel: Channel,
    /// The connection it came from, which doesn't need to hear itself.
    pub from: Uuid,
    pub content: Content,
}

#[derive(Clone)]
pub enum Content {
    News(Utf8Bytes),
    Sound(Bytes),
}

impl LiveRide {
    /// Gives the turn to this connection, or returns the rider who has it.
    pub fn start_talking(
        &self,
        channel: Channel,
        connection: Uuid,
        user_id: Uuid,
    ) -> Result<(), Uuid> {
        // Everything about turns is sent while this is locked, so it arrives in the right order.
        let mut turns = self.turns.lock().unwrap();
        // One rider talks in one channel at a time.
        for other in [Channel::Group, Channel::Closed] {
            self.end_turn(&mut turns, other, connection);
        }
        let turn = turns.of(channel);
        if let Some(turn) = turn.as_ref().filter(|turn| !turn.is_over()) {
            return Err(turn.user_id);
        }
        let now = Instant::now();
        *turn = Some(Turn {
            connection,
            user_id,
            since: now,
            last_sound: now,
            sounds: 0.0,
        });
        self.say(channel, connection, &Message::Talking { channel, user_id });
        Ok(())
    }

    pub fn stop_talking(&self, connection: Uuid) {
        let mut turns = self.turns.lock().unwrap();
        for channel in [Channel::Group, Channel::Closed] {
            self.end_turn(&mut turns, channel, connection);
        }
    }

    /// Passes a piece of sound on, if this connection has the turn. Returns false when the
    /// turn is over, so the phone can be told.
    pub fn pass_sound(&self, connection: Uuid, sound: &[u8]) -> bool {
        let mut turns = self.turns.lock().unwrap();
        for channel in [Channel::Group, Channel::Closed] {
            let Some(turn) = turns
                .of(channel)
                .as_mut()
                .filter(|turn| turn.connection == connection)
            else {
                continue;
            };
            if turn.since.elapsed() > LONGEST_TURN {
                self.end_turn(&mut turns, channel, connection);
                return false;
            }
            let allowed = turn.since.elapsed().as_secs_f64() * SOUNDS_PER_SECOND + EXTRA_SOUNDS;
            if sound.is_empty() || sound.len() > MAX_SOUND_BYTES || turn.sounds >= allowed {
                return true;
            }
            turn.sounds += 1.0;
            turn.last_sound = Instant::now();
            // Which channel, who is talking, and then the sound as it came.
            let mut packet = Vec::with_capacity(17 + sound.len());
            packet.push(channel as u8);
            packet.extend_from_slice(turn.user_id.as_bytes());
            packet.extend_from_slice(sound);
            let _ = self.voices.send(Voice {
                channel,
                from: connection,
                content: Content::Sound(packet.into()),
            });
            return true;
        }
        false
    }

    fn end_turn(&self, turns: &mut Turns, channel: Channel, connection: Uuid) {
        let turn = turns.of(channel);
        if let Some(old) = turn.take_if(|turn| turn.connection == connection) {
            let user_id = old.user_id;
            self.say(
                channel,
                connection,
                &Message::TalkEnded { channel, user_id },
            );
        }
    }

    fn say(&self, channel: Channel, from: Uuid, message: &Message) {
        let content = Content::News(message.to_text());
        // This only fails when nobody is connected.
        let _ = self.voices.send(Voice {
            channel,
            from,
            content,
        });
    }
}
