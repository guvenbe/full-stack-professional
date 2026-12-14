//! The HTTP side, built with **axum**.
//!
//! Why axum here when the gateway uses actix-web? tonic is built on the same
//! stack as axum (`hyper` + `tower`), runs on the same multi-threaded tokio
//! runtime, and shares middleware (`tower-http`'s CORS layer works for both).
//! Seeing both frameworks side by side is also half the lesson: the handler
//! style (extractors in, `impl IntoResponse` out) is nearly identical.

use std::{convert::Infallible, sync::Arc, time::Duration};

use axum::{
    Json, Router,
    extract::State,
    http::{HeaderValue, Method, StatusCode, header},
    response::{
        IntoResponse,
        sse::{Event, KeepAlive, Sse},
    },
    routing::get,
};
use event_core::StatsSnapshot;
use futures::{Stream, StreamExt};
use tokio_stream::wrappers::WatchStream;
use tokio_util::sync::CancellationToken;
use tower_http::cors::{AllowOrigin, CorsLayer};

use crate::actor::StatsHandle;

#[derive(Clone, Debug)]
pub struct HttpState {
    pub stats: StatsHandle,
    pub cancel: CancellationToken,
}

pub fn router(state: HttpState, cors_allowed_origins: &str) -> Router {
    Router::new()
        .route("/api/stats", get(get_stats))
        .route("/api/stats/stream", get(stream_stats))
        .route("/health", get(health))
        .route("/metrics", get(metrics))
        .layer(cors(cors_allowed_origins))
        .with_state(state)
}

/// The dashboard is served from another origin (dx serve on :8085), so the
/// browser asks permission (CORS) before letting JS read our responses.
fn cors(origins: &str) -> CorsLayer {
    let allow = if origins.trim() == "*" {
        AllowOrigin::any()
    } else {
        AllowOrigin::list(
            origins
                .split(',')
                .filter_map(|o| HeaderValue::from_str(o.trim()).ok()),
        )
    };
    CorsLayer::new()
        .allow_origin(allow)
        .allow_methods([Method::GET])
        .max_age(Duration::from_secs(3600))
}

/// `GET /api/stats`. `Json<Arc<T>>` works because serde's `rc` feature
/// implements `Serialize for Arc<T>`; no deep copy of the snapshot.
async fn get_stats(State(state): State<HttpState>) -> Json<Arc<StatsSnapshot>> {
    Json(state.stats.latest())
}

/// `GET /api/stats/stream`: Server-Sent Events, one `data:` line per snapshot.
///
/// `WatchStream` turns the watch channel into a `Stream` that yields the
/// current value immediately, then every new one. Slow clients simply skip
/// intermediate snapshots (watch keeps only the latest), which is exactly
/// right for "current state" data: there is no backlog to fall behind on.
async fn stream_stats(
    State(state): State<HttpState>,
) -> Sse<impl Stream<Item = Result<Event, Infallible>>> {
    metrics::counter!("analytics_sse_connections_total").increment(1);
    let stream = WatchStream::new(state.stats.subscribe())
        .map(|snapshot| {
            let json = serde_json::to_string(&*snapshot).unwrap_or_else(|_| "{}".into());
            Ok(Event::default().data(json))
        })
        // SSE responses never end on their own; without this, graceful
        // shutdown would wait for every open dashboard tab forever.
        .take_until(state.cancel.cancelled_owned());
    Sse::new(stream).keep_alive(KeepAlive::new().interval(Duration::from_secs(15)))
}

async fn health() -> impl IntoResponse {
    Json(serde_json::json!({ "status": "UP" }))
}

async fn metrics() -> impl IntoResponse {
    (
        StatusCode::OK,
        [(header::CONTENT_TYPE, "text/plain; version=0.0.4")],
        event_core::prometheus::render(),
    )
}
