//! `GET /sse/events`: the same feed as Server-Sent Events.
//!
//! SSE is "HTTP response that never ends": `text/event-stream`, one
//! `data: ...\n\n` block per message. One-way (server -> client), works over
//! plain HTTP/1.1 and HTTP/2, passes most proxies, and the browser's
//! `EventSource` reconnects automatically. If you don't need client -> server
//! messages, it's often the simpler choice than WebSockets.

use std::{convert::Infallible, time::Duration};

use actix_web::{HttpRequest, HttpResponse, get, http::header, web};
use bytes::Bytes;
use tokio::sync::broadcast::error::RecvError;

use crate::{
    auth::extract_token,
    error::ApiError,
    hub,
    state::{AppState, GaugeGuard},
};

#[get("/sse/events")]
pub async fn sse_events(
    req: HttpRequest,
    state: web::Data<AppState>,
) -> Result<HttpResponse, ApiError> {
    let (token, _) =
        extract_token(&req).ok_or(ApiError::Unauthorized(event_core::auth::AuthError::Missing))?;
    state.jwt.validate(&token)?;
    let permit = state
        .clients
        .clone()
        .try_acquire_owned()
        .map_err(|_| ApiError::Overloaded)?;

    let mut frames = state.hub.subscribe();
    let cancel = state.cancel.clone();

    // `stream!` turns a loop with `yield` into a `Stream`. The generated
    // state machine owns `frames`, `permit` and `cancel`, so they live exactly
    // as long as the HTTP response: when the client disconnects, actix drops
    // the stream, which drops the permit (slot freed) and the receiver.
    let body = async_stream::stream! {
        let _permit = permit;
        // Decrements on drop, even when the client vanishes mid-stream and
        // the code after the loop never runs.
        let _gauge = GaugeGuard::new("gateway_sse_clients");
        // Tell EventSource to wait 2 s before reconnecting, and flush headers now.
        yield Ok::<_, Infallible>(Bytes::from_static(b"retry: 2000\n: connected\n\n"));
        let mut keepalive = tokio::time::interval(Duration::from_secs(15));
        keepalive.tick().await; // the first tick is immediate; skip it
        loop {
            tokio::select! {
                biased;
                () = cancel.cancelled() => break,
                frame = frames.recv() => match frame {
                    Ok(frame) => {
                        // Three chunks instead of one formatted String: the
                        // JSON in the middle is the shared, refcounted Bytes.
                        yield Ok(Bytes::from_static(b"data: "));
                        yield Ok(frame.into_bytes());
                        yield Ok(Bytes::from_static(b"\n\n"));
                    }
                    Err(RecvError::Lagged(missed)) => {
                        metrics::counter!("gateway_broadcast_lagged_total").increment(missed);
                        yield Ok(Bytes::from(format!("data: {}\n\n", &*hub::resync_frame(missed))));
                    }
                    Err(RecvError::Closed) => break,
                },
                // Comment lines keep idle proxies from closing the connection.
                _ = keepalive.tick() => yield Ok(Bytes::from_static(b": keep-alive\n\n")),
            }
        }
    };

    Ok(HttpResponse::Ok()
        .content_type("text/event-stream")
        .insert_header((header::CACHE_CONTROL, "no-cache"))
        // nginx buffers responses by default, which would batch our "real-time" events
        .insert_header(("X-Accel-Buffering", "no"))
        .streaming(body))
}
