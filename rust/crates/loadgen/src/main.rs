//! `loadgen` CLI.
//!
//! ```text
//! # full pipeline: Kafka -> gateway (WS probe) -> analytics
//! cargo run --release -p loadgen -- --rate 20000 --duration 20s kafka \
//!     --ws-url ws://localhost:8083/ws/events --analytics-url http://localhost:8084
//!
//! # analytics alone, over gRPC
//! cargo run --release -p loadgen -- --rate 100000 grpc --url http://localhost:50051
//! ```

use std::{
    sync::{
        Arc,
        atomic::{AtomicU64, Ordering},
    },
    time::{Duration, Instant},
};

use anyhow::Context;
use clap::{Parser, Subcommand};
use event_core::StatsSnapshot;
use loadgen::{
    driver::{self, LoadPlan, LoadReport},
    stats,
    target::{GrpcTarget, KafkaTarget},
    ws_probe,
};

#[derive(Parser, Debug)]
#[command(version, about = "Load generator for the Rust event pipeline")]
struct Cli {
    /// Target events per second.
    #[arg(long, global = true, default_value_t = 5_000)]
    rate: u64,
    /// How long to generate load (e.g. 20s, 1m).
    #[arg(long, global = true, default_value = "20s", value_parser = humantime::parse_duration)]
    duration: Duration,
    /// Pacing granularity: one batch per tick.
    #[arg(long, global = true, default_value = "10ms", value_parser = humantime::parse_duration)]
    tick: Duration,
    /// Max concurrent unacknowledged batches.
    #[arg(long, global = true, default_value_t = 256)]
    max_in_flight: usize,
    /// Size of the customer id space.
    #[arg(long, global = true, default_value_t = 100_000)]
    customers: i64,
    /// Print analytics totals at the end (e.g. http://localhost:8084).
    #[arg(long, global = true)]
    analytics_url: Option<String>,
    #[command(subcommand)]
    target: Cmd,
}

#[derive(Subcommand, Debug)]
enum Cmd {
    /// Produce JSON events to Kafka, exactly like the Spring backend.
    Kafka {
        #[arg(
            long,
            env = "KAFKA_BOOTSTRAP_SERVERS",
            default_value = "localhost:9092"
        )]
        bootstrap: String,
        #[arg(long, default_value = event_core::CUSTOMER_EVENTS_TOPIC)]
        topic: String,
        #[arg(long, default_value_t = 5)]
        linger_ms: u32,
        #[arg(long, default_value = "all")]
        acks: String,
        /// Gateway WebSocket to measure end-to-end latency (token added automatically).
        #[arg(long)]
        ws_url: Option<String>,
        #[arg(long, env = "JWT_SECRET", default_value = event_core::auth::DEV_SECRET)]
        jwt_secret: String,
    },
    /// Push batches straight into event-analytics over gRPC.
    Grpc {
        #[arg(long, default_value = "http://localhost:50051")]
        url: String,
    },
}

#[tokio::main]
async fn main() -> anyhow::Result<()> {
    let _telemetry = tracing_subscriber_init();
    let cli = Cli::parse();
    let plan = LoadPlan {
        rate: cli.rate,
        duration: cli.duration,
        tick: cli.tick,
        max_in_flight: cli.max_in_flight,
        customers: cli.customers,
        tag: Arc::from(format!(
            "loadgen-{}",
            &uuid::Uuid::new_v4().to_string()[..8]
        )),
    };
    let before = match &cli.analytics_url {
        Some(url) => Some(fetch_stats(url).await?),
        None => None,
    };

    match cli.target {
        Cmd::Kafka {
            bootstrap,
            topic,
            linger_ms,
            acks,
            ws_url,
            jwt_secret,
        } => {
            println!(
                "== loadgen -> Kafka {bootstrap} topic {topic}: {} ev/s for {:?} (linger {linger_ms} ms, acks={acks})",
                plan.rate, plan.duration
            );
            let target = Arc::new(KafkaTarget::new(&bootstrap, &topic, linger_ms, &acks)?);

            // Optional end-to-end probe through the gateway's WebSocket.
            let received = Arc::new(AtomicU64::new(0));
            let (stop_tx, stop_rx) = tokio::sync::oneshot::channel::<()>();
            let probe = match ws_url {
                Some(url) => {
                    let token =
                        event_core::auth::issue_token(&jwt_secret, "loadgen", &["ROLE_USER"], 3600);
                    let sep = if url.contains('?') { '&' } else { '?' };
                    let fut = ws_probe::connect(
                        &format!("{url}{sep}token={token}"),
                        plan.tag.clone(),
                        received.clone(),
                        async {
                            let _ = stop_rx.await;
                        },
                    )
                    .await?;
                    Some(tokio::spawn(fut))
                }
                None => None,
            };

            let report = driver::drive(target, &plan).await;
            print_report("Kafka producer (send -> broker ack, per batch)", &report);

            if let Some(probe) = probe {
                // Give the tail a few seconds to arrive.
                let deadline = Instant::now() + Duration::from_secs(10);
                while received.load(Ordering::Relaxed) < report.acked && Instant::now() < deadline {
                    tokio::time::sleep(Duration::from_millis(100)).await;
                }
                let _ = stop_tx.send(());
                let p = probe.await.context("probe task")?;
                println!(
                    "gateway WS      received {} / {} acked  (missed via resync: {})",
                    p.received, report.acked, p.missed
                );
                println!(
                    "end-to-end      Kafka -> gateway -> WebSocket: {}",
                    stats::summary(&p.latency)
                );
            }
        }
        Cmd::Grpc { url } => {
            println!(
                "== loadgen -> gRPC {url}: {} ev/s for {:?}",
                plan.rate, plan.duration
            );
            let target = Arc::new(GrpcTarget::connect(&url).await?);
            let report = driver::drive(target, &plan).await;
            print_report("gRPC ingest (send -> analytics ack, per batch)", &report);
        }
    }

    if let (Some(url), Some(before)) = (&cli.analytics_url, before) {
        tokio::time::sleep(Duration::from_millis(1500)).await; // let a snapshot tick pass
        let after = fetch_stats(url).await?;
        println!(
            "analytics       +{} events counted (totals {} -> {}), unique customers ~{}, {:.0} ev/s at the end",
            after.totals.total() - before.totals.total(),
            before.totals.total(),
            after.totals.total(),
            after.unique_customers,
            after.events_per_second
        );
    }
    Ok(())
}

fn print_report(what: &str, r: &LoadReport) {
    let secs = r.elapsed.as_secs_f64();
    println!(
        "sent            {} events in {:.2} s = {:.0} ev/s  (acked {}, failed {})",
        r.sent,
        secs,
        r.sent as f64 / secs,
        r.acked,
        r.failed
    );
    println!("{what}: {}", stats::summary(&r.ack_latency));
}

async fn fetch_stats(base: &str) -> anyhow::Result<StatsSnapshot> {
    reqwest::get(format!("{base}/api/stats"))
        .await
        .with_context(|| format!("GET {base}/api/stats"))?
        .json()
        .await
        .context("decoding stats")
}

/// Logs go to stderr via the shared telemetry setup (`RUST_LOG` applies);
/// the report itself is printed to stdout.
fn tracing_subscriber_init() -> Option<event_core::telemetry::TelemetryGuard> {
    event_core::telemetry::init("loadgen").ok()
}
