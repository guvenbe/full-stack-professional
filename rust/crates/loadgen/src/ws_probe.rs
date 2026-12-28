//! Measures end-to-end latency by subscribing to the gateway's WebSocket and
//! comparing each event's `occurredAt` (stamped by loadgen just before
//! sending) with the time it arrives. Same machine, same clock, so the
//! difference is the true Kafka -> gateway -> browser latency.

use std::{
    future::Future,
    sync::{
        Arc,
        atomic::{AtomicU64, Ordering},
    },
};

use anyhow::Context;
use chrono::Utc;
use event_core::CustomerEvent;
use futures::StreamExt;
use hdrhistogram::Histogram;
use serde::Deserialize;
use tokio_tungstenite::{connect_async, tungstenite::Message};

use crate::stats;

#[derive(Deserialize)]
struct Frame {
    kind: String,
    event: Option<CustomerEvent>,
    missed: Option<u64>,
}

#[derive(Debug)]
pub struct ProbeReport {
    pub received: u64,
    pub missed: u64,
    pub latency: Histogram<u64>,
}

/// Connect first (so no event is missed), then return a future that runs
/// until `stop` resolves. `received` is updated live for progress checks.
///
/// Note the `+ use<S>` on the return type. In edition 2024, a returned
/// `impl Trait` captures *every* lifetime in scope by default, including the
/// one in `url: &str`, so the caller couldn't `tokio::spawn` it (which needs
/// `'static`). Precise capturing (`use<..>`, stable since 1.82) says "this
/// future only depends on the type `S`", which is true: we're done with `url`
/// once connected.
pub async fn connect<S>(
    url: &str,
    tag: Arc<str>,
    received: Arc<AtomicU64>,
    stop: S,
) -> anyhow::Result<impl Future<Output = ProbeReport> + use<S>>
where
    S: Future<Output = ()>,
{
    let (mut ws, _) = connect_async(url)
        .await
        .with_context(|| format!("connecting to {url}"))?;

    Ok(async move {
        let mut report = ProbeReport {
            received: 0,
            missed: 0,
            latency: stats::new_histogram(),
        };
        // `select!` needs to poll `stop` repeatedly by reference, which
        // requires it to be pinned. `std::pin::pin!` (stable since 1.68) pins
        // it on the stack: no Box, no allocation.
        let mut stop = std::pin::pin!(stop);
        loop {
            tokio::select! {
                () = &mut stop => break,
                msg = ws.next() => {
                    let Some(Ok(msg)) = msg else { break };
                    let Message::Text(text) = msg else { continue };
                    let Ok(frame) = serde_json::from_str::<Frame>(&text) else { continue };
                    match (frame.kind.as_str(), frame.event) {
                        ("event", Some(e)) if e.name.as_deref() == Some(&*tag) => {
                            let lag = (Utc::now() - e.occurred_at).num_microseconds().unwrap_or(i64::MAX);
                            stats::record_micros(&mut report.latency, lag);
                            report.received += 1;
                            received.store(report.received, Ordering::Relaxed);
                        }
                        ("resync", _) => report.missed += frame.missed.unwrap_or(0),
                        _ => {}
                    }
                }
            }
        }
        let _ = ws.close(None).await;
        report
    })
}
