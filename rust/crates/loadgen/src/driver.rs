//! The pacing loop: an open-loop load generator.
//!
//! Every `tick` we compute how many events *should* have been sent by now
//! (`rate * elapsed`) and send the difference as one batch, on its own task.
//! Open loop means we don't wait for responses before sending more (that's
//! how real traffic behaves, and it avoids "coordinated omission", where a
//! slow server silently lowers the offered load and flatters the latency).
//! A semaphore caps in-flight batches so a dead target can't make us spawn
//! tasks forever; if it's exhausted, achieved rate < target rate, and the
//! report shows it.

use std::{
    sync::Arc,
    time::{Duration, Instant},
};

use event_core::{CustomerEvent, EventType};
use hdrhistogram::Histogram;
use tokio::{sync::Semaphore, task::JoinSet, time::MissedTickBehavior};

use crate::{stats, target::Target};

#[derive(Debug, Clone)]
pub struct LoadPlan {
    pub rate: u64,
    pub duration: Duration,
    pub tick: Duration,
    pub max_in_flight: usize,
    /// Customer ids are drawn from 0..customers (drives the unique count).
    pub customers: i64,
    /// Written into `name`, so the WS probe can recognise our own events.
    /// `Arc<str>`: one immutable string shared by every task, no copies of
    /// the buffer, smaller than `Arc<String>` (no double indirection).
    pub tag: Arc<str>,
}

#[derive(Debug)]
pub struct LoadReport {
    pub sent: u64,
    pub acked: u64,
    pub failed: u64,
    pub elapsed: Duration,
    /// Per-batch send -> ack latency, microseconds.
    pub ack_latency: Histogram<u64>,
}

/// 50% sign-ups, 40% updates, 10% deletions.
pub fn make_event(seq: u64, plan: &LoadPlan) -> CustomerEvent {
    let r#type = match seq % 10 {
        0..=4 => EventType::CustomerRegistered,
        5..=8 => EventType::CustomerUpdated,
        _ => EventType::CustomerDeleted,
    };
    let customer_id = (seq as i64)
        .wrapping_mul(2_654_435_761)
        .rem_euclid(plan.customers.max(1));
    let mut e = CustomerEvent::new(r#type, customer_id, &plan.tag, "loadgen@amigoscode.com");
    e.email = Some(format!("c{customer_id}@amigoscode.com"));
    e
}

pub async fn drive<T: Target>(target: Arc<T>, plan: &LoadPlan) -> LoadReport {
    let permits = Arc::new(Semaphore::new(plan.max_in_flight.max(1)));
    let mut tasks: JoinSet<(anyhow::Result<()>, Duration, u64)> = JoinSet::new();
    let mut report = LoadReport {
        sent: 0,
        acked: 0,
        failed: 0,
        elapsed: Duration::ZERO,
        ack_latency: stats::new_histogram(),
    };
    // A closure that folds one finished task into the report.
    let reap = |report: &mut LoadReport, joined: Result<(anyhow::Result<()>, Duration, u64), _>| {
        match joined {
            Ok((Ok(()), latency, n)) => {
                report.acked += n;
                stats::record_micros(&mut report.ack_latency, latency.as_micros() as i64);
            }
            Ok((Err(e), _, n)) => {
                report.failed += n;
                tracing::warn!(error = %format!("{e:#}"), "batch failed");
            }
            Err(join_error) => tracing::error!(%join_error, "send task panicked"),
        }
    };

    let mut ticker = tokio::time::interval(plan.tick);
    ticker.set_missed_tick_behavior(MissedTickBehavior::Skip);
    let start = Instant::now();
    while start.elapsed() < plan.duration {
        ticker.tick().await;
        let due = (plan.rate as f64
            * start
                .elapsed()
                .as_secs_f64()
                .min(plan.duration.as_secs_f64())) as u64;
        let n = due.saturating_sub(report.sent);
        if n == 0 {
            continue;
        }
        let batch: Vec<_> = (report.sent..report.sent + n)
            .map(|seq| make_event(seq, plan))
            .collect();
        report.sent += n;

        let permit = permits
            .clone()
            .acquire_owned()
            .await
            .expect("semaphore never closed");
        let target = target.clone();
        tasks.spawn(async move {
            let t0 = Instant::now();
            let result = target.send_batch(batch).await;
            drop(permit);
            (result, t0.elapsed(), n)
        });
        // Collect whatever already finished, without waiting.
        while let Some(joined) = tasks.try_join_next() {
            reap(&mut report, joined);
        }
    }
    while let Some(joined) = tasks.join_next().await {
        reap(&mut report, joined);
    }
    report.elapsed = start.elapsed();
    report
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::sync::atomic::{AtomicU64, Ordering};

    /// A target that just counts: tests the pacing, not the network.
    #[derive(Default)]
    struct Counting(AtomicU64);
    impl Target for Counting {
        async fn send_batch(&self, events: Vec<CustomerEvent>) -> anyhow::Result<()> {
            self.0.fetch_add(events.len() as u64, Ordering::Relaxed);
            Ok(())
        }
    }

    fn plan(rate: u64, ms: u64) -> LoadPlan {
        LoadPlan {
            rate,
            duration: Duration::from_millis(ms),
            tick: Duration::from_millis(5),
            max_in_flight: 16,
            customers: 1000,
            tag: Arc::from("test"),
        }
    }

    #[tokio::test]
    async fn sends_rate_times_duration_events() {
        let target = Arc::new(Counting::default());
        let report = drive(target.clone(), &plan(10_000, 300)).await;
        // within a tick's worth of the ideal 3000
        assert!((2900..=3000).contains(&report.sent), "sent {}", report.sent);
        assert_eq!(report.acked, report.sent);
        assert_eq!(target.0.load(Ordering::Relaxed), report.sent);
        assert_eq!(report.failed, 0);
    }

    #[test]
    fn event_mix_and_customer_range() {
        let p = plan(1, 1);
        let events: Vec<_> = (0..1000).map(|s| make_event(s, &p)).collect();
        let registered = events
            .iter()
            .filter(|e| e.r#type == EventType::CustomerRegistered)
            .count();
        assert_eq!(registered, 500);
        assert!(events.iter().all(|e| (0..1000).contains(&e.customer_id)));
        assert!(events.iter().all(|e| e.name.as_deref() == Some("test")));
    }
}
