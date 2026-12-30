use crate::error::ApiError;
use std::collections::HashMap;
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};
use tokio::sync::OnceCell;

/// Roads and shops rarely change within a day.
const KEEP_FOR: Duration = Duration::from_secs(24 * 60 * 60);

/// Remembers the latest answers in memory. If several riders ask the same thing at once, only
/// one question goes out and all of them get its answer.
pub struct Cache<T> {
    size: usize,
    answers: Mutex<HashMap<String, Answer<T>>>,
}

struct Answer<T> {
    asked_at: Instant,
    /// Empty while the answer is on its way, and after a question that failed.
    value: Arc<OnceCell<Arc<T>>>,
}

impl<T> Cache<T> {
    pub fn new(size: usize) -> Self {
        Self {
            size,
            answers: Mutex::default(),
        }
    }

    /// Runs `ask` only if the answer isn't known yet.
    pub async fn get_or_ask(
        &self,
        key: String,
        ask: impl Future<Output = Result<T, ApiError>>,
    ) -> Result<Arc<T>, ApiError> {
        let value = self.find(key);
        value
            .get_or_try_init(|| async { ask.await.map(Arc::new) })
            .await
            .cloned()
    }

    fn find(&self, key: String) -> Arc<OnceCell<Arc<T>>> {
        let mut answers = self.answers.lock().unwrap();
        if let Some(answer) = answers.get(&key)
            && answer.asked_at.elapsed() < KEEP_FOR
        {
            return answer.value.clone();
        }
        if answers.len() >= self.size {
            answers.retain(|_, answer| answer.asked_at.elapsed() < KEEP_FOR);
        }
        if answers.len() >= self.size {
            let oldest = answers.iter().min_by_key(|(_, answer)| answer.asked_at);
            if let Some(key) = oldest.map(|(key, _)| key.clone()) {
                answers.remove(&key);
            }
        }
        let value = Arc::default();
        answers.insert(
            key,
            Answer {
                asked_at: Instant::now(),
                value: Arc::clone(&value),
            },
        );
        value
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[tokio::test]
    async fn asks_once_and_forgets_the_oldest() {
        let cache = Cache::new(2);
        let ask = |key: &str, value| cache.get_or_ask(key.to_owned(), async move { Ok(value) });
        assert_eq!(*ask("a", 1).await.unwrap(), 1);
        assert_eq!(*ask("a", 2).await.unwrap(), 1);
        ask("b", 3).await.unwrap();
        ask("c", 4).await.unwrap();
        assert_eq!(*ask("a", 5).await.unwrap(), 5);
        assert_eq!(cache.answers.lock().unwrap().len(), 2);
    }

    #[tokio::test]
    async fn asks_again_after_a_problem() {
        let cache = Cache::new(2);
        let failed = cache
            .get_or_ask("a".to_owned(), async { Err(ApiError::MapsUnavailable) })
            .await;
        assert!(failed.is_err());
        let worked = cache.get_or_ask("a".to_owned(), async { Ok(1) }).await;
        assert_eq!(*worked.unwrap(), 1);
    }

    #[tokio::test]
    async fn riders_who_ask_at_once_share_one_question() {
        let cache = Cache::new(2);
        let slow = async |value| {
            tokio::time::sleep(Duration::from_millis(20)).await;
            Ok(value)
        };
        let (first, second) = tokio::join!(
            cache.get_or_ask("a".to_owned(), slow(1)),
            cache.get_or_ask("a".to_owned(), slow(2)),
        );
        assert_eq!((*first.unwrap(), *second.unwrap()), (1, 1));
    }
}
