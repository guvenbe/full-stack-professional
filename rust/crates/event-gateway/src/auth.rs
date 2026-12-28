//! Getting a JWT out of a request, browser-style.
//!
//! The browser `WebSocket` and `EventSource` APIs **cannot set custom
//! headers**: there's no `Authorization: Bearer ...` for them. Three options,
//! all accepted here, in order:
//!
//! 1. `Authorization: Bearer <jwt>`: CLIs, tests, server-to-server.
//! 2. `Sec-WebSocket-Protocol: bearer, <jwt>`: the one header browsers *do*
//!    let you set, via `new WebSocket(url, ["bearer", jwt])`. The server must
//!    echo back a chosen protocol (`bearer`), or the browser drops the socket.
//!    Doesn't end up in access logs. Our preferred option for WS.
//! 3. `?token=<jwt>`: works for both WS and SSE, but URLs get logged by
//!    proxies, so keep tokens short-lived when you use it.

use actix_web::{HttpRequest, http::header};
use serde::Deserialize;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum TokenSource {
    Header,
    Subprotocol,
    Query,
}

#[derive(Deserialize)]
struct TokenQuery {
    token: Option<String>,
}

/// The subprotocol name we echo back.
pub const BEARER_PROTOCOL: &str = "bearer";

pub fn extract_token(req: &HttpRequest) -> Option<(String, TokenSource)> {
    let headers = req.headers();

    if let Some(token) = headers
        .get(header::AUTHORIZATION)
        .and_then(|v| v.to_str().ok())
        .and_then(|v| v.strip_prefix("Bearer "))
    {
        return Some((token.trim().to_owned(), TokenSource::Header));
    }

    // "bearer, eyJhbGciOi..." : a comma-separated list of protocols.
    if let Some(protocols) = headers
        .get(header::SEC_WEBSOCKET_PROTOCOL)
        .and_then(|v| v.to_str().ok())
    {
        let mut parts = protocols.split(',').map(str::trim);
        if parts.next() == Some(BEARER_PROTOCOL)
            && let Some(token) = parts.next()
        {
            return Some((token.to_owned(), TokenSource::Subprotocol));
        }
    }

    actix_web::web::Query::<TokenQuery>::from_query(req.query_string())
        .ok()
        .and_then(|q| q.into_inner().token)
        .map(|t| (t, TokenSource::Query))
}

#[cfg(test)]
mod tests {
    use super::*;
    use actix_web::test::TestRequest;

    #[test]
    fn header_then_subprotocol_then_query() {
        let r = TestRequest::default()
            .insert_header(("Authorization", "Bearer abc"))
            .to_http_request();
        assert_eq!(extract_token(&r), Some(("abc".into(), TokenSource::Header)));

        let r = TestRequest::default()
            .insert_header(("Sec-WebSocket-Protocol", "bearer, x.y.z"))
            .to_http_request();
        assert_eq!(
            extract_token(&r),
            Some(("x.y.z".into(), TokenSource::Subprotocol))
        );

        let r = TestRequest::with_uri("/ws/events?token=q.r.s").to_http_request();
        assert_eq!(
            extract_token(&r),
            Some(("q.r.s".into(), TokenSource::Query))
        );

        // an unrelated subprotocol is not a token
        let r = TestRequest::default()
            .insert_header(("Sec-WebSocket-Protocol", "graphql-ws"))
            .to_http_request();
        assert_eq!(extract_token(&r), None);
    }
}
