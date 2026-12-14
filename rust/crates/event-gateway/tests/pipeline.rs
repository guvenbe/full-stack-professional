//! gateway -> analytics, both in-process, real gRPC in between, plus a
//! WebSocket subscriber watching the same events go by.

mod common;

use std::time::Duration;

use common::{next_json, token};
use event_analytics::AnalyticsConfig;
use event_core::{CustomerEvent, EventType, testing::eventually};
use event_gateway::GatewayConfig;
use tokio_tungstenite::connect_async;
use tokio_util::sync::CancellationToken;

#[tokio::test]
async fn events_reach_websockets_and_analytics() -> anyhow::Result<()> {
    let cancel = CancellationToken::new();
    let analytics = event_analytics::start(&AnalyticsConfig::for_tests(), cancel.clone()).await?;
    let gw = event_gateway::start(
        GatewayConfig {
            analytics_grpc_url: format!("http://{}", analytics.grpc_addr),
            ..GatewayConfig::for_tests()
        },
        cancel.clone(),
    )
    .await?;
    let (mut ws, _) =
        connect_async(format!("ws://{}/ws/events?token={}", gw.http_addr, token())).await?;

    const N: i64 = 300;
    let types = [
        EventType::CustomerRegistered,
        EventType::CustomerUpdated,
        EventType::CustomerDeleted,
    ];
    for i in 0..N {
        gw.hub
            .publish(CustomerEvent::new(types[i as usize % 3], i, "n", "e@x.io"))
            .await?;
    }

    for i in 0..N {
        assert_eq!(
            next_json(&mut ws).await["event"]["customerId"],
            i,
            "WS preserves order"
        );
    }
    let stats = analytics.stats.clone();
    let all_in = eventually(Duration::from_secs(5), async || {
        stats
            .fresh()
            .await
            .is_ok_and(|s| s.totals.total() == N as u64)
    })
    .await;
    assert!(all_in, "analytics saw {:?}", stats.fresh().await?.totals);
    let s = stats.fresh().await?;
    assert_eq!(
        (s.totals.registered, s.totals.updated, s.totals.deleted),
        (100, 100, 100)
    );
    assert!(
        (295..=305).contains(&s.unique_customers),
        "HLL estimate {}",
        s.unique_customers
    );

    cancel.cancel();
    gw.wait().await?;
    analytics.wait().await
}
