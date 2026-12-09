mod config;
mod consumer;
mod db;
mod http;
mod model;
mod monitoring;

use std::{net::SocketAddr, sync::Arc, time::Duration};

use sqlx::postgres::PgPoolOptions;
use tokio::sync::broadcast;
use tracing::{info, warn};

use crate::{
    config::Config,
    http::{build_router, AppState, PgTimelineReader},
};

#[tokio::main]
async fn main() {
    tracing_subscriber::fmt()
        .json()
        .with_env_filter(
            tracing_subscriber::EnvFilter::try_from_default_env()
                .unwrap_or_else(|_| "audit_stream_service=info".into()),
        )
        .init();

    let cfg = Config::from_env();
    let pool = connect_pg_with_retry(&cfg.postgres_url(), 15).await;

    db::ensure_schema(&pool)
        .await
        .expect("failed to ensure audit_schema tables");

    let (tx, _) = broadcast::channel(256);
    tokio::spawn(consumer::run_consumer(cfg.clone(), pool.clone(), tx.clone()));

    let state = AppState {
        reader: Arc::new(PgTimelineReader { pool }),
        tx,
        cfg: cfg.clone(),
    };
    let app = build_router(state);

    let addr = SocketAddr::from(([0, 0, 0, 0], cfg.audit_port));
    info!(%addr, "audit-stream-service HTTP/SSE listening");

    let listener = tokio::net::TcpListener::bind(addr)
        .await
        .expect("failed to bind HTTP port");

    axum::serve(listener, app)
        .with_graceful_shutdown(shutdown_signal())
        .await
        .expect("HTTP server failed");
}

async fn connect_pg_with_retry(dsn: &str, max_attempts: u32) -> sqlx::PgPool {
    for attempt in 1..=max_attempts {
        match PgPoolOptions::new()
            .max_connections(8)
            .connect(dsn)
            .await
        {
            Ok(pool) => return pool,
            Err(err) => {
                warn!(attempt, max_attempts, error = %err, "waiting for PostgreSQL");
                tokio::time::sleep(Duration::from_secs(2)).await;
            }
        }
    }
    panic!("could not connect to PostgreSQL after {max_attempts} attempts");
}

async fn shutdown_signal() {
    let _ = tokio::signal::ctrl_c().await;
    info!("shutdown signal received");
}
