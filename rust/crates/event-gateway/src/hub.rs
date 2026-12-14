//! The fan-out hub: one event in, many copies out.
//!
//! ```text
//!                         ┌──► broadcast (lossy, per-subscriber ring) ──► N browser sessions
//! Kafka consumer ──publish┤
//!                         └──► mpsc (bounded, lossless, awaits)       ──► gRPC pusher
//! ```
//!
//! Two channels, two different promises:
//!
//! * **`tokio::sync::broadcast`** for browsers. Every subscriber sees every
//!   message, from a shared ring buffer of `capacity` slots. A slow browser
//!   can't slow everyone else down: if it falls more than `capacity` frames
//!   behind, its next `recv()` returns `RecvError::Lagged(n)` and it skips
//!   ahead. We tell it with a `resync` frame. Lossy by design: a live view
//!   prefers fresh over complete.
//! * **bounded `tokio::sync::mpsc`** to the gRPC pusher. Analytics wants
//!   *every* event, so `send().await` waits when the queue is full. That
//!   wait propagates back to the Kafka consumer, which stops polling. This is
//!   **backpressure**: the slowest required consumer sets the pace, and the
//!   backlog stays in Kafka (durable, on disk) instead of in our RAM. An
//!   *unbounded* channel would hide the problem until the process is OOM-killed.
//!
//! Frames are serialized ONCE per event into a `ByteString` (a `Bytes`
//! that's guaranteed UTF-8). Cloning it for 10 000 subscribers is 10 000
//! reference-count bumps, not 10 000 copies of the JSON: zero-copy fan-out.

use std::sync::Arc;

use bytestring::ByteString;
use event_core::CustomerEvent;
use serde::Serialize;
use tokio::sync::{broadcast, mpsc};

/// A pre-serialized JSON text frame, shared by all subscribers.
pub type Frame = ByteString;

/// What browsers receive. `tag = "kind"` gives `{"kind":"event","event":{...}}`.
#[derive(Serialize)]
#[serde(tag = "kind", rename_all = "lowercase")]
enum ServerFrame<'a> {
    Event {
        event: &'a CustomerEvent,
    },
    /// "You missed `missed` events; refetch state if you need it."
    Resync {
        missed: u64,
    },
}

pub fn event_frame(event: &CustomerEvent) -> Frame {
    ByteString::from(serde_json::to_string(&ServerFrame::Event { event }).expect("serializable"))
}

pub fn resync_frame(missed: u64) -> Frame {
    ByteString::from(serde_json::to_string(&ServerFrame::Resync { missed }).expect("serializable"))
}

/// The analytics pipeline was shut down (its receiver is gone).
#[derive(Debug, thiserror::Error)]
#[error("push queue closed")]
pub struct PushClosed;

/// Cheap to clone (one `Arc`), shared by the consumer and every HTTP worker.
#[derive(Clone, Debug)]
pub struct Hub {
    inner: Arc<Inner>,
}

#[derive(Debug)]
struct Inner {
    browsers: broadcast::Sender<Frame>,
    push: Option<mpsc::Sender<Arc<CustomerEvent>>>,
}

impl Hub {
    pub fn new(broadcast_capacity: usize, push: Option<mpsc::Sender<Arc<CustomerEvent>>>) -> Self {
        let (browsers, _) = broadcast::channel(broadcast_capacity.max(1));
        Self {
            inner: Arc::new(Inner { browsers, push }),
        }
    }

    pub fn subscribe(&self) -> broadcast::Receiver<Frame> {
        self.inner.browsers.subscribe()
    }

    pub fn subscribers(&self) -> usize {
        self.inner.browsers.receiver_count()
    }

    /// Fan an event out. Resolves once the event is in the push queue (or
    /// immediately when analytics is disabled), i.e. once it's been *handed
    /// off*, which is when the consumer may store the Kafka offset.
    pub async fn publish(&self, event: CustomerEvent) -> Result<(), PushClosed> {
        let event = Arc::new(event);
        // `send` only errors when nobody is subscribed. That's normal here.
        let _ = self.inner.browsers.send(event_frame(&event));
        if let Some(push) = &self.inner.push {
            push.send(event).await.map_err(|_| PushClosed)?;
            metrics::gauge!("gateway_push_queue_depth")
                .set((push.max_capacity() - push.capacity()) as f64);
        }
        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use event_core::EventType;
    use tokio::sync::broadcast::error::RecvError;

    #[tokio::test]
    async fn every_subscriber_gets_the_same_shared_frame() {
        let hub = Hub::new(16, None);
        let mut a = hub.subscribe();
        let mut b = hub.subscribe();
        hub.publish(CustomerEvent::new(
            EventType::CustomerRegistered,
            1,
            "A",
            "a@x.io",
        ))
        .await
        .unwrap();
        let (fa, fb) = (a.recv().await.unwrap(), b.recv().await.unwrap());
        assert_eq!(fa, fb);
        // same allocation: the clone was a refcount bump, not a copy
        assert_eq!(fa.as_bytes().as_ptr(), fb.as_bytes().as_ptr());
        let json: serde_json::Value = serde_json::from_str(&fa).unwrap();
        assert_eq!(json["kind"], "event");
        assert_eq!(json["event"]["type"], "CUSTOMER_REGISTERED");
    }

    #[tokio::test]
    async fn slow_subscriber_lags_instead_of_blocking_the_publisher() {
        let hub = Hub::new(4, None);
        let mut slow = hub.subscribe();
        for i in 0..10 {
            hub.publish(CustomerEvent::new(EventType::CustomerUpdated, i, "n", "e"))
                .await
                .unwrap();
        }
        // 10 sent into a ring of 4: the oldest 6 were overwritten.
        assert!(matches!(slow.recv().await, Err(RecvError::Lagged(6))));
        // after the lag notice, the receiver continues with the oldest kept frame
        let next: serde_json::Value = serde_json::from_str(&slow.recv().await.unwrap()).unwrap();
        assert_eq!(next["event"]["customerId"], 6);
    }

    #[tokio::test]
    async fn bounded_push_queue_applies_backpressure() {
        let (tx, mut rx) = mpsc::channel(1);
        let hub = Hub::new(4, Some(tx));
        hub.publish(CustomerEvent::new(EventType::CustomerUpdated, 1, "n", "e"))
            .await
            .unwrap();
        // queue (capacity 1) is full: the second publish must wait...
        let second = hub.publish(CustomerEvent::new(EventType::CustomerUpdated, 2, "n", "e"));
        let mut second = std::pin::pin!(second);
        assert!(
            tokio::time::timeout(std::time::Duration::from_millis(50), second.as_mut())
                .await
                .is_err(),
            "publish should block while the queue is full"
        );
        // ...until the consumer makes room.
        assert_eq!(rx.recv().await.unwrap().customer_id, 1);
        second.await.unwrap();
        assert_eq!(rx.recv().await.unwrap().customer_id, 2);
    }

    #[test]
    fn resync_frame_shape() {
        assert_eq!(&*resync_frame(3), r#"{"kind":"resync","missed":3}"#);
    }
}
