//! # event-core
//!
//! The shared vocabulary of the Rust pipeline:
//!
//! | module      | what                                                     | WASM? |
//! |-------------|----------------------------------------------------------|-------|
//! | [`event`]   | `CustomerEvent`, the Kafka JSON contract (serde)         | yes   |
//! | [`stats`]   | `StatsSnapshot`, the analytics JSON the dashboard reads  | yes   |
//! | [`error`]   | `thiserror` error enums for library code                 | yes   |
//! | `proto`     | conversions domain <-> protobuf                          | no    |
//! | `auth`      | HS256 JWT validation compatible with the Spring backend  | no    |
//! | `config`    | figment: defaults + environment variables                | no    |
//! | `telemetry` | tracing + JSON logs + optional OTLP export               | no    |
//! | `prometheus`| one global Prometheus recorder (`LazyLock`)              | no    |
//! | `shutdown`  | Ctrl-C / SIGTERM future                                  | no    |
//! | `testing`   | tiny async test helpers (`eventually`)                   | no    |
//!
//! Library crates use **`thiserror`**: callers get a precise enum they can
//! `match` on. Binaries use **`anyhow`**: they just want to bubble errors up
//! with context and print a nice chain. Rule of thumb: libraries *define*
//! errors, applications *report* them.

pub mod error;
pub mod event;
pub mod stats;

#[cfg(feature = "server")]
pub mod auth;
#[cfg(feature = "server")]
pub mod config;
#[cfg(feature = "server")]
pub mod prometheus;
#[cfg(feature = "server")]
pub mod proto;
#[cfg(feature = "server")]
pub mod shutdown;
#[cfg(feature = "server")]
pub mod telemetry;
#[cfg(feature = "server")]
pub mod testing;

pub use error::EventError;
pub use event::{CustomerEvent, EventType};
pub use stats::StatsSnapshot;

/// The Kafka topic the Spring backend's outbox relay publishes to.
pub const CUSTOMER_EVENTS_TOPIC: &str = "customer.events";
