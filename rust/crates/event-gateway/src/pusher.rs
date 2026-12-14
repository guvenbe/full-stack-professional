//! The gRPC pusher: drains the hub's bounded queue, batches events, and
//! streams them to event-analytics over ONE long-lived bidi stream.
//!
//! ```text
//!  mpsc rx ─► pending Vec ──(500 events OR 25 ms)──► flush ─► inflight map ─► stream ─► analytics
//!                                                               ▲   │                     │
//!                                                     ack(batch_id) removes ◄─────── Ack ─┘
//! ```
//!
//! Guarantees:
//! * **Batching by size or time.** Under load batches fill up (throughput);
//!   when quiet, the 25 ms ticker flushes a partial batch (latency bound).
//! * **No loss on reconnect.** A batch stays in `inflight` until acked. After
//!   a reconnect, every unacked batch is replayed first, in order. Analytics
//!   may therefore see a batch twice (at-least-once).
//! * **Bounded memory.** At most `max_inflight_batches` unacked batches. When
//!   that's reached (or while reconnecting) we stop reading the queue, the
//!   queue fills, `hub.publish` waits, the Kafka consumer pauses. Backpressure
//!   all the way to the broker, where the backlog is safe on disk.
//! * **Reconnect with exponential backoff + jitter** (`backon`): 100 ms,
//!   200 ms, 400 ms... capped, each randomized so that 50 gateways restarting
//!   together don't reconnect in lock-step (the "thundering herd").

use std::{collections::BTreeMap, sync::Arc, time::Duration};

use anyhow::Context;
use backon::{ExponentialBuilder, Retryable};
use event_core::CustomerEvent;
use events_proto::{self as pb, Ack, EventBatch, event_ingest_client::EventIngestClient};
use tokio::{sync::mpsc, time::MissedTickBehavior};
use tokio_stream::wrappers::ReceiverStream;
use tokio_util::sync::CancellationToken;
use tonic::{Streaming, transport::Endpoint};

#[derive(Debug, Clone)]
pub struct PusherConfig {
    pub url: String,
    pub batch_max_events: usize,
    pub batch_max_wait: Duration,
    pub max_inflight_batches: usize,
    pub max_backoff: Duration,
    /// How long shutdown waits for the last acks.
    pub drain_timeout: Duration,
}

impl From<&crate::config::GatewayConfig> for PusherConfig {
    fn from(c: &crate::config::GatewayConfig) -> Self {
        Self {
            url: c.analytics_grpc_url.clone(),
            batch_max_events: c.batch_max_events.max(1),
            batch_max_wait: c.batch_max_wait(),
            max_inflight_batches: c.max_inflight_batches.max(1),
            max_backoff: Duration::from_millis(c.grpc_max_backoff_ms.max(100)),
            drain_timeout: Duration::from_secs(5),
        }
    }
}

/// Buffers owned by the pusher task. Plain `&mut` access: one task, no locks.
#[derive(Default)]
struct Buffers {
    next_batch_id: u64,
    pending: Vec<pb::CustomerEvent>,
    /// BTreeMap keeps batch ids ordered, so replay preserves event order.
    inflight: BTreeMap<u64, EventBatch>,
}

impl Buffers {
    fn take_batch(&mut self) -> Option<EventBatch> {
        if self.pending.is_empty() {
            return None;
        }
        self.next_batch_id += 1;
        let batch = EventBatch {
            batch_id: self.next_batch_id,
            events: std::mem::take(&mut self.pending),
        };
        self.inflight.insert(batch.batch_id, batch.clone());
        Some(batch)
    }

    fn unsent(&self) -> usize {
        self.pending.len()
            + self
                .inflight
                .values()
                .map(|b| b.events.len())
                .sum::<usize>()
    }
}

/// One open stream: where to send batches, where acks come from.
struct Link {
    tx: mpsc::Sender<EventBatch>,
    acks: Streaming<Ack>,
}

/// Connect, open the bidi stream, and pre-load every unacked batch.
async fn open_link(
    endpoint: &Endpoint,
    inflight: &BTreeMap<u64, EventBatch>,
    cap: usize,
) -> anyhow::Result<Link> {
    let channel = endpoint
        .connect()
        .await
        .context("connecting to analytics")?;
    let mut client = EventIngestClient::new(channel);
    // Capacity > max inflight, so the replay below can never block.
    let (tx, rx) = mpsc::channel(cap + 2);
    for batch in inflight.values() {
        tx.try_send(batch.clone())
            .expect("channel sized for all inflight batches");
    }
    let acks = client
        .stream(ReceiverStream::new(rx))
        .await
        .context("opening ingest stream")?
        .into_inner();
    Ok(Link { tx, acks })
}

