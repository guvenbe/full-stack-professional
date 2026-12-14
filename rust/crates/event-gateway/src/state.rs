//! Shared application state handed to every actix worker.

use std::sync::{
    Arc,
    atomic::{AtomicU64, Ordering},
};

use event_core::auth::JwtValidator;
use tokio::sync::Semaphore;
use tokio_util::sync::CancellationToken;

use crate::{config::GatewayConfig, hub::Hub};

/// actix wraps this in `web::Data` (an `Arc`), so each field is shared, not copied.
#[derive(Debug)]
pub struct AppState {
    pub hub: Hub,
    pub jwt: Arc<JwtValidator>,
    /// One permit per connected WS/SSE client.
    pub clients: Arc<Semaphore>,
    pub cancel: CancellationToken,
    pub config: Arc<GatewayConfig>,
    pub stats: Arc<ConsumerStats>,
}

/// Lock-free counters the Kafka consumer updates and `/health` reads.
/// `Relaxed` ordering is enough: they're independent statistics, nothing
/// else is synchronized through them.
#[derive(Debug, Default)]
pub struct ConsumerStats {
    pub consumed: AtomicU64,
    pub poison_pills: AtomicU64,
    pub last_event_unix_ms: AtomicU64,
}

impl ConsumerStats {
    pub fn record_event(&self, unix_ms: u64) {
        self.consumed.fetch_add(1, Ordering::Relaxed);
        self.last_event_unix_ms.store(unix_ms, Ordering::Relaxed);
    }
}

/// RAII gauge: +1 on creation, -1 on drop.
#[derive(Debug)]
pub struct GaugeGuard(&'static str);

impl GaugeGuard {
    pub fn new(name: &'static str) -> Self {
        metrics::gauge!(name).increment(1.0);
        Self(name)
    }
}

impl Drop for GaugeGuard {
    fn drop(&mut self) {
        metrics::gauge!(self.0).decrement(1.0);
    }
}
