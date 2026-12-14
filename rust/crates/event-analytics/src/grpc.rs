//! The tonic server side of `events.v1.EventIngest/Stream`.
//!
//! A bidirectional stream is just two independent streams sharing one HTTP/2
//! stream: we get `Streaming<EventBatch>` in, and we return *any* `Stream` of
//! `Result<Ack, Status>` out. `async_stream::try_stream!` lets us write that
//! output stream as a plain loop with `yield` and `?`.

use std::pin::Pin;

use event_core::CustomerEvent;
use events_proto::{Ack, EventBatch, event_ingest_server::EventIngest};
use futures::Stream;
use tonic::{Request, Response, Status, Streaming};

use crate::actor::{ActorGone, StatsHandle};

#[derive(Debug, Clone)]
pub struct IngestService {
    stats: StatsHandle,
}

impl IngestService {
    pub fn new(stats: StatsHandle) -> Self {
        Self { stats }
    }
}

/// Map our domain error to a gRPC status code. `UNAVAILABLE` tells a
/// well-behaved client "retry later, maybe elsewhere", which is exactly what
/// the gateway's reconnect loop does.
impl From<ActorGone> for Status {
    fn from(_: ActorGone) -> Self {
        Status::unavailable("analytics is shutting down")
    }
}

/// Decode a batch: good events go to the aggregator, bad ones are counted.
/// One malformed event must not poison its 499 neighbours.
fn decode(batch: EventBatch) -> (u64, Vec<CustomerEvent>, u32) {
    let mut rejected = 0;
    let events = batch
        .events
        .into_iter()
        .filter_map(|p| match CustomerEvent::try_from(p) {
            Ok(e) => Some(e),
            Err(e) => {
                rejected += 1;
                tracing::warn!(error = %e, "rejecting malformed event");
                None
            }
        })
        .collect();
    (batch.batch_id, events, rejected)
}

// `#[tonic::async_trait]` is still how tonic declares its service traits
// (they predate native async-fn-in-trait and need `dyn` compatibility).
#[tonic::async_trait]
impl EventIngest for IngestService {
    /// A boxed, pinned stream: we can't name the anonymous type that
    /// `try_stream!` produces, so we erase it behind `dyn Stream`.
    type StreamStream = Pin<Box<dyn Stream<Item = Result<Ack, Status>> + Send + 'static>>;

    async fn stream(
        &self,
        request: Request<Streaming<EventBatch>>,
    ) -> Result<Response<Self::StreamStream>, Status> {
        let peer = request.remote_addr();
        tracing::info!(?peer, "gateway connected");
        metrics::gauge!("analytics_grpc_streams").increment(1.0);

        let mut inbound = request.into_inner();
        let stats = self.stats.clone();

        let outbound = async_stream::try_stream! {
            // `message().await?` yields Ok(None) when the client half-closes,
            // which ends the loop and therefore our response stream too.
            while let Some(batch) = inbound.message().await? {
                let (batch_id, events, rejected) = decode(batch);
                let accepted = stats.ingest(events).await? as u32; // ActorGone -> Status via From
                metrics::counter!("analytics_batches_total").increment(1);
                metrics::counter!("analytics_events_rejected_total").increment(u64::from(rejected));
                yield Ack { batch_id, accepted, rejected };
            }
            tracing::info!(?peer, "gateway stream closed");
            metrics::gauge!("analytics_grpc_streams").decrement(1.0);
        };
        Ok(Response::new(Box::pin(outbound)))
    }
}
