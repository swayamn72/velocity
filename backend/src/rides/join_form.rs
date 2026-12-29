//! What the host asks riders before they join. Only the host sees the answers. There are no
//! sensitive questions, and the answers are deleted 30 days after the ride.

use crate::error::ApiError;
use crate::profile::contacts::is_valid_phone;
use crate::text;
use serde::{Deserialize, Serialize};
use sqlx::PgPool;

const MAX_QUESTIONS: usize = 3;

#[derive(Serialize, Deserialize, Default)]
#[serde(default)]
pub struct JoinForm {
    phone: bool,
    /// The rider confirms that they have a valid licence. Its number is never asked.
    licence: bool,
    /// The host's own questions.
    questions: Vec<String>,
}

/// What a rider sends, and what the host sees.
#[derive(Serialize, Deserialize, Default)]
#[serde(default)]
pub struct Answers {
    phone: Option<String>,
    has_licence: bool,
    questions: Vec<Answer>,
}

/// The question is kept with it, because the host may change the form later.
#[derive(Serialize, Deserialize)]
struct Answer {
    question: String,
    answer: String,
}

impl JoinForm {
    /// Returns nothing for a form that asks nothing.
    pub fn check(self) -> Result<Option<Self>, ApiError> {
        if self.questions.len() > MAX_QUESTIONS {
            return Err(ApiError::InvalidRequest);
        }
        let questions = self
            .questions
            .iter()
            .map(|question| text::clean(question, 120))
            .collect::<Result<Vec<_>, _>>()?;
        let form = Self { questions, ..self };
        let is_empty = !form.phone && !form.licence && form.questions.is_empty();
        Ok((!is_empty).then_some(form))
    }

    /// Checks that everything is answered, and keeps only what the host asked for.
    pub fn check_answers(&self, given: Answers) -> Result<Answers, ApiError> {
        let phone = match given.phone {
            Some(phone) if self.phone && is_valid_phone(&phone) => Some(phone),
            Some(_) if self.phone => return Err(ApiError::InvalidPhone),
            None if self.phone => return Err(ApiError::JoinFormChanged),
            _ => None,
        };
        // The host may have changed the questions while the rider was typing.
        let asked = self.questions.iter();
        let answered = given.questions.iter().map(|answer| &answer.question);
        if (self.licence && !given.has_licence) || !asked.eq(answered) {
            return Err(ApiError::JoinFormChanged);
        }
        let questions = given
            .questions
            .into_iter()
            .map(|Answer { question, answer }| {
                let answer = text::clean_lines(&answer, 300)?;
                Ok(Answer { question, answer })
            })
            .collect::<Result<_, ApiError>>()?;
        Ok(Answers {
            phone,
            has_licence: self.licence,
            questions,
        })
    }
}

/// Answers are only useful around the ride.
pub async fn delete_old_answers(database: &PgPool) -> sqlx::Result<()> {
    sqlx::query(
        "UPDATE ride_members m SET answers = NULL FROM rides r
         WHERE r.id = m.ride_id AND m.answers IS NOT NULL AND r.status IN ('ended', 'cancelled')
           AND COALESCE(r.ended_at, r.starts_at) < now() - interval '30 days'",
    )
    .execute(database)
    .await?;
    Ok(())
}
