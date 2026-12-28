//! Gateway end-to-end over real sockets: a real actix server on an ephemeral
//! port, a real WebSocket client (tokio-tungstenite) and a real HTTP client
//! (reqwest) for SSE. Kafka is switched off; the test publishes into the hub
//! directly, exactly where the Kafka consumer would.

mod common;

use std::time::Duration;

use common::{next_json, token};
use event_core::{CustomerEvent, EventType};
use event_gateway::GatewayConfig;
use futures::StreamExt;
use tokio_tungstenite::{
    connect_async,
    tungstenite::{self, Message, client::IntoClientRequest, protocol::frame::coding::CloseCode},
};
use tokio_util::sync::CancellationToken;

#[tokio::test]
async fn websocket_client_receives_events_with_query_token() -> anyhow::Result<()> {
    let cancel = CancellationToken::new();
    let gw = event_gateway::start(GatewayConfig::for_tests(), cancel.clone()).await?;

    let url = format!("ws://{}/ws/events?token={}", gw.http_addr, token());
    let (mut ws, resp) = connect_async(url).await?;
    assert_eq!(resp.status(), 101);

    // The subscription is registered inside the upgrade handler, which ran
    // before the 101 reached us, so this publish cannot be missed.
    gw.hub
        .publish(CustomerEvent::new(
            EventType::CustomerRegistered,
            7,
            "Jamila",
            "j@x.io",
        ))
        .await?;
    let frame = next_json(&mut ws).await;
    assert_eq!(frame["kind"], "event");
    assert_eq!(frame["event"]["customerId"], 7);
    assert_eq!(frame["event"]["type"], "CUSTOMER_REGISTERED");

    cancel.cancel();
    gw.wait().await
}

#[tokio::test]
async fn websocket_subprotocol_auth_is_echoed_back() -> anyhow::Result<()> {
    let cancel = CancellationToken::new();
    let gw = event_gateway::start(GatewayConfig::for_tests(), cancel.clone()).await?;

    // What a browser does with `new WebSocket(url, ["bearer", jwt])`.
    let mut req = format!("ws://{}/ws/events", gw.http_addr).into_client_request()?;
    req.headers_mut().insert(
        "Sec-WebSocket-Protocol",
        format!("bearer, {}", token()).parse()?,
    );
    let (mut ws, resp) = connect_async(req).await?;
    assert_eq!(resp.headers()["sec-websocket-protocol"], "bearer");

    gw.hub
        .publish(CustomerEvent::new(
            EventType::CustomerDeleted,
            8,
            "Ana",
            "a@x.io",
        ))
        .await?;
    assert_eq!(
        next_json(&mut ws).await["event"]["type"],
        "CUSTOMER_DELETED"
    );

    cancel.cancel();
    gw.wait().await
}

#[tokio::test]
async fn rejects_missing_and_forged_tokens_with_401() -> anyhow::Result<()> {
    let cancel = CancellationToken::new();
    let gw = event_gateway::start(GatewayConfig::for_tests(), cancel.clone()).await?;

    let forged =
        event_core::auth::issue_token("an_attacker_secret_that_is_long_enough_!!", "eve", &[], 60);
    for url in [
        format!("ws://{}/ws/events", gw.http_addr),
        format!("ws://{}/ws/events?token={forged}", gw.http_addr),
    ] {
        match connect_async(url).await {
            Err(tungstenite::Error::Http(resp)) => assert_eq!(resp.status(), 401),
            other => panic!("expected HTTP 401, got {other:?}"),
        }
    }
    cancel.cancel();
    gw.wait().await
}