pub async fn run(
    cfg: PusherConfig,
    mut rx: mpsc::Receiver<Arc<CustomerEvent>>,
    cancel: CancellationToken,
) -> anyhow::Result<()> {
    let endpoint = Endpoint::from_shared(cfg.url.clone())
        .with_context(|| format!("invalid ANALYTICS_GRPC_URL {:?}", cfg.url))?
        .connect_timeout(Duration::from_secs(3))
        .tcp_nodelay(true)
        // HTTP/2 PINGs notice a dead peer even when no data flows.
        .http2_keep_alive_interval(Duration::from_secs(10))
        .keep_alive_timeout(Duration::from_secs(5))
        .keep_alive_while_idle(true);
    let backoff = ExponentialBuilder::default()
        .with_min_delay(Duration::from_millis(100))
        .with_max_delay(cfg.max_backoff)
        .with_jitter()
        .without_max_times();

    let mut buf = Buffers::default();
    let mut connected_once = false;

    'reconnect: loop {
        // A plain closure returning a future: backon calls it again for every
        // attempt. The future only *borrows* endpoint and inflight.
        let attempt = || open_link(&endpoint, &buf.inflight, cfg.max_inflight_batches);
        let link = tokio::select! {
            biased;
            () = cancel.cancelled() => break 'reconnect,
            link = attempt.retry(backoff).notify(|err, after| {
                metrics::counter!("gateway_grpc_connect_failures_total").increment(1);
                tracing::warn!(error = %format!("{err:#}"), retry_in = ?after, "analytics unreachable");
            }) => link?,
        };
        if connected_once {
            metrics::counter!("gateway_grpc_reconnects_total").increment(1);
        }
        connected_once = true;
        tracing::info!(url = %cfg.url, replayed = buf.inflight.len(), "connected to analytics");
        let Link { tx, mut acks } = link;

        let mut ticker = tokio::time::interval(cfg.batch_max_wait);
        ticker.set_missed_tick_behavior(MissedTickBehavior::Delay);

        loop {
            tokio::select! {
                biased;
                () = cancel.cancelled() => {
                    drain(&cfg, &mut rx, &mut buf, tx, &mut acks).await;
                    break 'reconnect;
                }
                ack = acks.message() => match ack {
                    Ok(Some(ack)) => {
                        if let Some(batch) = buf.inflight.remove(&ack.batch_id) {
                            metrics::counter!("gateway_grpc_events_acked_total").increment(batch.events.len() as u64);
                        }
                    }
                    Ok(None) => {
                        tracing::warn!("analytics closed the stream, reconnecting");
                        continue 'reconnect;
                    }
                    Err(status) => {
                        tracing::warn!(%status, "ingest stream failed, reconnecting");
                        continue 'reconnect;
                    }
                },
                // The `if` precondition disables this branch while too many
                // batches are unacked: we simply stop pulling (backpressure).
                event = rx.recv(), if buf.inflight.len() < cfg.max_inflight_batches => {
                    let Some(event) = event else {
                        // Hub dropped: nothing more will come. Flush and finish.
                        drain(&cfg, &mut rx, &mut buf, tx, &mut acks).await;
                        break 'reconnect;
                    };
                    buf.pending.push(pb::CustomerEvent::from(&*event));
                    if buf.pending.len() >= cfg.batch_max_events && !send_batch(&mut buf, &tx).await {
                        continue 'reconnect;
                    }
                }
                _ = ticker.tick() => {
                    if !send_batch(&mut buf, &tx).await {
                        continue 'reconnect;
                    }
                }
            }
        }
    }

    let unsent = buf.unsent();
    if unsent > 0 {
        tracing::warn!(
            unsent,
            "pusher stopped with events not acknowledged by analytics"
        );
    }
    Ok(())
}

/// Move `pending` into a new inflight batch and send it. `false` = link broken.
async fn send_batch(buf: &mut Buffers, tx: &mpsc::Sender<EventBatch>) -> bool {
    let Some(batch) = buf.take_batch() else {
        return true;
    };
    metrics::counter!("gateway_grpc_batches_sent_total").increment(1);
    metrics::histogram!("gateway_grpc_batch_size").record(batch.events.len() as f64);
    // On failure the batch is already in `inflight` and gets replayed.
    tx.send(batch).await.is_ok()
}

/// Graceful shutdown: take what's still queued, send it, wait (bounded) for acks.
async fn drain(
    cfg: &PusherConfig,
    rx: &mut mpsc::Receiver<Arc<CustomerEvent>>,
    buf: &mut Buffers,
    tx: mpsc::Sender<EventBatch>,
    acks: &mut Streaming<Ack>,
) {
    rx.close(); // no new events; already-queued ones can still be received
    while let Ok(event) = rx.try_recv() {
        buf.pending.push(pb::CustomerEvent::from(&*event));
        if buf.pending.len() >= cfg.batch_max_events && !send_batch(buf, &tx).await {
            return;
        }
    }
    if !send_batch(buf, &tx).await {
        return;
    }
    drop(tx); // half-close: "no more batches", the server can finish its side
    let wait_for_acks = async {
        while !buf.inflight.is_empty() {
            match acks.message().await {
                Ok(Some(ack)) => {
                    buf.inflight.remove(&ack.batch_id);
                }
                _ => break,
            }
        }
    };
    if tokio::time::timeout(cfg.drain_timeout, wait_for_acks)
        .await
        .is_err()
    {
        tracing::warn!("timed out waiting for final acks");
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn take_batch_moves_pending_into_inflight_with_increasing_ids() {
        let mut buf = Buffers::default();
        assert!(buf.take_batch().is_none(), "no empty batches");
        buf.pending.push(pb::CustomerEvent::default());
        buf.pending.push(pb::CustomerEvent::default());
        let b1 = buf.take_batch().unwrap();
        buf.pending.push(pb::CustomerEvent::default());
        let b2 = buf.take_batch().unwrap();
        assert_eq!((b1.batch_id, b1.events.len()), (1, 2));
        assert_eq!((b2.batch_id, b2.events.len()), (2, 1));
        assert_eq!(buf.inflight.keys().copied().collect::<Vec<_>>(), [1, 2]);
        assert_eq!(buf.unsent(), 3);
    }
}
