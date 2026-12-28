//! All the analytics state, as a plain synchronous struct.
//!
//! No locks, no atomics, no async here: the [`crate::actor`] task owns the one
//! and only `Aggregator` and mutates it through `&mut self`. That keeps this
//! file boring in the best way, and trivially unit-testable: pass in events
//! and a fake "now", assert on the snapshot.
//!
//! Windows use **processing time** (when *we* saw the event), not event time
//! (`occurredAt`). Event time is "more correct" but needs watermarks and
//! late-data policies (hello, Flink); for a live ops dashboard, "what arrived
//! in the last minute" is exactly the question. `occurredAt` is still used to
//! measure ingest lag.

use std::collections::{VecDeque, hash_map::RandomState};

use chrono::{DateTime, Utc};
use event_core::{
    CustomerEvent, EventType, StatsSnapshot,
    stats::{EventView, MinuteBucket, TypeCounts, WindowCounts},
};
use hyperloglogplus::{HyperLogLog, HyperLogLogPlus};

use crate::window::SlidingWindow;

/// Window labels and lengths shown on the dashboard.
pub const WINDOWS: [(&str, u32); 3] = [("1m", 60), ("5m", 300), ("15m", 900)];

/// HyperLogLog precision: 2^14 registers = 16 KiB, ~0.8% standard error.
const HLL_PRECISION: u8 = 14;

pub struct Aggregator {
    totals: [u64; 4],
    /// 900 one-second buckets x 4 counters = the 1/5/15-minute windows.
    per_second: SlidingWindow<4>,
    /// One-minute buckets of sign-ups for the sparkline.
    signups: SlidingWindow<1>,
    signup_minutes: usize,
    /// Distinct customers. A `HashSet<i64>` would be exact but grows with
    /// every new customer (8+ bytes each, plus hashing overhead): fine for
    /// thousands, not for a billion. HLL answers "how many distinct?" in
    /// constant 16 KiB with <1% error. That trade is the whole point of
    /// probabilistic data structures.
    unique: HyperLogLogPlus<i64, RandomState>,
    latest: VecDeque<EventView>,
    latest_cap: usize,
}

impl std::fmt::Debug for Aggregator {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.debug_struct("Aggregator")
            .field("totals", &self.totals)
            .finish_non_exhaustive()
    }
}

impl Aggregator {
    pub fn new(latest_cap: usize, signup_minutes: usize) -> Self {
        let signup_minutes = signup_minutes.max(1);
        Self {
            totals: [0; 4],
            per_second: SlidingWindow::new(1, 900),
            signups: SlidingWindow::new(60, signup_minutes),
            signup_minutes,
            unique: HyperLogLogPlus::new(HLL_PRECISION, RandomState::new())
                .expect("precision 14 is within 4..=18"),
            latest: VecDeque::with_capacity(latest_cap),
            latest_cap,
        }
    }

    /// Apply one event, observed at `now`.
    pub fn ingest(&mut self, event: &CustomerEvent, now: DateTime<Utc>) {
        let ts = now.timestamp();
        let k = event.r#type.index();
        self.totals[k] += 1;
        self.per_second.record(ts, k);
        if event.r#type == EventType::CustomerRegistered {
            self.signups.record(ts, 0);
        }
        self.unique.insert(&event.customer_id);

