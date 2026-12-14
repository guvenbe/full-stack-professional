# syntax=docker/dockerfile:1
# Build from the workspace root:  docker build -f crates/event-gateway/Dockerfile -t amigoscode/event-gateway rust/
#
# cargo-chef splits the build in two so Docker can cache dependencies:
#   planner: compute a "recipe" (just the Cargo manifests + lockfile)
#   builder: `cargo chef cook` builds ONLY the dependencies from the recipe
#            (cached layer, rebuilt only when Cargo.toml/Cargo.lock change),
#            then the real source is copied and only our crates compile.

FROM rust:1.100.1-bookworm AS chef
# Use the image's toolchain, ignoring rust-toolchain.toml (which would also
# download the wasm32 target we don't need here).
ENV RUSTUP_TOOLCHAIN=1.100.1
RUN cargo install cargo-chef --locked
WORKDIR /app

FROM chef AS planner
COPY . .
RUN cargo chef prepare --recipe-path recipe.json

FROM chef AS builder
# librdkafka is compiled from source by rdkafka's `cmake-build` feature.
# protoc is NOT needed: events-proto uses a vendored binary.
RUN apt-get update && apt-get install -y --no-install-recommends cmake && rm -rf /var/lib/apt/lists/*
COPY --from=planner /app/recipe.json recipe.json
RUN cargo chef cook --release --recipe-path recipe.json -p event-gateway
COPY . .
RUN cargo build --release -p event-gateway --bin event-gateway

# Runtime: debian slim rather than distroless because librdkafka links the
# system zlib (libz.so.1), which distroless/cc doesn't ship. bash stays
# available for the compose healthcheck (no curl needed).
FROM debian:bookworm-slim AS runtime
RUN apt-get update && apt-get install -y --no-install-recommends ca-certificates && rm -rf /var/lib/apt/lists/* \
    && useradd --system --uid 10001 gateway
COPY --from=builder /app/target/release/event-gateway /usr/local/bin/event-gateway
USER gateway
ENV HTTP_ADDR=0.0.0.0:8083 LOG_FORMAT=json RUST_LOG=info,rdkafka=warn
EXPOSE 8083
ENTRYPOINT ["/usr/local/bin/event-gateway"]
