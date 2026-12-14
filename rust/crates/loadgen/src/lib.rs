//! # loadgen
//!
//! Proves the "hyperscale" claim with numbers: produce N events/sec for a
//! while, measure acknowledgement latency per batch and end-to-end latency
//! (Kafka -> gateway -> WebSocket) per event, report percentiles.

pub mod driver;
pub mod stats;
pub mod target;
pub mod ws_probe;
