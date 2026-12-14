//! The Kafka side: consume `customer.events`, hand each event to the hub,
//! then mark it done.
//!
//! **rdkafka** wraps librdkafka, the C client behind most non-JVM Kafka
//! clients (Python's confluent-kafka, Go's confluent-kafka-go, ...). It does
//! the heavy lifting (batching, prefetching, rebalances) on its own threads;
//! `StreamConsumer::recv()` is an async view onto its internal queue.
//!
//! ## Offsets: at-least-once without a commit per message
//!
//! ```text
//! enable.auto.commit       = true    a background thread commits every second...
//! enable.auto.offset.store = false   ...but only offsets WE explicitly stored
//! ```
//!
//! We call `store_offset_from_message` only *after* the hub accepted the
//! event. If we crash before that, the event isn't stored, so it's redelivered
//! on restart: **at-least-once**. Browsers may then see a duplicate, which is
//! why every event carries `eventId`. Committing synchronously per message
//! would be just as safe and ~100x slower.

use std::time::Duration;

use anyhow::Context;
use event_core::CustomerEvent;
use rdkafka::{
    ClientConfig, Message,
    consumer::{CommitMode, Consumer, StreamConsumer},
    message::{BorrowedMessage, Header, OwnedHeaders},
    producer::{FutureProducer, FutureRecord},
};
use std::sync::Arc;
use tokio_util::sync::CancellationToken;

use crate::{config::GatewayConfig, hub::Hub, state::ConsumerStats};

pub fn consumer(cfg: &GatewayConfig) -> anyhow::Result<StreamConsumer> {
    ClientConfig::new()
        .set("bootstrap.servers", &cfg.kafka_bootstrap_servers)
        .set("group.id", &cfg.kafka_group_id)
        .set("client.id", "event-gateway")
        .set("enable.auto.commit", "true")
        .set("auto.commit.interval.ms", "1000")
        .set("enable.auto.offset.store", "false")
        .set("auto.offset.reset", &cfg.kafka_auto_offset_reset)
        // Incremental rebalancing: other partitions keep flowing while one moves.
        .set("partition.assignment.strategy", "cooperative-sticky")
        .set("session.timeout.ms", "10000")
        .create()
        .context("creating Kafka consumer")
}

fn dlt_producer(cfg: &GatewayConfig) -> anyhow::Result<Option<FutureProducer>> {
    if cfg.kafka_dlt_topic.is_empty() {
        return Ok(None);
    }
    let producer = ClientConfig::new()
        .set("bootstrap.servers", &cfg.kafka_bootstrap_servers)
        .set("client.id", "event-gateway-dlt")
        .set("message.timeout.ms", "5000")
        .create()
        .context("creating DLT producer")?;
    Ok(Some(producer))
}

/// Consume until cancelled. Returns an error only for unrecoverable setup
/// problems; transient broker errors are logged and retried by librdkafka.
pub async fn run(
    cfg: Arc<crate::config::GatewayConfig>,
    hub: Hub,
    stats: Arc<ConsumerStats>,
    cancel: CancellationToken,
) -> anyhow::Result<()> {
    let consumer = consumer(&cfg)?;
    let dlt = dlt_producer(&cfg)?;
    consumer
        .subscribe(&[&cfg.kafka_topic])
        .with_context(|| format!("subscribing to {}", cfg.kafka_topic))?;
    tracing::info!(topic = %cfg.kafka_topic, group = %cfg.kafka_group_id, "Kafka consumer started");

    loop {
        // `recv()` is cancel-safe: dropping it when the token wins loses nothing.
        let msg = tokio::select! {
            biased;
            () = cancel.cancelled() => break,
            msg = consumer.recv() => msg,
        };
        let msg = match msg {
            Ok(msg) => msg,
            Err(e) => {
                // Broker down, rebalance hiccup... librdkafka reconnects itself.
                tracing::warn!(error = %e, "Kafka receive error");
                metrics::counter!("gateway_kafka_errors_total").increment(1);
                tokio::time::sleep(Duration::from_millis(200)).await;
                continue;
            }
        };

        match CustomerEvent::from_json(msg.payload().unwrap_or_default()) {
            Ok(event) => {
                let now_ms = std::time::SystemTime::now()
                    .duration_since(std::time::UNIX_EPOCH)
                    .map_or(0, |d| d.as_millis() as u64);
                metrics::counter!("gateway_events_consumed_total", "type" => event.r#type.as_str())
                    .increment(1);
                stats.record_event(now_ms);
                // Hand off. This may wait (backpressure from the pusher), so
                // race it against shutdown. If shutdown wins, we skip the
                // offset store and the event is redelivered next time.
                tokio::select! {
                    biased;
                    () = cancel.cancelled() => break,
                    res = hub.publish(event) => res.context("hub closed")?,
                }
            }
            Err(e) => {
                handle_poison_pill(&msg, &e, dlt.as_ref(), &cfg.kafka_dlt_topic, &stats).await
            }
        }

        // Done with this record (published or dead-lettered): mark it for the next auto-commit.
        if let Err(e) = consumer.store_offset_from_message(&msg) {
            tracing::warn!(error = %e, "failed to store offset");
        }
    }

    // Flush stored offsets now instead of waiting for the next auto-commit tick.
    if let Err(e) = consumer.commit_consumer_state(CommitMode::Sync) {
        tracing::debug!(error = %e, "final commit skipped (nothing to commit?)");
    }
    tracing::info!("Kafka consumer stopped");
    Ok(())
}

/// A record we can't parse will never parse, no matter how often we retry.
/// Retrying would block the partition forever ("poison pill"). So: log it,
/// count it, park the original bytes on a dead-letter topic for a human, and
/// move on.
async fn handle_poison_pill(
    msg: &BorrowedMessage<'_>,
    error: &event_core::EventError,
    dlt: Option<&FutureProducer>,
    dlt_topic: &str,
    stats: &ConsumerStats,
) {
    stats
        .poison_pills
        .fetch_add(1, std::sync::atomic::Ordering::Relaxed);
    metrics::counter!("gateway_poison_pills_total").increment(1);
    tracing::warn!(
        partition = msg.partition(),
        offset = msg.offset(),
        %error,
        "poison pill, skipping"
    );
    let Some(producer) = dlt else { return };

    let reason = error.to_string();
    let origin = format!("{}/{}/{}", msg.topic(), msg.partition(), msg.offset());
    let headers = OwnedHeaders::new()
        .insert(Header {
            key: "x-exception-message",
            value: Some(reason.as_str()),
        })
        .insert(Header {
            key: "x-original-record",
            value: Some(origin.as_str()),
        });
    let mut record: FutureRecord<'_, [u8], [u8]> = FutureRecord::to(dlt_topic)
        .payload(msg.payload().unwrap_or_default())
        .headers(headers);
    if let Some(key) = msg.key() {
        record = record.key(key);
    }
    // Don't let a broken DLT block the live stream: bounded wait, then give up.
    if let Err((e, _)) = producer.send(record, Duration::from_secs(5)).await {
        tracing::error!(error = %e, "could not publish poison pill to DLT");
    }
}
