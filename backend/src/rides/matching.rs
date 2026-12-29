use crate::error::ApiError;
use serde::Deserialize;

/// How a ride is ridden. It is about breaks, because Velocity never rewards speed.
#[derive(Deserialize, Clone, Copy, Default)]
#[serde(rename_all = "snake_case")]
pub enum Pace {
    /// Many breaks
    #[default]
    Relaxed,
    /// Few breaks
    Steady,
}

/// What a ride asks for, or what a rider has.
#[derive(Deserialize, Clone, Copy, Default)]
#[serde(rename_all = "snake_case")]
pub enum Experience {
    #[default]
    Anyone,
    Some,
    Experienced,
}

impl Pace {
    pub fn as_str(self) -> &'static str {
        match self {
            Self::Relaxed => "relaxed",
            Self::Steady => "steady",
        }
    }
}

impl Experience {
    pub fn as_str(self) -> &'static str {
        match self {
            Self::Anyone => "anyone",
            Self::Some => "some",
            Self::Experienced => "experienced",
        }
    }

    /// The rides that suit a rider with this much experience.
    pub fn suits(self) -> &'static [&'static str] {
        match self {
            Self::Anyone => &["anyone"],
            Self::Some => &["anyone", "some"],
            Self::Experienced => &["anyone", "some", "experienced"],
        }
    }
}

pub fn check_engine(cc: i32) -> Result<(), ApiError> {
    if (0..=2500).contains(&cc) {
        Ok(())
    } else {
        Err(ApiError::InvalidRequest)
    }
}
