//! Where load goes. One trait, two implementations: Kafka and gRPC.
//!
//! The trait uses **return-position `impl Trait` in traits (RPITIT)**, stable
//! since Rust 1.75: `fn send_batch(..) -> impl Future<Output = ..> + Send`.
//! We could write `async fn send_batch(..)` (same thing, sugar), but in a
//! public trait the compiler warns (`async_fn_in_trait`) because callers
//! couldn't require the future to be `Send`, which `tokio::spawn` needs. With
//! the explicit form we promise `+ Send` right in the signature. Implementors
//! still just write `async fn`.
//!
//! No `#[async_trait]`, no `Box<dyn Future>` per call: the future type is
//! known at compile time and monomorphized into the driver.

use std::{
    collections::HashMap,
    future::Future,
    sync::{
        Arc, Mutex,
        atomic::{AtomicU64, Ordering},
    },
    time::Duration,
};

use anyhow::{Context, anyhow};
use event_core::CustomerEvent;
use events_proto::{EventBatch, event_ingest_client::EventIngestClient};
use rdkafka::{
    ClientConfig,
    error::{KafkaError, RDKafkaErrorCode},
    producer::{FutureProducer, FutureRecord},
};
use tokio::sync::{mpsc, oneshot};
use tokio_stream::wrappers::ReceiverStream;

pub trait Target: Send + Sync + 'static {
    /// Deliver a batch; resolve when the target acknowledged all of it.
    fn send_batch(
        &self,
        events: Vec<CustomerEvent>,
    ) -> impl Future<Output = anyhow::Result<()>> + Send;
}

// ---------------------------------------------------------------- Kafka

pub struct KafkaTarget {
    producer: FutureProducer,
    topic: String,
}

impl KafkaTarget {
    pub fn new(bootstrap: &str, topic: &str, linger_ms: u32, acks: &str) -> anyhow::Result<Self> {
        let producer = ClientConfig::new()
            .set("bootstrap.servers", bootstrap)
            .set("client.id", "loadgen")
            // Throughput knobs: wait up to `linger.ms` to fill big compressed
            // batches instead of sending one request per record.
            .set("linger.ms", linger_ms.to_string())
            .set("batch.size", "1048576")
            .set("batch.num.messages", "10000")
            .set("compression.type", "lz4")
            .set("acks", acks)
            .set("queue.buffering.max.messages", "1000000")
            .set("message.timeout.ms", "30000")
            .create()
            .context("creating Kafka producer")?;
        Ok(Self {
            producer,
            topic: topic.to_owned(),
        })
    }
}

impl Target for KafkaTarget {
    async fn send_batch(&self, events: Vec<CustomerEvent>) -> anyhow::Result<()> {
        let mut deliveries = Vec::with_capacity(events.len());
        for event in &events {
            let key = event.customer_id.to_string(); // same key as the backend
            let payload = event.to_json();
            let mut record = FutureRecord::to(&self.topic).key(&key).payload(&payload);
            // `send_result` only *enqueues* into librdkafka's buffer and hands
            // back a DeliveryFuture. If the buffer is full, wait and retry.
            loop {
                match self.producer.send_result(record) {
                    Ok(delivery) => {
                        deliveries.push(delivery);
                        break;
                    }
                    Err((KafkaError::MessageProduction(RDKafkaErrorCode::QueueFull), r)) => {
                        record = r;
                        tokio::time::sleep(Duration::from_millis(1)).await;
                    }
                    Err((e, _)) => return Err(e).context("enqueueing record"),
                }
            }
        }
        // Now wait for the broker acks of the whole batch, concurrently.
        for result in futures::future::join_all(deliveries).await {
            result
                .context("producer dropped")?
                .map_err(|(e, _)| e)
                .context("broker rejected record")?;
        }
        Ok(())
    }
}

// ---------------------------------------------------------------- gRPC

/// Talks to analytics directly over the same bidi stream the gateway uses.
/// A background task reads acks and completes the matching oneshot.
pub struct GrpcTarget {
    batches: mpsc::Sender<EventBatch>,
    waiting: Arc<Mutex<HashMap<u64, oneshot::Sender<()>>>>,
    next_id: AtomicU64,
}

impl GrpcTarget {
    pub async fn connect(url: &str) -> anyhow::Result<Self> {
        let mut client = EventIngestClient::connect(url.to_owned())
            .await
            .with_context(|| format!("connecting {url}"))?;
        let (batches, rx) = mpsc::channel(256);
        let mut acks = client.stream(ReceiverStream::new(rx)).await?.into_inner();
        let waiting: Arc<Mutex<HashMap<u64, oneshot::Sender<()>>>> = Arc::default();
        let w = waiting.clone();
        tokio::spawn(async move {
            while let Ok(Some(ack)) = acks.message().await {
                // std Mutex is fine: tiny critical section, never held across .await
                if let Some(done) = w.lock().unwrap().remove(&ack.batch_id) {
                    let _ = done.send(());
                }
            }
        });
        Ok(Self {
            batches,
            waiting,
            next_id: AtomicU64::new(1),
        })
    }
}

impl Target for GrpcTarget {
    async fn send_batch(&self, events: Vec<CustomerEvent>) -> anyhow::Result<()> {
        let batch_id = self.next_id.fetch_add(1, Ordering::Relaxed);
        let (done, acked) = oneshot::channel();
        self.waiting.lock().unwrap().insert(batch_id, done);
        let events = events
            .iter()
            .map(events_proto::CustomerEvent::from)
            .collect();
        self.batches
            .send(EventBatch { batch_id, events })
            .await
            .map_err(|_| anyhow!("stream closed"))?;
        acked.await.map_err(|_| anyhow!("stream closed before ack"))
    }
}
