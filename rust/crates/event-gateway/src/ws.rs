//! `GET /ws/events`: WebSocket fan-out with `actix-ws`.
//!
//! actix-ws gives us a plain `Session` (to send) and a `MessageStream` (to
//! receive), no actor framework required. Each connection becomes one async
//! task running a `select!` loop over four event sources:
//!
//! ```text
//!  cancel token ─┐
//!  heartbeat  ───┼──► select! ──► send ping / close idle / forward frame / answer client
//!  client msgs ──┤
//!  hub frames ───┘
//! ```
//!
//! **Cancellation safety.** `select!` polls all branches and *drops* the
//! losers. That's only correct if dropping a half-finished future loses
//! nothing. `broadcast::Receiver::recv`, `MessageStream::recv`,
//! `Interval::tick` and `CancellationToken::cancelled` are all documented
//! cancel-safe: their state lives in the receiver, not in the future. Something
//! like `read_exact` into a local buffer would NOT be, and would need to be
//! pinned outside the loop.

use std::time::{Duration, Instant};

use actix_web::{HttpRequest, HttpResponse, get, http::header, web};
use actix_ws::{CloseCode, CloseReason, Message, MessageStream, Session};
use tokio::sync::{OwnedSemaphorePermit, broadcast, broadcast::error::RecvError};
use tokio_util::sync::CancellationToken;

use crate::{
    auth::{BEARER_PROTOCOL, TokenSource, extract_token},
    error::ApiError,
    hub::{self, Frame},
    state::AppState,
};

#[get("/ws/events")]
pub async fn ws_events(
    req: HttpRequest,
    body: web::Payload,
    state: web::Data<AppState>,
) -> actix_web::Result<HttpResponse> {
    // 1. Authenticate BEFORE upgrading: a rejected client gets a normal 401.
    let (token, source) =
        extract_token(&req).ok_or(ApiError::Unauthorized(event_core::auth::AuthError::Missing))?;
    let claims = state.jwt.validate(&token).map_err(ApiError::from)?;

    // 2. Load shedding: a semaphore permit per connection. `try_acquire`
    //    never waits; when we're full the client gets 503 + Retry-After.
    //    The permit is moved into the session task and released on drop (RAII).
    let permit = state
        .clients
        .clone()
        .try_acquire_owned()
        .map_err(|_| ApiError::Overloaded)?;

    // 3. Upgrade. `handle` validates the handshake and gives us the 101 response.
    let (mut response, session, stream) = actix_ws::handle(&req, body)?;
    if source == TokenSource::Subprotocol {
        // Echo the chosen subprotocol or the browser aborts the connection.
        response.headers_mut().insert(
            header::SEC_WEBSOCKET_PROTOCOL,
            header::HeaderValue::from_static(BEARER_PROTOCOL),
        );
    }

    let opts = SessionOptions {
        heartbeat: Duration::from_secs(state.config.ws_heartbeat_secs.max(1)),
        client_timeout: Duration::from_secs(state.config.ws_client_timeout_secs.max(1)),
    };
    tracing::debug!(sub = %claims.sub, ?source, "websocket client connected");
    // actix workers are single-threaded runtimes: `rt::spawn` = spawn_local,
    // so the session future doesn't even need to be `Send`.
    actix_web::rt::spawn(run_session(
        session,
        stream,
        state.hub.subscribe(),
        permit,
        opts,
        state.cancel.clone(),
    ));
    Ok(response)
}

#[derive(Debug, Clone, Copy)]
pub struct SessionOptions {
    pub heartbeat: Duration,
    pub client_timeout: Duration,
}

/// Drives one WebSocket connection until it closes.
async fn run_session(
    mut session: Session,
    mut msgs: MessageStream,
    mut frames: broadcast::Receiver<Frame>,
    _permit: OwnedSemaphorePermit, // held for the session's lifetime
    opts: SessionOptions,
    cancel: CancellationToken,
) {
    metrics::gauge!("gateway_ws_clients").increment(1.0);
    let mut last_heard = Instant::now();
    let mut heartbeat = tokio::time::interval(opts.heartbeat);

    let close_reason: Option<CloseReason> = loop {
        tokio::select! {
            biased;
            () = cancel.cancelled() => {
                break Some((CloseCode::Away, "server shutting down").into());
            }
            _ = heartbeat.tick() => {
                // Heartbeats detect dead peers (laptop lid closed, NAT dropped
                // the mapping) that TCP alone would only notice after minutes.
                if last_heard.elapsed() > opts.client_timeout {
                    metrics::counter!("gateway_ws_idle_timeouts_total").increment(1);
                    break Some((CloseCode::Policy, "idle timeout").into());
                }
                if session.ping(b"").await.is_err() { break None; }
            }
            msg = msgs.recv() => match msg {
                Some(Ok(Message::Pong(_))) => last_heard = Instant::now(),
                Some(Ok(Message::Ping(bytes))) => {
                    last_heard = Instant::now();
                    if session.pong(&bytes).await.is_err() { break None; }
                }
                Some(Ok(Message::Close(reason))) => break reason, // echo the client's reason
                Some(Ok(_)) => last_heard = Instant::now(),     // text/binary: we're push-only
                Some(Err(e)) => {
                    tracing::debug!(error = %e, "websocket protocol error");
                    break Some(CloseCode::Protocol.into());
                }
                None => break None,
            },
            frame = frames.recv() => match frame {
                // `Frame` is a ByteString: this clone-free send shares the
                // bytes every other subscriber got.
                Ok(frame) => if session.text(frame).await.is_err() { break None; },
                Err(RecvError::Lagged(missed)) => {
                    metrics::counter!("gateway_broadcast_lagged_total").increment(missed);
                    if session.text(hub::resync_frame(missed)).await.is_err() { break None; }
                }
                Err(RecvError::Closed) => break Some(CloseCode::Away.into()),
            },
        }
    };

    let _ = session.close(close_reason).await;
    metrics::gauge!("gateway_ws_clients").decrement(1.0);
}
