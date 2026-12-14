//! The gRPC pusher against a fake analytics server that misbehaves on
//! purpose. We implement the generated `EventIngest` trait ourselves: a
//! "recording" server that remembers every event it acked, and can be told to
//! blow up a stream mid-flight.

use std::{
    collections::HashSet,
    pin::Pin,
    sync::{
        Arc, Mutex,
        atomic::{AtomicBool, Ordering},
    },
    time::Duration,
};

use event_core::{CustomerEvent, EventType, testing::eventually};
use event_gateway::GatewayConfig;
use events_proto::{
    Ack, EventBatch,
    event_ingest_server::{EventIngest, EventIngestServer},
};
use futures::Stream;
use tokio::net::TcpListener;
use tokio_stream::wrappers::TcpListenerStream;
use tokio_util::sync::CancellationToken;
use tonic::{Request, Response, Status, Streaming};

#[derive(Clone, Default)]
struct Recorder {
    acked_ids: Arc<Mutex<HashSet<String>>>,
    batches_received: Arc<Mutex<usize>>,
    /// When set, the next batch kills the stream instead of being acked.
    fail_next: Arc<AtomicBool>,
}

#[tonic::async_trait]
impl EventIngest for Recorder {
    type StreamStream = Pin<Box<dyn Stream<Item = Result<Ack, Status>> + Send>>;

    async fn stream(
        &self,
        req: Request<Streaming<EventBatch>>,
    ) -> Result<Response<Self::StreamStream>, Status> {
        let mut inbound = req.into_inner();
        let me = self.clone();
        Ok(Response::new(Box::pin(async_stream::try_stream! {
            while let Some(batch) = inbound.message().await? {
                *me.batches_received.lock().unwrap() += 1;
                if me.fail_next.swap(false, Ordering::SeqCst) {
                    Err(Status::unavailable("chaos monkey"))?;
                }
                let n = batch.events.len() as u32;
                me.acked_ids.lock().unwrap().extend(batch.events.into_iter().map(|e| e.event_id));
                yield Ack { batch_id: batch.batch_id, accepted: n, rejected: 0 };
            }
        })))
    }
}

async fn serve(listener: TcpListener, recorder: Recorder, cancel: CancellationToken) {
    tonic::transport::Server::builder()
        .add_service(EventIngestServer::new(recorder))
        .serve_with_incoming_shutdown(TcpListenerStream::new(listener), cancel.cancelled_owned())
        .await
        .unwrap();
}

fn gateway_config(port: u16) -> GatewayConfig {
    GatewayConfig {
        analytics_grpc_url: format!("http://127.0.0.1:{port}"),
        batch_max_events: 10,
        batch_max_wait_ms: 5,
        grpc_max_backoff_ms: 200,
        ..GatewayConfig::for_tests()
    }
}

#[tokio::test]
async fn replays_unacked_batches_after_the_stream_breaks() -> anyhow::Result<()> {
    let cancel = CancellationToken::new();
    let listener = TcpListener::bind("127.0.0.1:0").await?;
    let port = listener.local_addr()?.port();
    let recorder = Recorder::default();
    tokio::spawn(serve(listener, recorder.clone(), cancel.clone()));

    let gw = event_gateway::start(gateway_config(port), cancel.clone()).await?;

    let mut sent = HashSet::new();
    for wave in 0..5 {
        if wave == 2 {
            recorder.fail_next.store(true, Ordering::SeqCst); // break the stream mid-run
        }
        for i in 0..10 {
            let e = CustomerEvent::new(EventType::CustomerUpdated, wave * 10 + i, "n", "e");
            sent.insert(e.event_id.to_string());
            gw.hub.publish(e).await?;
        }
        tokio::time::sleep(Duration::from_millis(30)).await;
    }

    let delivered = eventually(Duration::from_secs(5), async || {
        *recorder.acked_ids.lock().unwrap() == sent
    })
    .await;
    assert!(
        delivered,
        "acked {} of {} events",
        recorder.acked_ids.lock().unwrap().len(),
        sent.len()
    );
    // The failed batch was received once, then again after the reconnect.
    assert!(*recorder.batches_received.lock().unwrap() > 5);

    cancel.cancel();
    gw.wait().await
}

#[tokio::test]
async fn buffers_until_analytics_comes_up_then_delivers_everything() -> anyhow::Result<()> {
    let cancel = CancellationToken::new();
    // Reserve a free port, then release it: nothing listens there yet.
    let port = TcpListener::bind("127.0.0.1:0").await?.local_addr()?.port();

    let gw = event_gateway::start(gateway_config(port), cancel.clone()).await?;
    let mut sent = HashSet::new();
    for i in 0..25 {
        let e = CustomerEvent::new(EventType::CustomerRegistered, i, "n", "e");
        sent.insert(e.event_id.to_string());
        gw.hub.publish(e).await?; // returns at once: there's room in the queue
    }

    // Let the pusher fail a few connection attempts (backoff kicks in)...
    tokio::time::sleep(Duration::from_millis(400)).await;
    // ...then bring "analytics" up on that port.
    let recorder = Recorder::default();
    tokio::spawn(serve(
        TcpListener::bind(("127.0.0.1", port)).await?,
        recorder.clone(),
        cancel.clone(),
    ));

    let delivered = eventually(Duration::from_secs(5), async || {
        *recorder.acked_ids.lock().unwrap() == sent
    })
    .await;
    assert!(
        delivered,
        "acked {} of 25",
        recorder.acked_ids.lock().unwrap().len()
    );

    cancel.cancel();
    gw.wait().await
}
