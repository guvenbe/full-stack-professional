//! # event-gateway
//!
//! A real-time proxy: consumes customer events from Kafka and pushes them
//!
//! * to browsers over **WebSocket** (`/ws/events`) and **SSE** (`/sse/events`),
//! * to **event-analytics** over a batched gRPC bidi stream.
//!
//! ```text
//!  Kafka ─► kafka::run ─► Hub ─┬─ broadcast ─► ws/sse sessions (actix workers)
//!                              └─ mpsc ──────► pusher::run ─► gRPC ─► analytics
//! ```
//!
//! Everything is started by [`start`] and supervised by a `JoinSet`; one
//! `CancellationToken` stops it all gracefully.

pub mod auth;
pub mod config;
pub mod error;
pub mod http;
pub mod hub;
pub mod kafka;
pub mod pusher;
pub mod sse;
pub mod state;
pub mod ws;

use std::{net::SocketAddr, sync::Arc};

use actix_web::web;
use anyhow::Context;
use event_core::auth::JwtValidator;
use tokio::{
    sync::{Semaphore, mpsc},
    task::JoinSet,
};
use tokio_util::sync::CancellationToken;

pub use config::GatewayConfig;
pub use hub::Hub;

#[derive(Debug)]
pub struct RunningGateway {
    pub http_addr: SocketAddr,
    pub hub: Hub,
    tasks: JoinSet<anyhow::Result<()>>,
    cancel: CancellationToken,
}

/// Wire everything together and start it. Returns as soon as the HTTP port
/// is bound.
pub async fn start(
    cfg: GatewayConfig,
    cancel: CancellationToken,
) -> anyhow::Result<RunningGateway> {
    event_core::prometheus::handle(); // install the recorder before any metric is touched
    let cfg = Arc::new(cfg);
    let jwt = Arc::new(JwtValidator::new(&cfg.jwt_secret).context("JWT_SECRET is not usable")?);

    let mut tasks = JoinSet::new();

    // Analytics push queue (optional).
    let push_tx = if cfg.analytics_grpc_url.is_empty() {
        tracing::warn!("ANALYTICS_GRPC_URL is empty: events will not be pushed to analytics");
        None
    } else {
        let (tx, rx) = mpsc::channel(cfg.push_queue_capacity.max(1));
        tasks.spawn(pusher::run(
            pusher::PusherConfig::from(&*cfg),
            rx,
            cancel.clone(),
        ));
        Some(tx)
    };
    let hub = Hub::new(cfg.broadcast_capacity, push_tx);
    let stats = Arc::new(state::ConsumerStats::default());

    if cfg.kafka_enabled {
        tasks.spawn(kafka::run(
            cfg.clone(),
            hub.clone(),
            stats.clone(),
            cancel.clone(),
        ));
    }

    let state = web::Data::new(state::AppState {
        hub: hub.clone(),
        jwt,
        clients: Arc::new(Semaphore::new(cfg.max_clients)),
        cancel: cancel.clone(),
        config: cfg.clone(),
        stats,
    });

    let listener = std::net::TcpListener::bind(&cfg.http_addr)
        .with_context(|| format!("binding HTTP on {}", cfg.http_addr))?;
    let http_addr = listener.local_addr()?;
    let server = http::build_server(state, listener).context("building HTTP server")?;
    let handle = server.handle();
    tasks.spawn(async move { server.await.context("HTTP server failed") });
    // Translate our token into actix's graceful stop. `stop(true)` = stop
    // accepting, let in-flight requests finish (up to shutdown_timeout).
    let stop_on_cancel = cancel.clone();
    tasks.spawn(async move {
        stop_on_cancel.cancelled().await;
        handle.stop(true).await;
        Ok(())
    });

    tracing::info!(%http_addr, kafka = cfg.kafka_enabled, analytics = %cfg.analytics_grpc_url, "event-gateway listening");
    Ok(RunningGateway {
        http_addr,
        hub,
        tasks,
        cancel,
    })
}

impl RunningGateway {
    /// Supervise: wait for all tasks; the first failure cancels the rest.
    pub async fn wait(mut self) -> anyhow::Result<()> {
        let mut first_error = None;
        while let Some(joined) = self.tasks.join_next().await {
            if let Err(e) = joined.map_err(anyhow::Error::from).and_then(|r| r) {
                tracing::error!(error = ?e, "task failed, shutting down");
                self.cancel.cancel();
                first_error.get_or_insert(e);
            }
        }
        first_error.map_or(Ok(()), Err)
    }
}
