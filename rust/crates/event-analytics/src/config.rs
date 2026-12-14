//! Configuration (defaults + env, see `event_core::config`).

use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(default)]
pub struct AnalyticsConfig {
    /// HTTP API (stats JSON, SSE, health, metrics). Env: `HTTP_ADDR`.
    pub http_addr: String,
    /// gRPC ingest endpoint for the gateway. Env: `GRPC_ADDR`.
    pub grpc_addr: String,
    /// Comma-separated list of origins allowed to call the API from a browser
    /// (the Dioxus dashboard). Env: `CORS_ALLOWED_ORIGINS`. `*` = any.
    pub cors_allowed_origins: String,
    /// How often the actor publishes a fresh snapshot. Env: `SNAPSHOT_INTERVAL_MS`.
    pub snapshot_interval_ms: u64,
    /// Size of the "latest events" list. Env: `LATEST_EVENTS`.
    pub latest_events: usize,
    /// Length of the sign-ups-per-minute series. Env: `SIGNUP_MINUTES`.
    pub signup_minutes: usize,
}

impl Default for AnalyticsConfig {
    fn default() -> Self {
        Self {
            http_addr: "0.0.0.0:8084".into(),
            grpc_addr: "0.0.0.0:50051".into(),
            cors_allowed_origins: "http://localhost:8085,http://127.0.0.1:8085".into(),
            snapshot_interval_ms: 1000,
            latest_events: 20,
            signup_minutes: 30,
        }
    }
}

impl AnalyticsConfig {
    /// For tests: ephemeral ports (port 0 = "OS, pick a free one") and fast snapshots.
    pub fn for_tests() -> Self {
        Self {
            http_addr: "127.0.0.1:0".into(),
            grpc_addr: "127.0.0.1:0".into(),
            cors_allowed_origins: "*".into(),
            snapshot_interval_ms: 20,
            ..Self::default()
        }
    }
}