        if self.latest_cap > 0 {
            if self.latest.len() == self.latest_cap {
                self.latest.pop_back();
            }
            self.latest.push_front(EventView {
                event_id: event.event_id,
                r#type: event.r#type,
                customer_id: event.customer_id,
                name: event.name.clone(),
                occurred_at: event.occurred_at,
            });
        }
    }

    pub fn total(&self) -> u64 {
        self.totals.iter().sum()
    }

    /// Build the read model. `&mut self` only because HLL's `count()` caches
    /// internally (it merges its sparse buffer lazily).
    pub fn snapshot(&mut self, now: DateTime<Utc>) -> StatsSnapshot {
        let ts = now.timestamp();
        let windows = WINDOWS
            .iter()
            .map(|&(label, seconds)| WindowCounts {
                label: label.to_owned(),
                seconds,
                counts: TypeCounts::from_array(self.per_second.sum(ts, i64::from(seconds))),
            })
            .collect();

        let signups_per_minute = self
            .signups
            .series(ts, self.signup_minutes, 0)
            .into_iter()
            .map(|(start, count)| MinuteBucket {
                minute: DateTime::from_timestamp(start, 0).unwrap_or(now),
                count,
            })
            .collect();

        // Rate over the last 5 *complete* seconds (the current one is still filling).
        const RATE_SECS: i64 = 5;
        let last_complete: u64 = self.per_second.sum(ts - 1, RATE_SECS).iter().sum();

        StatsSnapshot {
            generated_at: now,
            totals: TypeCounts::from_array(self.totals),
            windows,
            signups_per_minute,
            unique_customers: self.unique.count().round() as u64,
            events_per_second: last_complete as f64 / RATE_SECS as f64,
            latest: self.latest.iter().cloned().collect(),
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use chrono::TimeZone;
    use uuid::Uuid;

    fn event(t: EventType, customer_id: i64) -> CustomerEvent {
        CustomerEvent {
            event_id: Uuid::new_v4(),
            r#type: t,
            customer_id,
            name: Some(format!("c{customer_id}")),
            email: None,
            occurred_at: Utc.timestamp_opt(1_765_620_000, 0).unwrap(),
        }
    }

    fn at(secs: i64) -> DateTime<Utc> {
        Utc.timestamp_opt(1_765_620_000 + secs, 0).unwrap()
    }

    #[test]
    fn totals_windows_and_latest() {
        let mut agg = Aggregator::new(3, 30);
        agg.ingest(&event(EventType::CustomerRegistered, 1), at(0));
        agg.ingest(&event(EventType::CustomerRegistered, 2), at(100)); // 1m40s later
        agg.ingest(&event(EventType::CustomerUpdated, 1), at(110));
        agg.ingest(&event(EventType::CustomerDeleted, 2), at(119));

        let s = agg.snapshot(at(119));
        assert_eq!(
            s.totals,
            TypeCounts {
                registered: 2,
                updated: 1,
                deleted: 1,
                unknown: 0
            }
        );
        assert_eq!(s.windows[0].label, "1m");
        assert_eq!(
            s.windows[0].counts.total(),
            3,
            "the event at t=0 is older than 1 minute"
        );
        assert_eq!(s.windows[1].counts.total(), 4);
        assert_eq!(s.unique_customers, 2);
        assert_eq!(s.latest.len(), 3, "capped");
        assert_eq!(
            s.latest[0].r#type,
            EventType::CustomerDeleted,
            "newest first"
        );
    }

    #[test]
    fn signups_series_and_rate() {
        let mut agg = Aggregator::new(0, 5);
        for i in 0..10 {
            agg.ingest(&event(EventType::CustomerRegistered, i), at(0));
        }
        let s = agg.snapshot(at(1));
        assert_eq!(s.signups_per_minute.len(), 5);
        assert_eq!(
            s.signups_per_minute.iter().map(|b| b.count).sum::<u64>(),
            10
        );
        assert_eq!(s.events_per_second, 2.0, "10 events over a 5 s rate window");
        assert!(s.latest.is_empty());
    }

    #[test]
    fn hyperloglog_is_within_two_percent() {
        let mut agg = Aggregator::new(0, 1);
        for id in 0..100_000 {
            // every customer twice: duplicates must not count
            agg.ingest(&event(EventType::CustomerUpdated, id), at(0));
            agg.ingest(&event(EventType::CustomerUpdated, id), at(0));
        }
        let est = agg.snapshot(at(0)).unique_customers as f64;
        let err = (est - 100_000.0).abs() / 100_000.0;
        assert!(err < 0.02, "estimate {est} is off by {:.2}%", err * 100.0);
    }
}
