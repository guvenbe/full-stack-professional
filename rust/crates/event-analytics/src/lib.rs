//! # event-analytics
//!
//! Receives batches of events from the gateway over a gRPC bidi stream,
//! keeps sliding-window aggregates, and serves them as JSON and SSE.
//!
//! ```text
//!            gRPC :50051                         HTTP :8084
//! gateway ──EventBatch──► IngestService ──► actor ──watch──► /api/stats, /api/stats/stream
//!         ◄────Ack──────                   (Aggregator)      /health, /metrics
//! ```

pub mod actor;
pub mod aggregator;
pub mod config;
pub mod grpc;
pub mod http;
pub mod window;

use std::{net::SocketAddr, time::Duration};

use anyhow::Context;
use events_proto::event_ingest_server::EventIngestServer;
use tokio::{net::TcpListener, task::JoinSet};
use tokio_stream::wrappers::TcpListenerStream;
use tokio_util::sync::CancellationToken;

pub use actor::StatsHandle;
pub use config::AnalyticsConfig;

/// A started service: where it listens, a handle to its state, and the
/// supervised tasks.
#[derive(Debug)]
pub struct RunningAnalytics {
    pub stats: StatsHandle,
    pub grpc_addr: SocketAddr,
    pub http_addr: SocketAddr,
    tasks: JoinSet<anyhow::Result<()>>,
    cancel: CancellationToken,
}

/// Bind both listeners and start serving. Returns once the ports are bound,
/// so tests can connect immediately (no "sleep and hope").
pub async fn start(
    cfg: &AnalyticsConfig,
    cancel: CancellationToken,
) -> anyhow::Result<RunningAnalytics> {
    // Install the Prometheus recorder *before* anything records a metric:
    // `metrics` macros called before a recorder exists go to a no-op sink.
    event_core::prometheus::handle();
    let grpc_listener = TcpListener::bind(&cfg.grpc_addr)
        .await
        .with_context(|| format!("binding gRPC on {}", cfg.grpc_addr))?;
    let http_listener = TcpListener::bind(&cfg.http_addr)
        .await
        .with_context(|| format!("binding HTTP on {}", cfg.http_addr))?;
    let grpc_addr = grpc_listener.local_addr()?;
    let http_addr = http_listener.local_addr()?;

    let (stats, actor) = StatsHandle::spawn(
        actor::ActorOptions {
            publish_every: Duration::from_millis(cfg.snapshot_interval_ms.max(1)),
            latest_events: cfg.latest_events,
            signup_minutes: cfg.signup_minutes,
            mailbox: 1024,
        },
        cancel.child_token(),
    );

    // JoinSet: a collection of tasks we can await as they finish. It's our
    // tiny supervisor: if one task dies, `wait()` notices and stops the rest.
    let mut tasks = JoinSet::new();

    let grpc_svc = EventIngestServer::new(grpc::IngestService::new(stats.clone()))
        .max_decoding_message_size(16 * 1024 * 1024);
    let grpc_cancel = cancel.clone();
    tasks.spawn(async move {
        tonic::transport::Server::builder()
            .http2_keepalive_interval(Some(Duration::from_secs(20)))
            .add_service(grpc_svc)
            .serve_with_incoming_shutdown(
                TcpListenerStream::new(grpc_listener),
                grpc_cancel.cancelled_owned(),
            )
            .await
            .context("gRPC server failed")
    });

    let app = http::router(
        http::HttpState {
            stats: stats.clone(),
            cancel: cancel.clone(),
        },
        &cfg.cors_allowed_origins,
    );
    let http_cancel = cancel.clone();
    tasks.spawn(async move {
        axum::serve(http_listener, app)
            .with_graceful_shutdown(http_cancel.cancelled_owned())
            .await
            .context("HTTP server failed")
    });

    tasks.spawn(async move { actor.await.context("analytics actor panicked") });

    tracing::info!(%grpc_addr, %http_addr, "event-analytics listening");
    Ok(RunningAnalytics {
        stats,
        grpc_addr,
        http_addr,
        tasks,
        cancel,
    })
}

impl RunningAnalytics {
    /// Wait until every task has finished. The first failure cancels the
    /// others (fail fast: half a service is worse than a restarted one).
    pub async fn wait(mut self) -> anyhow::Result<()> {
        let mut first_error = None;
        while let Some(joined) = self.tasks.join_next().await {
            let result = joined.map_err(anyhow::Error::from).and_then(|r| r);
            if let Err(e) = result {
                tracing::error!(error = ?e, "task failed, shutting down");
                self.cancel.cancel();
                first_error.get_or_insert(e);
            }
        }
        first_error.map_or(Ok(()), Err)
    }
}
