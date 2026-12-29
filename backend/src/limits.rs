//! Stops one account from flooding the server, and one address from guessing logins.

use crate::app::AppState;
use crate::error::ApiError;
use axum::extract::{ConnectInfo, Request, State};
use axum::http::StatusCode;
use axum::middleware::Next;
use axum::response::Response;
use std::collections::HashMap;
use std::net::{IpAddr, Ipv6Addr, SocketAddr};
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

/// Mobile networks put thousands of phones behind one address, so logins that work are never
/// counted. Only wrong ones are.
pub const MAX_FAILED_LOGINS_PER_MINUTE: u32 = 60;

/// Counts failed logins per internet address. Also set back to zero every minute.
#[derive(Clone, Default)]
pub struct LoginLimits {
    /// The header in which our hosting service tells the rider's address. Without it, the
    /// address of the connection counts. Only set it if the service really fills it in,
    /// because otherwise anyone can write a made-up address there.
    address_header: Option<Arc<str>>,
    failures: Arc<Mutex<HashMap<IpAddr, u32>>>,
}

impl LoginLimits {
    pub fn new(address_header: Option<String>) -> Self {
        Self {
            address_header: address_header.map(Into::into),
            ..Self::default()
        }
    }

    pub fn reset(&self) {
        *self.failures.lock().unwrap() = HashMap::new();
    }

    fn address(&self, request: &Request) -> Option<IpAddr> {
        let from_header = self.address_header.as_ref().and_then(|name| {
            // The service adds its own entry at the end. Earlier ones can be made up.
            let value = request.headers().get_all(&**name).iter().next_back()?;
            value.to_str().ok()?.rsplit(',').next()?.trim().parse().ok()
        });
        let connection = request.extensions().get::<ConnectInfo<SocketAddr>>();
        from_header
            .or_else(|| connection.map(|info| info.0.ip()))
            .map(network)
    }
}

/// One home gets a whole block of IPv6 addresses, so the block counts as one.
fn network(address: IpAddr) -> IpAddr {
    match address.to_canonical() {
        IpAddr::V6(address) => {
            let [a, b, c, d, ..] = address.segments();
            Ipv6Addr::new(a, b, c, d, 0, 0, 0, 0).into()
        }
        address => address,
    }
}

/// Runs around every login route.
pub async fn limit_failed_logins(
    State(state): State<AppState>,
    request: Request,
    next: Next,
) -> Result<Response, ApiError> {
    let Some(address) = state.logins.address(&request) else {
        return Ok(next.run(request).await);
    };
    let failures = state.logins.failures.lock().unwrap().get(&address).copied();
    if failures.is_some_and(|count| count >= MAX_FAILED_LOGINS_PER_MINUTE) {
        return Err(ApiError::TooManyRequests);
    }
    let response = next.run(request).await;
    if [StatusCode::UNAUTHORIZED, StatusCode::BAD_REQUEST].contains(&response.status()) {
        *state
            .logins
            .failures
            .lock()
            .unwrap()
            .entry(address)
            .or_default() += 1;
    }
    Ok(response)
}
