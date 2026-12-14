//! The whole pipeline against a REAL Kafka broker in Docker (testcontainers).
//!
//! ```text
//! test producer ──JSON──► Kafka (apache/kafka:4.4.0) ──► gateway ──► WebSocket client
//!                                                          │
//!                                                          └─gRPC─► analytics
//! ```
//!
//! Needs a Docker daemon. The broker's data dir is a tmpfs mount, so nothing
//! is written to Docker's disk and the container vanishes when the test ends.

mod common;

use std::{collections::HashSet, time::Duration};

use common::{next_json, token};
use event_analytics::AnalyticsConfig;
use event_core::testing::eventually;
use event_gateway::GatewayConfig;
use rdkafka::{
    ClientConfig, Message,
    admin::{AdminClient, AdminOptions, NewTopic, TopicReplication},
    client::DefaultClientContext,
    consumer::{Consumer, StreamConsumer},
    message::Headers,
    producer::{FutureProducer, FutureRecord},
};
use testcontainers::{ImageExt, core::Mount, runners::AsyncRunner};
use testcontainers_modules::kafka::apache::{KAFKA_PORT, Kafka};
use tokio_tungstenite::connect_async;
use tokio_util::sync::CancellationToken;

const TOPIC: &str = "customer.events";
const DLT: &str = "customer.events.gateway.DLT";

/// JSON shaped exactly like the backend's outbox payload, keys in JSONB order.
fn backend_json(event_id: uuid::Uuid, customer_id: i64, kind: &str) -> String {
    format!(
        r#"{{"name": "Customer {customer_id}", "type": "{kind}", "email": "c{customer_id}@amigoscode.com", "eventId": "{event_id}", "customerId": {customer_id}, "occurredAt": "{}"}}"#,
        chrono::Utc::now().to_rfc3339_opts(chrono::SecondsFormat::Micros, true)
    )
}

#[tokio::test]
async fn kafka_to_websocket_and_analytics_with_dead_lettering() -> anyhow::Result<()> {
    // 1. Broker. `with_jvm_image` = apache/kafka (not -native); pin the tag we
    //    already have locally so nothing gets pulled.
    let kafka = Kafka::default()
        .with_jvm_image()
        .with_tag("4.4.0")
        .with_env_var("KAFKA_LOG_DIRS", "/tmp/kraft-combined-logs")
        .with_env_var("KAFKA_GROUP_INITIAL_REBALANCE_DELAY_MS", "0")
        .with_mount(
            Mount::tmpfs_mount("/tmp/kraft-combined-logs")
                .with_mode(0o1777)
                .with_size("256m"),
        )
        // the JVM's GC log goes to /opt/kafka/logs, which this image doesn't ship
        .with_mount(
            Mount::tmpfs_mount("/opt/kafka/logs")
                .with_mode(0o1777)
                .with_size("64m"),
        )
        .start()
        .await?;
    let bootstrap = format!("127.0.0.1:{}", kafka.get_host_port_ipv4(KAFKA_PORT).await?);

    // 2. Topics up front (3 partitions, like the compose broker).
    let admin: AdminClient<DefaultClientContext> = ClientConfig::new()
        .set("bootstrap.servers", &bootstrap)
        .create()?;
    admin
        .create_topics(
            &[
                NewTopic::new(TOPIC, 3, TopicReplication::Fixed(1)),
                NewTopic::new(DLT, 1, TopicReplication::Fixed(1)),
            ],
            &AdminOptions::new(),
        )
        .await?;

    // 3. Analytics + gateway, in-process.
    let cancel = CancellationToken::new();
    let analytics = event_analytics::start(&AnalyticsConfig::for_tests(), cancel.clone()).await?;
    let gw = event_gateway::start(
        GatewayConfig {
            kafka_enabled: true,
            kafka_bootstrap_servers: bootstrap.clone(),
            kafka_auto_offset_reset: "earliest".into(),
            kafka_group_id: format!("event-gateway-test-{}", uuid::Uuid::new_v4()),
            analytics_grpc_url: format!("http://{}", analytics.grpc_addr),
            ..GatewayConfig::for_tests()
        },
        cancel.clone(),
    )
    .await?;
    let (mut ws, _) =
        connect_async(format!("ws://{}/ws/events?token={}", gw.http_addr, token())).await?;

    // 4. Produce 30 good events and one poison pill, keyed by customerId like the backend.
    let producer: FutureProducer = ClientConfig::new()
        .set("bootstrap.servers", &bootstrap)
        .create()?;
    let kinds = [
        "CUSTOMER_REGISTERED",
        "CUSTOMER_UPDATED",
        "CUSTOMER_DELETED",
    ];
    let mut expected = HashSet::new();
    for i in 0..30i64 {
        let id = uuid::Uuid::new_v4();
        expected.insert(id.to_string());
        let (key, payload) = (i.to_string(), backend_json(id, i, kinds[i as usize % 3]));
        producer
            .send(
                FutureRecord::to(TOPIC).key(&key).payload(&payload),
                Duration::from_secs(5),
            )
            .await
            .map_err(|(e, _)| e)?;
    }
    producer
        .send(
            FutureRecord::to(TOPIC)
                .key("666")
                .payload("{this is not json"),
            Duration::from_secs(5),
        )
        .await
        .map_err(|(e, _)| e)?;

    // 5a. The WebSocket client sees every good event (order is per partition only).
    let mut seen = HashSet::new();
    while seen.len() < expected.len() {
        let frame = next_json(&mut ws).await;
        if frame["kind"] == "event" {
            seen.insert(frame["event"]["eventId"].as_str().unwrap().to_owned());
        }
    }
    assert_eq!(seen, expected);

    // 5b. Analytics counted them.
    let stats = analytics.stats.clone();
    assert!(
        eventually(Duration::from_secs(10), async || stats
            .fresh()
            .await
            .is_ok_and(|s| s.totals.total() == 30))
        .await,
        "analytics totals: {:?}",
        stats.fresh().await?.totals
    );

    // 5c. The poison pill was parked on the DLT with the reason in a header.
    let dlt: StreamConsumer = ClientConfig::new()
        .set("bootstrap.servers", &bootstrap)
        .set("group.id", "dlt-inspector")
        .set("auto.offset.reset", "earliest")
        .create()?;
    dlt.subscribe(&[DLT])?;
    let parked = tokio::time::timeout(Duration::from_secs(20), dlt.recv()).await??;
    assert_eq!(parked.payload(), Some(&b"{this is not json"[..]));
    assert_eq!(parked.key(), Some(&b"666"[..]));
    let reason = parked
        .headers()
        .and_then(|h| h.iter().find(|h| h.key == "x-exception-message"))
        .and_then(|h| h.value)
        .map(|v| String::from_utf8_lossy(v).into_owned());
    assert!(reason.is_some_and(|r| r.contains("not a valid CustomerEvent")));

    let health: serde_json::Value = reqwest::get(format!("http://{}/health", gw.http_addr))
        .await?
        .json()
        .await?;
    assert_eq!(health["kafka"]["consumed"], 30);
    assert_eq!(health["kafka"]["poisonPills"], 1);

    cancel.cancel();
    gw.wait().await?;
    analytics.wait().await
}
