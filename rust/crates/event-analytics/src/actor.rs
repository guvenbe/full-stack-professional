//! The **actor**: one task owns the `Aggregator`; everyone else talks to it
//! through channels.
//!
//! ```text
//!  gRPC streams ──Ingest(batch, oneshot)──► mpsc (bounded) ──► actor task ──► Aggregator (&mut)
//!                                                                  │
//!  HTTP handlers ◄──── watch::Receiver<Arc<StatsSnapshot>> ◄──────┘ publishes every tick
//! ```
//!
//! Why an actor instead of `Arc<DashMap>`/`Mutex` + atomics?
//! * The state has several parts that must change *together* (totals,
//!   windows, HLL, latest list). One owner means no lock ordering and no torn
//!   reads: a snapshot is always internally consistent.
//! * HyperLogLog needs `&mut` even to read. Behind a lock, every reader would
//!   serialize with the writers anyway.
//! * Readers never block writers: they read the last published `Arc` from a
//!   `watch` channel (a cheap refcount bump), and the actor publishes a new one
//!   each tick.
//!
//! Trade-offs: all writes go through ONE task (one core). That's millions of
//! simple counter bumps per second, far beyond what we need, and batching
//! amortizes the channel hop. If it ever became the bottleneck you'd shard:
//! N actors keyed by `customer_id % N`, merging snapshots (HLLs merge!).

use std::{sync::Arc, time::Duration};

use chrono::Utc;
use event_core::{CustomerEvent, StatsSnapshot};
use tokio::{
    sync::{mpsc, oneshot, watch},
    task::JoinHandle,
    time::MissedTickBehavior,
};
use tokio_util::sync::CancellationToken;

use crate::aggregator::Aggregator;

/// Messages the actor understands.
enum Command {
    Ingest {
        events: Vec<CustomerEvent>,
        reply: oneshot::Sender<usize>,
    },
    Snapshot {
        reply: oneshot::Sender<Arc<StatsSnapshot>>,
    },
}

/// The actor stopped (shutdown in progress).
#[derive(Debug, thiserror::Error)]
#[error("analytics actor is not running")]
pub struct ActorGone;

/// Cheap-to-clone handle (two channel ends) given to gRPC and HTTP handlers.
#[derive(Clone, Debug)]
pub struct StatsHandle {
    tx: mpsc::Sender<Command>,
    snapshots: watch::Receiver<Arc<StatsSnapshot>>,
}

#[derive(Debug, Clone, Copy)]
pub struct ActorOptions {
    pub publish_every: Duration,
    pub latest_events: usize,
    pub signup_minutes: usize,
    /// Mailbox size. Bounded on purpose: if the actor falls behind, senders
    /// wait (backpressure reaches the gRPC stream, then the gateway) instead
    /// of the mailbox eating all memory.
    pub mailbox: usize,
}

impl StatsHandle {
    /// Spawn the actor on the current tokio runtime.
    pub fn spawn(opts: ActorOptions, cancel: CancellationToken) -> (Self, JoinHandle<()>) {
        let (tx, rx) = mpsc::channel(opts.mailbox);
        let (snap_tx, snapshots) = watch::channel(Arc::new(StatsSnapshot::empty(Utc::now())));
        let agg = Aggregator::new(opts.latest_events, opts.signup_minutes);
        let task = tokio::spawn(run(agg, rx, snap_tx, opts.publish_every, cancel));
        (Self { tx, snapshots }, task)
    }

    /// Apply a batch; resolves once the events are *in the aggregates*, so a
    /// gRPC ack really means "applied", not just "queued".
    pub async fn ingest(&self, events: Vec<CustomerEvent>) -> Result<usize, ActorGone> {
        let (reply, rx) = oneshot::channel();
        self.tx
            .send(Command::Ingest { events, reply })
            .await
            .map_err(|_| ActorGone)?;
        rx.await.map_err(|_| ActorGone)
    }

    /// The last published snapshot (at most one tick old). Never blocks.
    pub fn latest(&self) -> Arc<StatsSnapshot> {
        // borrow() holds a read lock: clone the Arc and release it right away.
        self.snapshots.borrow().clone()
    }

    /// A fresh snapshot computed right now by the actor (read-your-writes).
    pub async fn fresh(&self) -> Result<Arc<StatsSnapshot>, ActorGone> {
        let (reply, rx) = oneshot::channel();
        self.tx
            .send(Command::Snapshot { reply })
            .await
            .map_err(|_| ActorGone)?;
        rx.await.map_err(|_| ActorGone)
    }

    /// Subscribe to snapshot updates (for SSE).
    pub fn subscribe(&self) -> watch::Receiver<Arc<StatsSnapshot>> {
        self.snapshots.clone()
    }
}

async fn run(
    mut agg: Aggregator,
    mut rx: mpsc::Receiver<Command>,
    snapshots: watch::Sender<Arc<StatsSnapshot>>,
    publish_every: Duration,
    cancel: CancellationToken,
) {
    let mut tick = tokio::time::interval(publish_every);
    // If we're late (busy), don't fire a burst of catch-up ticks.
    tick.set_missed_tick_behavior(MissedTickBehavior::Skip);

    loop {
        tokio::select! {
            // `biased` = poll branches top to bottom instead of randomly.
            // Order matters: if `rx` came before `tick`, a constant stream of
            // commands would starve the tick and the dashboard would freeze
            // exactly when things get interesting.
            biased;
            () = cancel.cancelled() => break,
            _ = tick.tick() => {
                // Publish even when idle: the windows slide with time.
                snapshots.send_replace(Arc::new(agg.snapshot(Utc::now())));
            }
            cmd = rx.recv() => {
                // let-else: `None` means every handle was dropped -> stop.
                let Some(cmd) = cmd else { break };
                match cmd {
                    Command::Ingest { events, reply } => {
                        let now = Utc::now();
                        for event in &events {
                            agg.ingest(event, now);
                            let lag = (now - event.occurred_at).num_microseconds().unwrap_or(0);
                            metrics::histogram!("analytics_ingest_lag_seconds").record(lag.max(0) as f64 / 1e6);
                        }
                        metrics::counter!("analytics_events_ingested_total").increment(events.len() as u64);
                        // The requester may have gone away (stream closed): fine.
                        let _ = reply.send(events.len());
                    }
                    Command::Snapshot { reply } => {
                        let _ = reply.send(Arc::new(agg.snapshot(Utc::now())));
                    }
                }
            }
        }
    }
    tracing::info!(total = agg.total(), "analytics actor stopped");
}

#[cfg(test)]
mod tests {
    use super::*;
    use event_core::EventType;

    fn opts() -> ActorOptions {
        ActorOptions {
            publish_every: Duration::from_millis(10),
            latest_events: 5,
            signup_minutes: 5,
            mailbox: 8,
        }
    }

    #[tokio::test]
    async fn ingest_then_read_fresh_and_published_snapshots() {
        let cancel = CancellationToken::new();
        let (stats, task) = StatsHandle::spawn(opts(), cancel.clone());

        let batch = (0..3)
            .map(|i| CustomerEvent::new(EventType::CustomerRegistered, i, "n", "e"))
            .collect();
        assert_eq!(stats.ingest(batch).await.unwrap(), 3);
        assert_eq!(stats.fresh().await.unwrap().totals.registered, 3);

        // The watch channel catches up within a tick or two.
        let mut rx = stats.subscribe();
        rx.wait_for(|s| s.totals.registered == 3).await.unwrap();

        cancel.cancel();
        task.await.unwrap();
        assert!(
            stats.ingest(vec![]).await.is_err(),
            "actor gone after shutdown"
        );
    }
}
