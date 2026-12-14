//! In-process integration test: a real tonic server on an ephemeral port, a
//! real tonic client, a real bidi stream. No mocks.

use std::time::Duration;

use event_analytics::AnalyticsConfig;
use event_core::{CustomerEvent, EventType, StatsSnapshot};
use events_proto::{EventBatch, event_ingest_client::EventIngestClient};
use tokio::sync::mpsc;
use tokio_stream::wrappers::ReceiverStream;
use tokio_util::sync::CancellationToken;

fn batch(batch_id: u64, events: &[(EventType, i64)]) -> EventBatch {
    EventBatch {
        batch_id,
        events: events
            .iter()
            .map(|&(t, id)| {
                events_proto::CustomerEvent::from(&CustomerEvent::new(t, id, "n", "e@x.io"))
            })
            .collect(),
    }
}

#[tokio::test]
async fn bidi_stream_acks_every_batch_and_updates_aggregates() -> anyhow::Result<()> {
    let cancel = CancellationToken::new();
    let running = event_analytics::start(&AnalyticsConfig::for_tests(), cancel.clone()).await?;

    let mut client = EventIngestClient::connect(format!("http://{}", running.grpc_addr)).await?;
    // The request side of a bidi call is any Stream; an mpsc receiver wrapped
    // in ReceiverStream lets the test push batches whenever it likes.
    let (tx, rx) = mpsc::channel(8);
    let mut acks = client.stream(ReceiverStream::new(rx)).await?.into_inner();

    use EventType::*;
    tx.send(batch(
        1,
        &[(CustomerRegistered, 1), (CustomerRegistered, 2)],
    ))
    .await?;
    tx.send(batch(2, &[(CustomerUpdated, 1)])).await?;
    // batch 3 carries one malformed event next to a good one
    let mut b3 = batch(3, &[(CustomerDeleted, 2)]);
    b3.events.push(events_proto::CustomerEvent {
        event_id: "not-a-uuid".into(),
        ..Default::default()
    });
    tx.send(b3).await?;

    let mut got = Vec::new();
    for _ in 0..3 {
        let ack = acks.message().await?.expect("an ack per batch");
        got.push((ack.batch_id, ack.accepted, ack.rejected));
    }
    assert_eq!(got, vec![(1, 2, 0), (2, 1, 0), (3, 1, 1)]);

    // Half-close our side: the server finishes its stream too.
    drop(tx);
    assert!(acks.message().await?.is_none());

    // An ack means "applied", so a fresh snapshot already sees everything.
    let snap = running.stats.fresh().await?;
    assert_eq!(
        (
            snap.totals.registered,
            snap.totals.updated,
            snap.totals.deleted
        ),
        (2, 1, 1)
    );
    assert_eq!(snap.unique_customers, 2);
    assert_eq!(snap.windows[0].counts.total(), 4);

    // ...and the HTTP API serves the same numbers (published within a tick).
    let url = format!("http://{}/api/stats", running.http_addr);
    let ok = event_core::testing::eventually(Duration::from_secs(2), async || {
        let Ok(resp) = reqwest::get(&url).await else {
            return false;
        };
        resp.json::<StatsSnapshot>()
            .await
            .is_ok_and(|s| s.totals.total() == 4)
    })
    .await;
    assert!(ok, "GET /api/stats never reported 4 events");

    cancel.cancel();
    tokio::time::timeout(Duration::from_secs(5), running.wait()).await??;
    Ok(())
}

#[tokio::test]
async fn several_gateways_can_stream_concurrently() -> anyhow::Result<()> {
    let cancel = CancellationToken::new();
    let running = event_analytics::start(&AnalyticsConfig::for_tests(), cancel.clone()).await?;
    let url = format!("http://{}", running.grpc_addr);

    // JoinSet + `async move` blocks: 4 clients x 25 batches x 10 events.
    let mut clients = tokio::task::JoinSet::new();
    for c in 0..4i64 {
        let url = url.clone();
        clients.spawn(async move {
            let mut client = EventIngestClient::connect(url).await?;
            let batches: Vec<_> = (0..25)
                .map(|b| batch(b, &[(EventType::CustomerUpdated, c * 1000 + b as i64); 10]))
                .collect();
            let mut acks = client
                .stream(tokio_stream::iter(batches))
                .await?
                .into_inner();
            let mut accepted = 0;
            while let Some(ack) = acks.message().await? {
                accepted += ack.accepted;
            }
            anyhow::Ok(accepted)
        });
    }
    let total: u32 = clients
        .join_all()
        .await
        .into_iter()
        .collect::<anyhow::Result<Vec<_>>>()?
        .iter()
        .sum();
    assert_eq!(total, 1000);
    assert_eq!(running.stats.fresh().await?.totals.updated, 1000);

    cancel.cancel();
    running.wait().await
}
