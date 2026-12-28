//! Stops one account from flooding the server.

use std::collections::HashMap;
use std::sync::{Arc, Mutex};
use uuid::Uuid;

/// Far more than the app ever needs, even with bad signal and many retries.
/// Locations don't count, because they go through the live map's open connection.
pub const MAX_REQUESTS_PER_MINUTE: u32 = 300;

/// Counts requests per rider. The clean-up job sets it back to zero every minute.
#[derive(Clone, Default)]
pub struct RequestLimits {
    counts: Arc<Mutex<HashMap<Uuid, u32>>>,
}

impl RequestLimits {
    /// Counts one request and returns whether it is allowed.
    pub fn allow(&self, user_id: Uuid) -> bool {
        let mut counts = self.counts.lock().unwrap();
        let count = counts.entry(user_id).or_default();
        *count = count.saturating_add(1);
        *count <= MAX_REQUESTS_PER_MINUTE
    }

    pub fn reset(&self) {
        // A new map also gives back the memory after a busy minute.
        *self.counts.lock().unwrap() = HashMap::new();
    }
}
