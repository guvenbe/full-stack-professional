//! `cargo bench -p event-analytics`: cost of the aggregator's hot path.

use std::hint::black_box;

use chrono::Utc;
use criterion::{Criterion, Throughput, criterion_group, criterion_main};
use event_analytics::{aggregator::Aggregator, window::SlidingWindow};
use event_core::{CustomerEvent, EventType};

fn window_record(c: &mut Criterion) {
    let mut group = c.benchmark_group("analytics_hot_path");
    group.throughput(Throughput::Elements(1));

    let mut w = SlidingWindow::<4>::new(1, 900);
    let mut ts = 1_765_620_000i64;
    group.bench_function("window_record", |b| {
        b.iter(|| {
            ts += 1;
            w.record(black_box(ts / 1000), black_box((ts % 4) as usize))
        })
    });

    let mut agg = Aggregator::new(20, 30);
    let event = CustomerEvent::new(
        EventType::CustomerRegistered,
        42,
        "Jamila",
        "jamila@amigoscode.com",
    );
    let now = Utc::now();
    group.bench_function("aggregator_ingest", |b| {
        b.iter(|| agg.ingest(black_box(&event), now))
    });
    group.finish();

    c.bench_function("aggregator_snapshot", |b| {
        b.iter(|| agg.snapshot(black_box(now)))
    });
}

criterion_group!(benches, window_record);
criterion_main!(benches);
