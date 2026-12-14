//! `event-gateway` binary.
//!
//! `#[tokio::main]` (multi-threaded runtime) hosts the Kafka consumer and the
//! gRPC pusher; actix-web starts its own worker threads (one single-threaded
//! runtime each) for HTTP. Both coexist happily in one process.

use anyhow::Context;
use event_gateway::GatewayConfig;
use tokio_util::sync::CancellationToken;

#[tokio::main]
async fn main() -> anyhow::Result<()> {
    let _telemetry =
        event_core::telemetry::init("event-gateway").context("initializing telemetry")?;
    let cfg: GatewayConfig = event_core::config::load().context("loading configuration")?;
    tracing::info!(
        http = %cfg.http_addr,
        kafka = %cfg.kafka_bootstrap_servers,
        analytics = %cfg.analytics_grpc_url,
        "starting event-gateway"
    );

    let cancel = CancellationToken::new();
    let running = event_gateway::start(cfg, cancel.clone()).await?;

    tokio::spawn({
        let cancel = cancel.clone();
        async move {
            event_core::shutdown::signal().await;
            cancel.cancel();
        }
    });

    running
        .wait()
        .await
        .context("event-gateway stopped with an error")?;
    tracing::info!("bye");
    Ok(())
}
