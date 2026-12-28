//! HTTP API tests: the router in-memory (tower `oneshot`, no socket) with an
//! insta JSON snapshot, plus SSE and CORS against a real bound server.

use std::time::Duration;

use axum::body::Body;
use axum::http::{Request, StatusCode};
use chrono::{TimeZone, Utc};
use event_analytics::{
    AnalyticsConfig, StatsHandle,
    actor::ActorOptions,
    http::{HttpState, router},
};
use event_core::{CustomerEvent, EventType, StatsSnapshot};
use futures::StreamExt;
use tokio_util::sync::CancellationToken;
use tower::ServiceExt; // for `oneshot`
use uuid::Uuid;

fn fixed_event(n: u128, t: EventType, customer_id: i64) -> CustomerEvent {
    CustomerEvent {
        event_id: Uuid::from_u128(n),
        r#type: t,
        customer_id,
        name: Some(format!("Customer {customer_id}")),
        email: Some(format!("c{customer_id}@amigoscode.com")),
        occurred_at: Utc.with_ymd_and_hms(2026, 12, 13, 10, 15, 30).unwrap(),
    }
}

#[tokio::test]
async fn stats_json_matches_snapshot() {
    let cancel = CancellationToken::new();
    let opts = ActorOptions {
        publish_every: Duration::from_millis(10),
        latest_events: 3,
        signup_minutes: 3,
        mailbox: 8,
    };
    let (stats, _task) = StatsHandle::spawn(opts, cancel.clone());
    stats
        .ingest(vec![
            fixed_event(1, EventType::CustomerRegistered, 1),
            fixed_event(2, EventType::CustomerRegistered, 2),
            fixed_event(3, EventType::CustomerUpdated, 1),
        ])
        .await
        .unwrap();
    stats
        .subscribe()
        .wait_for(|s| s.totals.total() == 3)
        .await
        .unwrap();

    let app = router(
        HttpState {
            stats,
            cancel: cancel.clone(),
        },
        "*",
    );
    let resp = app
        .oneshot(Request::get("/api/stats").body(Body::empty()).unwrap())
        .await
        .unwrap();
    assert_eq!(resp.status(), StatusCode::OK);
    let bytes = axum::body::to_bytes(resp.into_body(), 1 << 20)
        .await
        .unwrap();
    let json: serde_json::Value = serde_json::from_slice(&bytes).unwrap();

    // Redact the parts that depend on the wall clock; everything else is
    // compared with tests/snapshots/http_api__stats_json.snap.
    insta::assert_json_snapshot!("stats_json", json, {
        ".generatedAt" => "[now]",
        ".signupsPerMinute[].minute" => "[minute]",
        ".eventsPerSecond" => "[rate]",
    });
    cancel.cancel();
}

#[tokio::test]
async fn sse_stream_pushes_snapshots_and_cors_allows_the_dashboard() -> anyhow::Result<()> {
    let cancel = CancellationToken::new();
    let cfg = AnalyticsConfig {
        cors_allowed_origins: "http://localhost:8085".into(),
        ..AnalyticsConfig::for_tests()
    };
    let running = event_analytics::start(&cfg, cancel.clone()).await?;

    let resp = reqwest::Client::new()
        .get(format!("http://{}/api/stats/stream", running.http_addr))
        .header("Origin", "http://localhost:8085")
        .send()
        .await?;
    assert_eq!(resp.headers()["content-type"], "text/event-stream");
    assert_eq!(
        resp.headers()["access-control-allow-origin"],
        "http://localhost:8085"
    );

    // Ingest after subscribing; a later SSE frame must reflect it.
    running
        .stats
        .ingest(vec![fixed_event(9, EventType::CustomerDeleted, 9)])
        .await?;

    let mut body = resp.bytes_stream();
    let mut buf = String::new();
    let found = tokio::time::timeout(Duration::from_secs(3), async {
        while let Some(chunk) = body.next().await {
            buf.push_str(&String::from_utf8_lossy(&chunk?));
            // SSE frames end with a blank line; parse each complete `data:` line.
            while let Some(end) = buf.find("\n\n") {
                let frame: String = buf.drain(..end + 2).collect();
                if let Some(json) = frame.trim().strip_prefix("data:") {
                    let snap: StatsSnapshot = serde_json::from_str(json.trim())?;
                    if snap.totals.deleted == 1 {
                        return anyhow::Ok(snap);
                    }
                }
            }
        }
        anyhow::bail!("stream ended")
    })
    .await??;
    assert_eq!(found.latest[0].customer_id, 9);

    // A foreign origin gets no CORS grant.
    let evil = reqwest::Client::new()
        .get(format!("http://{}/api/stats", running.http_addr))
        .header("Origin", "https://evil.example")
        .send()
        .await?;
    assert!(evil.headers().get("access-control-allow-origin").is_none());

    // Graceful shutdown must not hang on the open SSE connection.
    drop(body);
    cancel.cancel();
    tokio::time::timeout(Duration::from_secs(5), running.wait()).await??;
    Ok(())
}

#[tokio::test]
async fn health_and_metrics() {
    let cancel = CancellationToken::new();
    let running = event_analytics::start(&AnalyticsConfig::for_tests(), cancel.clone())
        .await
        .unwrap();
    running
        .stats
        .ingest(vec![fixed_event(1, EventType::CustomerUpdated, 1)])
        .await
        .unwrap();
    let base = format!("http://{}", running.http_addr);
    let health: serde_json::Value = reqwest::get(format!("{base}/health"))
        .await
        .unwrap()
        .json()
        .await
        .unwrap();
    assert_eq!(health["status"], "UP");
    let metrics = reqwest::get(format!("{base}/metrics"))
        .await
        .unwrap()
        .text()
        .await
        .unwrap();
    assert!(
        metrics.contains("analytics_events_ingested_total"),
        "{metrics}"
    );
    cancel.cancel();
    running.wait().await.unwrap();
}
