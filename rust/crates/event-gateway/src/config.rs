//! Gateway configuration: defaults for local dev, overridable by env vars
//! with the same names (upper-cased) as the fields.

use std::time::Duration;

use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(default)]
pub struct GatewayConfig {
    /// `HTTP_ADDR`: where browsers connect (WS, SSE) and Prometheus scrapes.
    pub http_addr: String,
    /// `HTTP_WORKERS`: actix worker threads (0 = one per CPU core).
    pub http_workers: usize,

    /// `KAFKA_ENABLED`: tests that don't need a broker turn this off.
    pub kafka_enabled: bool,
    /// `KAFKA_BOOTSTRAP_SERVERS`: same variable the Spring services use.
    pub kafka_bootstrap_servers: String,
    pub kafka_topic: String,
    pub kafka_group_id: String,
    /// `latest`: a live gateway shows what happens from now on; it doesn't
    /// replay history on first start (committed offsets still win later).
    pub kafka_auto_offset_reset: String,
    /// Where poison pills go (empty string = just log and skip).
    pub kafka_dlt_topic: String,

    /// `JWT_SECRET`: shared HMAC secret with the backend.
    pub jwt_secret: String,
    /// `CORS_ALLOWED_ORIGINS` for the SSE endpoint (`*` = any). Safe because
    /// auth is a bearer token, not a cookie.
    pub cors_allowed_origins: String,

    /// `ANALYTICS_GRPC_URL`: e.g. `http://event-analytics:50051`. Empty = no push.
    pub analytics_grpc_url: String,

    /// Max concurrent WS + SSE clients (load shedding beyond this: 503).
    pub max_clients: usize,
    /// Per-subscriber buffer of the broadcast channel (frames).
    pub broadcast_capacity: usize,
    /// Events buffered between the Kafka consumer and the gRPC pusher.
    pub push_queue_capacity: usize,
    pub batch_max_events: usize,
    pub batch_max_wait_ms: u64,
    /// Unacked batches kept for replay after a reconnect.
    pub max_inflight_batches: usize,
    pub grpc_max_backoff_ms: u64,

    pub ws_heartbeat_secs: u64,
    pub ws_client_timeout_secs: u64,
}

impl Default for GatewayConfig {
    fn default() -> Self {
        Self {
            http_addr: "0.0.0.0:8083".into(),
            http_workers: 0,
            kafka_enabled: true,
            kafka_bootstrap_servers: "localhost:9092".into(),
            kafka_topic: event_core::CUSTOMER_EVENTS_TOPIC.into(),
            kafka_group_id: "event-gateway".into(),
            kafka_auto_offset_reset: "latest".into(),
            kafka_dlt_topic: "customer.events.gateway.DLT".into(),
            jwt_secret: event_core::auth::DEV_SECRET.into(),
            cors_allowed_origins: "*".into(),
            analytics_grpc_url: "http://localhost:50051".into(),
            max_clients: 10_000,
            broadcast_capacity: 4096,
            push_queue_capacity: 8192,
            batch_max_events: 500,
            batch_max_wait_ms: 25,
            max_inflight_batches: 32,
            grpc_max_backoff_ms: 5_000,
            ws_heartbeat_secs: 10,
            ws_client_timeout_secs: 30,
        }
    }
}

impl GatewayConfig {
    /// For tests: no Kafka, no analytics, ephemeral port, small limits.
    pub fn for_tests() -> Self {
        Self {
            http_addr: "127.0.0.1:0".into(),
            http_workers: 1,
            kafka_enabled: false,
            analytics_grpc_url: String::new(),
            max_clients: 8,
            ws_heartbeat_secs: 1,
            ws_client_timeout_secs: 3,
            ..Self::default()
        }
    }

    pub fn batch_max_wait(&self) -> Duration {
        Duration::from_millis(self.batch_max_wait_ms.max(1))
    }
}
