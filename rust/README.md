# Rust real-time event pipeline

A second, Rust-based consumer of the backend's `customer.events` Kafka topic:
a high-throughput **gateway** that fans events out to browsers and pushes them
over gRPC to an **analytics** service, plus a **Dioxus/WASM dashboard** and a
**load generator**.

```
                         customer.events (JSON, key = customerId)
 Spring backend ──outbox──► Kafka ─────────────────────────────┐
                                                               ▼
                                  ┌─────────────── event-gateway :8083 (actix-web) ───────────────┐
                                  │ rdkafka StreamConsumer ─► Hub ─┬─ broadcast ─► /ws/events (WS) │
                                  │   poison pills ─► *.gateway.DLT │              /sse/events (SSE)│
                                  │                                 └─ bounded mpsc ─► gRPC pusher │
                                  └─────────────────────────────────────────────────────│─────────┘
                                                      EventBatch / Ack (bidi stream)   ▼
                                  ┌───────────── event-analytics (tonic :50051 + axum :8084) ──────┐
                                  │ IngestService ─► actor (sliding windows, HyperLogLog, latest)  │
                                  │                   └─ watch ─► GET /api/stats, /api/stats/stream │
                                  └─────────────────────────────────────────────────────│─────────┘
                                                                                SSE    ▼
                                                     analytics-dashboard (Dioxus 0.7, WASM) :8085
```

| crate | kind | what |
|---|---|---|
| `events-proto` | lib | `events.v1` protobuf + tonic stubs (`EventIngest.Stream`, bidi) |
| `event-core` | lib | `CustomerEvent` (serde), `StatsSnapshot`, JWT (HS256, backend-compatible), figment config, tracing/OTLP, Prometheus |
| `event-gateway` | bin + lib | Kafka -> WS/SSE fan-out, batched gRPC push with reconnect, DLT, load shedding |
| `event-analytics` | bin + lib | gRPC ingest, sliding windows, HLL unique customers, JSON + SSE API |
| `analytics-dashboard` | bin (WASM) | Dioxus live dashboard |
| `loadgen` | bin + lib | N events/s into Kafka or gRPC, HDR latency percentiles |

## Toolchain

`rust-toolchain.toml` pins **Rust 1.100.1** (edition 2024) with rustfmt, clippy
and the `wasm32-unknown-unknown` target. rustup installs it automatically the
first time you run `cargo` inside `rust/`; your global default is untouched.

No system `protoc` needed (a vendored one is used). rdkafka builds librdkafka
from source, so you need `cmake` and a C compiler (`brew install cmake` /
`apt install cmake build-essential`).

## Build, lint, test

```bash
cd rust
cargo fmt --all --check
cargo clippy --workspace --all-targets -- -D warnings
cargo test --workspace            # needs Docker for the Kafka testcontainers test
cargo bench -p event-core         # JSON -> proto hot path
cargo bench -p event-analytics    # window / aggregator hot path
```

`cargo nextest run --workspace` works too and runs each test in its own process.

## Run it locally

```bash
# 1. Kafka (root docker-compose): host port 9092
docker compose up -d kafka

# 2. analytics: gRPC :50051, HTTP :8084
cd rust
cargo run --release -p event-analytics

# 3. gateway: HTTP :8083 (needs Kafka + analytics)
KAFKA_BOOTSTRAP_SERVERS=localhost:9092 ANALYTICS_GRPC_URL=http://localhost:50051 \
  cargo run --release -p event-gateway

# 4. dashboard (Dioxus CLI; version must match the dioxus crate's minor)
cargo install dioxus-cli --version 0.7.12 --locked
cd crates/analytics-dashboard && dx serve --platform web --port 8085
# open http://localhost:8085   (production build: dx build --release --platform web)

# 5. load: 10k events/s for 20 s, measuring end-to-end latency on the WebSocket
cargo run --release -p loadgen -- --rate 10000 --duration 20s \
  --analytics-url http://localhost:8084 \
  kafka --bootstrap localhost:9092 --ws-url ws://localhost:8083/ws/events
```

Watch the raw feed with any WS client, e.g. `websocat "ws://localhost:8083/ws/events?token=$JWT"`,
or `curl -N -H "Authorization: Bearer $JWT" localhost:8083/sse/events`. Tokens
are the backend's (`POST /api/v1/auth/login`), or mint one for dev with the
same secret.

## Configuration (env vars)

| service | variable | default |
|---|---|---|
| both | `RUST_LOG` / `LOG_FORMAT=json` / `OTEL_EXPORTER_OTLP_ENDPOINT` | `info` / pretty / off |
| gateway | `HTTP_ADDR` | `0.0.0.0:8083` |
| gateway | `KAFKA_BOOTSTRAP_SERVERS` | `localhost:9092` |
| gateway | `KAFKA_TOPIC` / `KAFKA_GROUP_ID` / `KAFKA_DLT_TOPIC` | `customer.events` / `event-gateway` / `customer.events.gateway.DLT` |
| gateway | `KAFKA_AUTO_OFFSET_RESET` | `latest` |
| gateway | `JWT_SECRET` | backend dev secret |
| gateway | `ANALYTICS_GRPC_URL` (empty = no push) | `http://localhost:50051` |
| gateway | `MAX_CLIENTS`, `BROADCAST_CAPACITY`, `PUSH_QUEUE_CAPACITY` | `10000`, `4096`, `8192` |
| gateway | `BATCH_MAX_EVENTS`, `BATCH_MAX_WAIT_MS`, `MAX_INFLIGHT_BATCHES` | `500`, `25`, `32` |
| analytics | `HTTP_ADDR` / `GRPC_ADDR` | `0.0.0.0:8084` / `0.0.0.0:50051` |
| analytics | `CORS_ALLOWED_ORIGINS` | `http://localhost:8085,http://127.0.0.1:8085` |
| analytics | `SNAPSHOT_INTERVAL_MS` | `1000` |
| dashboard | `ANALYTICS_URL` (compile time) | `http://localhost:8084` |

## Endpoints

| service | endpoint | notes |
|---|---|---|
| gateway | `GET /ws/events` | WebSocket. JWT via `?token=`, `Sec-WebSocket-Protocol: bearer, <jwt>` or `Authorization: Bearer`. Frames: `{"kind":"event","event":{...}}`, `{"kind":"resync","missed":n}` |
| gateway | `GET /sse/events` | same feed as SSE (`data: {...}`) |
| gateway | `GET /health`, `GET /metrics` | JSON health, Prometheus text |
| analytics | `GET /api/stats` | `StatsSnapshot` JSON |
| analytics | `GET /api/stats/stream` | SSE, one snapshot per second |
| analytics | `GET /health`, `GET /metrics` | |
| analytics | gRPC `events.v1.EventIngest/Stream` | bidi: `EventBatch` in, `Ack` out |

## Docker

Images are built from this directory (multi-stage, cargo-chef):

```bash
docker build -f crates/event-gateway/Dockerfile   -t amigoscode/event-gateway   .
docker build -f crates/event-analytics/Dockerfile -t amigoscode/event-analytics .
```

The root `docker-compose.yml` runs them as `event-gateway` (host 8083) and
`event-analytics` (host 8084, gRPC 50051 on the compose network only).
