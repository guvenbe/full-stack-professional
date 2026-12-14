//! Shared helpers for the gateway integration tests.
#![allow(dead_code)] // each test binary uses a different subset

use std::time::Duration;

use event_core::auth::{DEV_SECRET, issue_token};
use futures::StreamExt;
use tokio_tungstenite::{MaybeTlsStream, WebSocketStream, tungstenite::Message};

pub type Ws = WebSocketStream<MaybeTlsStream<tokio::net::TcpStream>>;

/// A token minted exactly like the Spring backend's `JWTUtil`.
pub fn token() -> String {
    issue_token(DEV_SECRET, "jamila@amigoscode.com", &["ROLE_USER"], 3600)
}

/// Next JSON text frame (pings are answered by tungstenite automatically).
pub async fn next_json(ws: &mut Ws) -> serde_json::Value {
    let fut = async {
        loop {
            match ws.next().await.expect("socket open").expect("valid frame") {
                Message::Text(text) => return serde_json::from_str(&text).expect("JSON frame"),
                Message::Close(frame) => panic!("closed by server: {frame:?}"),
                _ => continue,
            }
        }
    };
    tokio::time::timeout(Duration::from_secs(5), fut)
        .await
        .expect("a frame within 5 s")
}
