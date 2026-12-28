//! The customer lifecycle event, exactly as the Spring backend publishes it to
//! Kafka topic `customer.events`:
//!
//! ```json
//! {"eventId":"<uuid>","type":"CUSTOMER_REGISTERED","customerId":1,
//!  "name":"Jamila","email":"jamila@amigoscode.com","occurredAt":"2026-12-13T10:15:30Z"}
//! ```
//!
//! serde binds JSON objects **by field name**, so the order of keys doesn't
//! matter. That's important: the backend stores the outbox payload as Postgres
//! JSONB, which re-orders keys.

use chrono::{DateTime, Utc};
use serde::{Deserialize, Serialize};
use uuid::Uuid;

use crate::error::EventError;

/// What happened to the customer.
///
/// `rename_all = "SCREAMING_SNAKE_CASE"` maps `CustomerRegistered` <->
/// `"CUSTOMER_REGISTERED"` so the Rust names stay idiomatic.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum EventType {
    CustomerRegistered,
    CustomerUpdated,
    CustomerDeleted,
    /// Forward compatibility: if the backend adds `CUSTOMER_SUSPENDED` next
    /// year, old consumers deserialize it as `Unknown` instead of failing the
    /// whole record. (`#[serde(other)]` only works on a unit variant.)
    #[serde(other)]
    Unknown,
}

impl EventType {
    /// The three types we know about, handy for iterating in a fixed order.
    pub const KNOWN: [EventType; 3] = [
        EventType::CustomerRegistered,
        EventType::CustomerUpdated,
        EventType::CustomerDeleted,
    ];

    /// Index into fixed-size counter arrays (`[u64; 4]`), avoiding a HashMap
    /// on the hot path.
    pub const fn index(self) -> usize {
        match self {
            EventType::CustomerRegistered => 0,
            EventType::CustomerUpdated => 1,
            EventType::CustomerDeleted => 2,
            EventType::Unknown => 3,
        }
    }

    /// The wire name, e.g. `"CUSTOMER_REGISTERED"` (used as a metrics label).
    pub const fn as_str(self) -> &'static str {
        match self {
            EventType::CustomerRegistered => "CUSTOMER_REGISTERED",
            EventType::CustomerUpdated => "CUSTOMER_UPDATED",
            EventType::CustomerDeleted => "CUSTOMER_DELETED",
            EventType::Unknown => "UNKNOWN",
        }
    }
}

/// One customer lifecycle event (the backend's `CustomerEvent` Java record).
///
/// `rename_all = "camelCase"` turns `customer_id` into `customerId` etc.
/// Unknown JSON fields are ignored (serde's default), which is the tolerant
/// reader pattern: the producer may add fields without breaking us.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct CustomerEvent {
    pub event_id: Uuid,
    /// `type` is a keyword in Rust, hence the raw identifier `r#type`.
    pub r#type: EventType,
    /// Java `Integer`; i64 leaves head-room.
    pub customer_id: i64,
    /// Java `String`s can be null; `Option` + `default` also accepts a missing key.
    #[serde(default)]
    pub name: Option<String>,
    #[serde(default)]
    pub email: Option<String>,
    /// ISO-8601 instant. chrono parses `Z`, offsets and fractional seconds
    /// (Java's `Instant.toString()` prints up to nanoseconds).
    pub occurred_at: DateTime<Utc>,
}

impl CustomerEvent {
    /// Parse a Kafka record value. Takes `&[u8]`: no UTF-8 `String` copy
    /// needed, serde_json validates UTF-8 while it parses.
    pub fn from_json(payload: &[u8]) -> Result<Self, EventError> {
        if payload.is_empty() {
            return Err(EventError::EmptyPayload);
        }
        // `?` converts serde_json::Error into EventError via #[from]
        Ok(serde_json::from_slice(payload)?)
    }

    /// Serialize back to compact JSON (no newlines: safe inside an SSE `data:` line).
    pub fn to_json(&self) -> String {
        // Serializing a struct of plain fields can't fail.
        serde_json::to_string(self).expect("CustomerEvent is always serializable")
    }

