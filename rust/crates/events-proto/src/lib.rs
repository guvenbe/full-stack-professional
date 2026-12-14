//! Generated protobuf types and gRPC stubs for the `events.v1` package.
//!
//! ```text
//! events_proto::CustomerEvent            message
//! events_proto::EventBatch / Ack         messages
//! events_proto::event_ingest_client      tonic client (used by event-gateway)
//! events_proto::event_ingest_server      tonic server trait (implemented by event-analytics)
//! ```

/// Everything generated from `proto/events.proto` (package `events.v1`).
pub mod v1 {
    tonic::include_proto!("events.v1");
}

pub use v1::*;

#[cfg(test)]
mod tests {
    use super::*;
    use prost::Message;

    #[test]
    fn enum_prefix_is_stripped_by_prost() {
        assert_eq!(EventType::CustomerRegistered as i32, 1);
        assert_eq!(
            EventType::from_str_name("EVENT_TYPE_CUSTOMER_DELETED"),
            Some(EventType::CustomerDeleted)
        );
    }

    #[test]
    fn batch_round_trips_through_the_wire_format() {
        let batch = EventBatch {
            batch_id: 7,
            events: vec![CustomerEvent {
                event_id: "4c1f2a7e-0000-4000-8000-000000000001".into(),
                r#type: EventType::CustomerUpdated as i32,
                customer_id: 42,
                name: Some("Jamila".into()),
                email: None,
                occurred_at_micros: 1_765_620_930_000_000,
            }],
        };
        let bytes = batch.encode_to_vec();
        let decoded = EventBatch::decode(bytes.as_slice()).unwrap();
        assert_eq!(decoded, batch);
        // `optional` fields really are optional on the wire
        assert_eq!(decoded.events[0].email, None);
    }
}
