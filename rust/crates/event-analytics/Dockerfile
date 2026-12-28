# syntax=docker/dockerfile:1
# Build from the workspace root:  docker build -f crates/event-analytics/Dockerfile -t amigoscode/event-analytics rust/
# Same cargo-chef recipe as the gateway (see that Dockerfile for the why).

FROM rust:1.100.1-bookworm AS chef
ENV RUSTUP_TOOLCHAIN=1.100.1
RUN cargo install cargo-chef --locked
WORKDIR /app

FROM chef AS planner
COPY . .
RUN cargo chef prepare --recipe-path recipe.json

FROM chef AS builder
COPY --from=planner /app/recipe.json recipe.json
RUN cargo chef cook --release --recipe-path recipe.json -p event-analytics
COPY . .
RUN cargo build --release -p event-analytics --bin event-analytics

# No Kafka client here, so the binary only needs glibc + libgcc: distroless
# "cc" has exactly that. No shell, no package manager, runs as non-root.
FROM gcr.io/distroless/cc-debian12:nonroot AS runtime
COPY --from=builder /app/target/release/event-analytics /usr/local/bin/event-analytics
ENV HTTP_ADDR=0.0.0.0:8084 GRPC_ADDR=0.0.0.0:50051 LOG_FORMAT=json RUST_LOG=info
EXPOSE 8084 50051
ENTRYPOINT ["/usr/local/bin/event-analytics"]
