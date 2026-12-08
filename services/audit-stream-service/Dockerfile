# Multi-stage Dockerfile para audit-stream-service (Rust · CBK-17)
FROM rust:1-bookworm AS builder

WORKDIR /app
COPY Cargo.toml ./
RUN mkdir -p src && echo "fn main() {}" > src/main.rs && cargo build --release && rm -rf src

COPY src ./src
RUN touch src/main.rs && cargo build --release

FROM debian:bookworm-slim
RUN apt-get update && apt-get install -y --no-install-recommends ca-certificates && rm -rf /var/lib/apt/lists/* \
    && useradd -m -u 10001 appuser
WORKDIR /app
COPY --from=builder /app/target/release/audit-stream-service /app/audit-stream-service
USER appuser

EXPOSE 8090
ENTRYPOINT ["/app/audit-stream-service"]
