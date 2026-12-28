//! Logging and tracing setup shared by every binary.
//!
//! * `RUST_LOG` controls verbosity through `EnvFilter`
//!   (e.g. `RUST_LOG=info,event_gateway=debug,rdkafka=warn`).
//! * `LOG_FORMAT=json` switches to one JSON object per line, which is what
//!   Loki/ELK want. The default is compact human-readable output.
//! * If `OTEL_EXPORTER_OTLP_ENDPOINT` is set (e.g. `http://localhost:4317`,
//!   the Grafana LGTM container from the observability chapter), spans are
//!   also exported over OTLP/gRPC so you can see them in Tempo.
//!
//! `tracing` separates *instrumentation* (macros like `info!` and
//! `#[instrument]` in our code) from *subscribers* (where data goes). The
//! subscriber here is a stack of **layers**: filter -> fmt -> OpenTelemetry.

use opentelemetry::trace::TracerProvider as _;
use opentelemetry_otlp::WithExportConfig;
use opentelemetry_sdk::{Resource, trace::SdkTracerProvider};
use tracing_subscriber::{EnvFilter, Layer, layer::SubscriberExt, util::SubscriberInitExt};

#[derive(Debug, thiserror::Error)]
pub enum TelemetryError {
    #[error("building the OTLP exporter failed: {0}")]
    Exporter(#[from] opentelemetry_otlp::ExporterBuildError),
    #[error("a global tracing subscriber is already installed: {0}")]
    AlreadyInstalled(#[from] tracing_subscriber::util::TryInitError),
}

/// Keep this alive for the whole program. Dropping it flushes buffered spans
/// (RAII: cleanup tied to scope, no "remember to call shutdown()").
#[must_use = "dropping the guard immediately would shut tracing export down"]
pub struct TelemetryGuard {
    provider: Option<SdkTracerProvider>,
}

impl Drop for TelemetryGuard {
    fn drop(&mut self) {
        if let Some(provider) = self.provider.take()
            && let Err(e) = provider.shutdown()
        {
            // let-chains (`if let ... && let ...`) are new in edition 2024.
            eprintln!("OpenTelemetry shutdown error: {e}");
        }
    }
}

/// Install the global subscriber. Call once, first thing in `main`.
pub fn init(service_name: &'static str) -> Result<TelemetryGuard, TelemetryError> {
    let filter = EnvFilter::try_from_default_env()
        .unwrap_or_else(|_| EnvFilter::new("info,rdkafka=warn,h2=warn,tower=warn,hyper=warn"));

    let json = std::env::var("LOG_FORMAT").is_ok_and(|v| v.eq_ignore_ascii_case("json"));
    // Two different concrete types -> box them into one `Box<dyn Layer<_>>`.
    let fmt_layer = if json {
        tracing_subscriber::fmt::layer()
            .json()
            .flatten_event(true)
            .with_current_span(false)
            .boxed()
    } else {
        tracing_subscriber::fmt::layer()
            .compact()
            .with_target(true)
            .boxed()
    };

    let mut provider = None;
    // `Option<Layer>` is itself a Layer: `None` simply does nothing.
    let otel_layer = match std::env::var("OTEL_EXPORTER_OTLP_ENDPOINT") {
        Ok(endpoint) if !endpoint.trim().is_empty() => {
            let exporter = opentelemetry_otlp::SpanExporter::builder()
                .with_tonic()
                .with_endpoint(endpoint)
                .build()?;
            let p = SdkTracerProvider::builder()
                .with_batch_exporter(exporter)
                .with_resource(Resource::builder().with_service_name(service_name).build())
                .build();
            let tracer = p.tracer(service_name);
            opentelemetry::global::set_tracer_provider(p.clone());
            provider = Some(p);
            Some(tracing_opentelemetry::layer().with_tracer(tracer))
        }
        _ => None,
    };

    tracing_subscriber::registry()
        .with(filter)
        .with(otel_layer)
        .with(fmt_layer)
        .try_init()?;
    Ok(TelemetryGuard { provider })
}
