//! Conversions between the domain [`CustomerEvent`] (Kafka JSON) and the
//! protobuf [`events_proto::CustomerEvent`] (internal gRPC).
//!
//! `From` for the infallible direction, `TryFrom` for the fallible one: the
//! standard library's conversion traits make intent obvious at call sites
//! (`proto.try_into()?` can fail, `event.into()` can't).

use chrono::DateTime;
use events_proto as pb;
use uuid::Uuid;

use crate::error::EventError;
use crate::event::{CustomerEvent, EventType};

impl From<EventType> for pb::EventType {
    fn from(t: EventType) -> Self {
        match t {
            EventType::CustomerRegistered => pb::EventType::CustomerRegistered,
            EventType::CustomerUpdated => pb::EventType::CustomerUpdated,
            EventType::CustomerDeleted => pb::EventType::CustomerDeleted,
            EventType::Unknown => pb::EventType::Unspecified,
        }
    }
}

impl From<pb::EventType> for EventType {
    fn from(t: pb::EventType) -> Self {
        match t {
            pb::EventType::CustomerRegistered => EventType::CustomerRegistered,
            pb::EventType::CustomerUpdated => EventType::CustomerUpdated,
            pb::EventType::CustomerDeleted => EventType::CustomerDeleted,
            pb::EventType::Unspecified => EventType::Unknown,
        }
    }
}

/// Borrowing conversion: the gateway keeps its `Arc<CustomerEvent>` and only
/// clones the strings it must copy into the protobuf message.
impl From<&CustomerEvent> for pb::CustomerEvent {
    fn from(e: &CustomerEvent) -> Self {
        pb::CustomerEvent {
            event_id: e.event_id.to_string(),
            r#type: pb::EventType::from(e.r#type) as i32,
            customer_id: e.customer_id,
            name: e.name.clone(),
            email: e.email.clone(),
            occurred_at_micros: e.occurred_at.timestamp_micros(),
        }
    }
}

impl TryFrom<pb::CustomerEvent> for CustomerEvent {
    type Error = EventError;

    fn try_from(p: pb::CustomerEvent) -> Result<Self, Self::Error> {
        // let-else (stable since 1.65): bind on success, bail out otherwise,
        // without the rightward drift of a nested match.
        let Ok(event_id) = Uuid::parse_str(&p.event_id) else {
            return Err(EventError::InvalidProto(format!(
                "bad event_id {:?}",
                p.event_id
            )));
        };
        let Some(occurred_at) = DateTime::from_timestamp_micros(p.occurred_at_micros) else {
            return Err(EventError::InvalidProto(format!(
                "occurred_at_micros out of range: {}",
                p.occurred_at_micros
            )));
        };
        // Unknown enum numbers (a newer producer) map to Unknown, like serde(other).
        let r#type = pb::EventType::try_from(p.r#type)
            .unwrap_or(pb::EventType::Unspecified)
            .into();
        Ok(CustomerEvent {
            event_id,
            r#type,
            customer_id: p.customer_id,
            name: p.name,
            email: p.email,
            occurred_at,
        })
    }
}

/// The hot path of the gateway: Kafka bytes -> domain -> protobuf.
pub fn json_to_proto(payload: &[u8]) -> Result<pb::CustomerEvent, EventError> {
    CustomerEvent::from_json(payload).map(|e| pb::CustomerEvent::from(&e))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn domain_proto_domain_is_lossless_at_microsecond_precision() {
        let mut event = CustomerEvent::new(EventType::CustomerDeleted, 9, "Ana", "ana@x.io");
        // protobuf carries micros; truncate so equality holds
        event.occurred_at =
            DateTime::from_timestamp_micros(event.occurred_at.timestamp_micros()).unwrap();
        let proto = pb::CustomerEvent::from(&event);
        assert_eq!(proto.r#type, pb::EventType::CustomerDeleted as i32);
        assert_eq!(CustomerEvent::try_from(proto).unwrap(), event);
    }

    #[test]
    fn bad_proto_is_rejected_with_a_reason() {
        let proto = pb::CustomerEvent {
            event_id: "nope".into(),
            ..Default::default()
        };
        let err = CustomerEvent::try_from(proto).unwrap_err();
        assert!(err.to_string().contains("bad event_id"), "{err}");
    }

    #[test]
    fn unknown_enum_number_becomes_unknown() {
        let proto = pb::CustomerEvent {
            event_id: Uuid::nil().to_string(),
            r#type: 99,
            ..Default::default()
        };
        assert_eq!(
            CustomerEvent::try_from(proto).unwrap().r#type,
            EventType::Unknown
        );
    }

    #[test]
    fn json_to_proto_hot_path() {
        let json = br#"{"eventId":"0b6d3c52-8d5e-4c7e-9a3f-1f0d2a6b7c11","type":"CUSTOMER_UPDATED","customerId":3,"occurredAt":"2026-12-13T10:15:30.5Z"}"#;
        let p = json_to_proto(json).unwrap();
        assert_eq!(p.customer_id, 3);
        assert_eq!(p.occurred_at_micros % 1_000_000, 500_000);
    }
}
