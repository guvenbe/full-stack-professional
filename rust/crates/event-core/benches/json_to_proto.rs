//! `cargo bench -p event-core`: how expensive is the gateway's hot path
//! (Kafka JSON bytes -> domain struct -> protobuf message -> wire bytes)?

use std::hint::black_box;

use criterion::{Criterion, Throughput, criterion_group, criterion_main};
use event_core::proto::json_to_proto;
use prost::Message;

const PAYLOAD: &[u8] = br#"{"name":"Jamila","type":"CUSTOMER_REGISTERED","email":"jamila@amigoscode.com","eventId":"0b6d3c52-8d5e-4c7e-9a3f-1f0d2a6b7c11","customerId":1,"occurredAt":"2026-12-13T10:15:30.123Z"}"#;

fn hot_path(c: &mut Criterion) {
    let mut group = c.benchmark_group("gateway_hot_path");
    group.throughput(Throughput::Elements(1));
    group.bench_function("json_parse", |b| {
        b.iter(|| event_core::CustomerEvent::from_json(black_box(PAYLOAD)).unwrap())
    });
    group.bench_function("json_to_proto", |b| {
        b.iter(|| json_to_proto(black_box(PAYLOAD)).unwrap())
    });
    group.bench_function("json_to_proto_encoded", |b| {
        b.iter(|| json_to_proto(black_box(PAYLOAD)).unwrap().encode_to_vec())
    });
    group.finish();
}

criterion_group!(benches, hot_path);
criterion_main!(benches);
