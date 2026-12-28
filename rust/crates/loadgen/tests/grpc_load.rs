//! loadgen's gRPC target against an in-process analytics server.

use std::{sync::Arc, time::Duration};

use event_analytics::AnalyticsConfig;
use loadgen::{
    driver::{LoadPlan, drive},
    target::GrpcTarget,
};
use tokio_util::sync::CancellationToken;

#[tokio::test]
async fn grpc_load_is_fully_acked_and_counted() -> anyhow::Result<()> {
    let cancel = CancellationToken::new();
    let analytics = event_analytics::start(&AnalyticsConfig::for_tests(), cancel.clone()).await?;
    let target = Arc::new(GrpcTarget::connect(&format!("http://{}", analytics.grpc_addr)).await?);

    let plan = LoadPlan {
        rate: 20_000,
        duration: Duration::from_millis(500),
        tick: Duration::from_millis(10),
        max_in_flight: 64,
        customers: 5_000,
        tag: Arc::from("it"),
    };
    let report = drive(target, &plan).await;
    assert!(report.sent >= 9_000, "sent only {}", report.sent);
    assert_eq!(report.acked, report.sent);
    assert_eq!(report.failed, 0);
    assert!(!report.ack_latency.is_empty());

    let snap = analytics.stats.fresh().await?;
    assert_eq!(snap.totals.total(), report.sent);
    assert_eq!(snap.latest[0].name.as_deref(), Some("it"));

    cancel.cancel();
    analytics.wait().await
}
