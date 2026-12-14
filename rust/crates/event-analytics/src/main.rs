//! `event-analytics` binary: config -> telemetry -> start -> wait for signal.

use anyhow::Context;
use event_analytics::AnalyticsConfig;
use tokio_util::sync::CancellationToken;

#[tokio::main]
async fn main() -> anyhow::Result<()> {
    let _telemetry =
        event_core::telemetry::init("event-analytics").context("initializing telemetry")?;
    let cfg: AnalyticsConfig = event_core::config::load().context("loading configuration")?;
    tracing::info!(?cfg, "starting event-analytics");

    let cancel = CancellationToken::new();
    let running = event_analytics::start(&cfg, cancel.clone()).await?;

    // One task turns SIGINT/SIGTERM into a cancellation everyone observes.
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
        .context("event-analytics stopped with an error")?;
    tracing::info!("bye");
    Ok(())
}