#[tokio::test]
async fn sheds_load_with_503_when_full() -> anyhow::Result<()> {
    let cancel = CancellationToken::new();
    let gw = event_gateway::start(
        GatewayConfig {
            max_clients: 1,
            ..GatewayConfig::for_tests()
        },
        cancel.clone(),
    )
    .await?;
    let url = format!("ws://{}/ws/events?token={}", gw.http_addr, token());

    let (first, _) = connect_async(&url).await?;
    match connect_async(&url).await {
        Err(tungstenite::Error::Http(resp)) => {
            assert_eq!(resp.status(), 503);
            assert_eq!(resp.headers()["retry-after"], "5");
        }
        other => panic!("expected 503, got {other:?}"),
    }

    // Closing the first client frees its permit (RAII), so a new one fits.
    drop(first);
    let ok = event_core::testing::eventually(Duration::from_secs(3), async || {
        connect_async(&url).await.is_ok()
    })
    .await;
    assert!(ok, "slot was never released");

    cancel.cancel();
    gw.wait().await
}

#[tokio::test]
async fn graceful_shutdown_sends_close_going_away() -> anyhow::Result<()> {
    let cancel = CancellationToken::new();
    let gw = event_gateway::start(GatewayConfig::for_tests(), cancel.clone()).await?;
    let (mut ws, _) =
        connect_async(format!("ws://{}/ws/events?token={}", gw.http_addr, token())).await?;

    cancel.cancel();
    let close = tokio::time::timeout(Duration::from_secs(5), async {
        while let Some(msg) = ws.next().await {
            if let Ok(Message::Close(frame)) = msg {
                return frame;
            }
        }
        None
    })
    .await?;
    assert_eq!(close.map(|f| f.code), Some(CloseCode::Away));
    tokio::time::timeout(Duration::from_secs(10), gw.wait()).await?
}

#[tokio::test]
async fn sse_streams_the_same_events() -> anyhow::Result<()> {
    let cancel = CancellationToken::new();
    let gw = event_gateway::start(GatewayConfig::for_tests(), cancel.clone()).await?;

    let resp = reqwest::Client::new()
        .get(format!("http://{}/sse/events", gw.http_addr))
        .bearer_auth(token())
        .send()
        .await?;
    assert_eq!(resp.status(), 200);
    assert_eq!(resp.headers()["content-type"], "text/event-stream");
    let mut body = resp.bytes_stream();

    // Wait for the ": connected" preamble, so we know we're subscribed.
    let first = body.next().await.expect("preamble")?;
    assert!(String::from_utf8_lossy(&first).contains("connected"));

    gw.hub
        .publish(CustomerEvent::new(
            EventType::CustomerUpdated,
            3,
            "Bo",
            "b@x.io",
        ))
        .await?;
    let mut buf = String::new();
    let json = tokio::time::timeout(Duration::from_secs(5), async {
        while let Some(chunk) = body.next().await {
            buf.push_str(&String::from_utf8_lossy(&chunk.unwrap()));
            if let Some(start) = buf.find("data: ")
                && let Some(len) = buf[start..].find("\n\n")
            {
                return buf[start + 6..start + len].to_owned();
            }
        }
        panic!("stream ended")
    })
    .await?;
    let frame: serde_json::Value = serde_json::from_str(&json)?;
    assert_eq!(frame["event"]["customerId"], 3);

    // Unauthenticated SSE is refused like WS.
    let anon = reqwest::get(format!("http://{}/sse/events", gw.http_addr)).await?;
    assert_eq!(anon.status(), 401);

    drop(body);
    cancel.cancel();
    gw.wait().await
}

#[tokio::test]
async fn health_reports_subscribers() -> anyhow::Result<()> {
    let cancel = CancellationToken::new();
    let gw = event_gateway::start(GatewayConfig::for_tests(), cancel.clone()).await?;
    let (_ws, _) =
        connect_async(format!("ws://{}/ws/events?token={}", gw.http_addr, token())).await?;
    let health: serde_json::Value = reqwest::get(format!("http://{}/health", gw.http_addr))
        .await?
        .json()
        .await?;
    assert_eq!(health["status"], "UP");
    assert_eq!(health["subscribers"], 1);
    assert_eq!(health["kafka"]["enabled"], false);
    cancel.cancel();
    gw.wait().await
}
