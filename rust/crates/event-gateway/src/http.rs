//! Route table, `/health`, `/metrics`, and the actix `HttpServer` builder.

use std::sync::atomic::Ordering;

use actix_cors::Cors;
use actix_web::{App, HttpResponse, HttpServer, Responder, dev::Server, get, web};

use crate::{sse, state::AppState, ws};

#[get("/health")]
async fn health(state: web::Data<AppState>) -> impl Responder {
    let s = &state.stats;
    HttpResponse::Ok().json(serde_json::json!({
        "status": "UP",
        "subscribers": state.hub.subscribers(),
        "availableClientSlots": state.clients.available_permits(),
        "kafka": {
            "enabled": state.config.kafka_enabled,
            "consumed": s.consumed.load(Ordering::Relaxed),
            "poisonPills": s.poison_pills.load(Ordering::Relaxed),
            "lastEventUnixMs": s.last_event_unix_ms.load(Ordering::Relaxed),
        }
    }))
}

#[get("/metrics")]
async fn metrics() -> impl Responder {
    HttpResponse::Ok()
        .content_type("text/plain; version=0.0.4")
        .body(event_core::prometheus::render())
}

/// The route table, reusable by `actix_web::test` in tests.
pub fn routes(cfg: &mut web::ServiceConfig) {
    cfg.service(ws::ws_events)
        .service(sse::sse_events)
        .service(health)
        .service(metrics);
}

fn cors(origins: &str) -> Cors {
    let cors = Cors::default()
        .allowed_methods(["GET"])
        .allow_any_header()
        .max_age(3600);
    if origins.trim() == "*" {
        cors.allow_any_origin()
    } else {
        origins
            .split(',')
            .map(str::trim)
            .fold(cors, |c, o| c.allowed_origin(o))
    }
}

/// Build (but don't start) the server on an already-bound listener. Binding
/// first lets tests use port 0 and learn the real port before connecting.
pub fn build_server(
    state: web::Data<AppState>,
    listener: std::net::TcpListener,
) -> std::io::Result<Server> {
    let workers = match state.config.http_workers {
        0 => std::thread::available_parallelism().map_or(2, |n| n.get()),
        n => n,
    };
    let origins = state.config.cors_allowed_origins.clone();
    // The closure runs once per worker thread: each worker gets its own App
    // (and its own single-threaded runtime) sharing `state` through an Arc.
    let server = HttpServer::new(move || {
        App::new()
            .app_data(state.clone())
            .wrap(cors(&origins))
            .configure(routes)
    })
    .listen(listener)?
    .workers(workers)
    // We own signal handling (CancellationToken), so actix must not.
    .disable_signals()
    // Graceful stop waits at most this long for in-flight requests.
    .shutdown_timeout(5)
    .run();
    Ok(server)
}
