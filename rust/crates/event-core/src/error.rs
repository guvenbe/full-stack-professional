//! Error types for library code, built with `thiserror`.
//!
//! `#[derive(thiserror::Error)]` writes the boilerplate `Display` and
//! `std::error::Error` impls for us; `#[from]` generates `From` conversions so
//! `?` can convert a `serde_json::Error` into an `EventError` automatically.

use thiserror::Error;

/// Anything that can go wrong turning bytes into a [`crate::CustomerEvent`].
#[derive(Debug, Error)]
pub enum EventError {
    /// The Kafka record had no value at all (a tombstone).
    #[error("record has no payload (tombstone?)")]
    EmptyPayload,

    /// Not JSON, or JSON that doesn't match the contract (missing field, bad
    /// uuid, bad timestamp...). We keep the serde error as the `source()`.
    #[error("payload is not a valid CustomerEvent: {0}")]
    InvalidJson(#[from] serde_json::Error),

    /// A protobuf message that can't be turned back into a domain event.
    #[error("invalid protobuf event: {0}")]
    InvalidProto(String),
}