    /// Convenience constructor used by tests, benches and the load generator.
    #[cfg(feature = "server")]
    pub fn new(r#type: EventType, customer_id: i64, name: &str, email: &str) -> Self {
        Self {
            event_id: Uuid::new_v4(),
            r#type,
            customer_id,
            name: Some(name.to_owned()),
            email: Some(email.to_owned()),
            occurred_at: Utc::now(),
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const BACKEND_JSON: &str = r#"{"eventId":"0b6d3c52-8d5e-4c7e-9a3f-1f0d2a6b7c11","type":"CUSTOMER_REGISTERED","customerId":1,"name":"Jamila","email":"jamila@amigoscode.com","occurredAt":"2026-12-13T10:15:30Z"}"#;

    #[test]
    fn parses_the_backend_contract() {
        let event = CustomerEvent::from_json(BACKEND_JSON.as_bytes()).unwrap();
        assert_eq!(event.r#type, EventType::CustomerRegistered);
        assert_eq!(event.customer_id, 1);
        assert_eq!(event.name.as_deref(), Some("Jamila"));
        assert_eq!(event.occurred_at.to_rfc3339(), "2026-12-13T10:15:30+00:00");
    }

    #[test]
    fn field_order_does_not_matter_jsonb_reorders_keys() {
        // This is what Postgres JSONB hands back: keys sorted by length, then bytes.
        let reordered = r#"{"name": "Jamila", "type": "CUSTOMER_REGISTERED", "email": "jamila@amigoscode.com",
            "eventId": "0b6d3c52-8d5e-4c7e-9a3f-1f0d2a6b7c11", "customerId": 1, "occurredAt": "2026-12-13T10:15:30Z"}"#;
        assert_eq!(
            CustomerEvent::from_json(reordered.as_bytes()).unwrap(),
            CustomerEvent::from_json(BACKEND_JSON.as_bytes()).unwrap()
        );
    }

    #[test]
    fn unknown_type_and_extra_fields_are_tolerated() {
        let json = r#"{"eventId":"0b6d3c52-8d5e-4c7e-9a3f-1f0d2a6b7c11","type":"CUSTOMER_SUSPENDED",
            "customerId":7,"occurredAt":"2026-12-13T10:15:30.123456789Z","tenant":"eu-1"}"#;
        let event = CustomerEvent::from_json(json.as_bytes()).unwrap();
        assert_eq!(event.r#type, EventType::Unknown);
        assert_eq!(event.name, None, "missing name becomes None");
        // nanosecond precision from Java's Instant survives
        assert_eq!(event.occurred_at.timestamp_subsec_nanos(), 123_456_789);
    }

    #[test]
    fn json_round_trip_is_lossless() {
        let event = CustomerEvent::from_json(BACKEND_JSON.as_bytes()).unwrap();
        let json = event.to_json();
        assert!(
            json.contains(r#""customerId":1"#),
            "camelCase on the way out too: {json}"
        );
        assert!(json.contains(r#""type":"CUSTOMER_REGISTERED""#));
        assert_eq!(CustomerEvent::from_json(json.as_bytes()).unwrap(), event);
    }

    #[test]
    fn poison_pills_are_errors_not_panics() {
        assert!(matches!(
            CustomerEvent::from_json(b""),
            Err(EventError::EmptyPayload)
        ));
        assert!(matches!(
            CustomerEvent::from_json(b"not json at all"),
            Err(EventError::InvalidJson(_))
        ));
        // valid JSON, wrong shape: a missing required field is also a poison pill
        let missing_id =
            br#"{"type":"CUSTOMER_UPDATED","customerId":1,"occurredAt":"2026-12-13T10:15:30Z"}"#;
        let err = CustomerEvent::from_json(missing_id).unwrap_err();
        assert!(err.to_string().contains("eventId"), "{err}");
    }

    #[test]
    fn type_index_is_dense() {
        let idx: Vec<_> = EventType::KNOWN.iter().map(|t| t.index()).collect();
        assert_eq!(idx, [0, 1, 2]);
        assert_eq!(EventType::Unknown.index(), 3);
    }
}

#[cfg(test)]
mod proptests {
    use super::*;
    use proptest::prelude::*;

    fn any_type() -> impl Strategy<Value = EventType> {
        prop_oneof![
            Just(EventType::CustomerRegistered),
            Just(EventType::CustomerUpdated),
            Just(EventType::CustomerDeleted),
        ]
    }

    proptest! {
        /// For ANY event we can build, JSON encode -> decode gives it back.
        #[test]
        fn serde_round_trip(
            id in any::<u128>(),
            r#type in any_type(),
            customer_id in any::<i64>(),
            name in proptest::option::of("\\PC{0,40}"),
            email in proptest::option::of("[a-z]{1,10}@[a-z]{1,10}\\.com"),
            secs in 0i64..4_102_444_800, // up to year 2100
            micros in 0u32..1_000_000,
        ) {
            let event = CustomerEvent {
                event_id: Uuid::from_u128(id),
                r#type,
                customer_id,
                name,
                email,
                occurred_at: DateTime::from_timestamp(secs, micros * 1000).unwrap(),
            };
            let back = CustomerEvent::from_json(event.to_json().as_bytes()).unwrap();
            prop_assert_eq!(back, event);
        }
    }
}
