//! A single, lazily-installed Prometheus recorder for the `metrics` facade.
//!
//! The `metrics` crate works like `log`/`tracing`: code anywhere calls
//! `counter!("x").increment(1)`, and ONE global recorder decides where the
//! numbers go. A global can be installed only once per process, which bites
//! in tests that start several servers in one binary. `std::sync::LazyLock`
//! (stable since 1.80, replaces `once_cell`/`lazy_static`) solves it: the
//! first caller installs, everybody else gets the same handle.

use std::sync::LazyLock;

use metrics_exporter_prometheus::{PrometheusBuilder, PrometheusHandle};

static HANDLE: LazyLock<PrometheusHandle> = LazyLock::new(|| {
    PrometheusBuilder::new()
        // Render `*_seconds` histograms as real Prometheus histograms
        // (buckets) instead of client-side summaries, so they can be aggregated.
        .set_buckets(&[
            0.0005, 0.001, 0.0025, 0.005, 0.01, 0.025, 0.05, 0.1, 0.25, 0.5, 1.0, 2.5,
        ])
        .expect("bucket list is non-empty")
        .install_recorder()
        .expect("no other metrics recorder is installed")
});

/// The process-wide handle; `render()` produces the text exposition format.
pub fn handle() -> &'static PrometheusHandle {
    &HANDLE
}

/// Render for a `/metrics` endpoint (runs upkeep first so histograms are fresh).
pub fn render() -> String {
    HANDLE.run_upkeep();
    HANDLE.render()
}
