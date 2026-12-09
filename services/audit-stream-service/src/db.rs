use sqlx::{PgPool, Row};
use uuid::Uuid;

use crate::model::AuditEvent;

pub async fn ensure_schema(pool: &PgPool) -> Result<(), sqlx::Error> {
    let ddl = r#"
CREATE TABLE IF NOT EXISTS audit_schema.saga_audit_events (
    event_id UUID PRIMARY KEY,
    correlation_id UUID NOT NULL,
    event_type VARCHAR(64) NOT NULL,
    routing_key VARCHAR(128) NOT NULL,
    source_service VARCHAR(64) NOT NULL,
    payload JSONB NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    received_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_saga_audit_correlation
    ON audit_schema.saga_audit_events (correlation_id, occurred_at ASC);
"#;
    sqlx::raw_sql(ddl).execute(pool).await?;
    // CBK-26: columnas de reintentos para volúmenes ya creados (idempotente).
    sqlx::raw_sql(
        "ALTER TABLE audit_schema.saga_audit_events \
         ADD COLUMN IF NOT EXISTS retry_count BIGINT, \
         ADD COLUMN IF NOT EXISTS x_death_count BIGINT;",
    )
    .execute(pool)
    .await?;
    Ok(())
}

pub async fn insert_event_idempotent(pool: &PgPool, event: &AuditEvent) -> Result<bool, sqlx::Error> {
    let res = sqlx::query(
        r#"
INSERT INTO audit_schema.saga_audit_events
    (event_id, correlation_id, event_type, routing_key, source_service, payload, occurred_at, received_at, retry_count, x_death_count)
VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10)
ON CONFLICT (event_id) DO NOTHING
"#,
    )
    .bind(event.event_id)
    .bind(event.correlation_id)
    .bind(&event.event_type)
    .bind(&event.routing_key)
    .bind(&event.source_service)
    .bind(&event.payload)
    .bind(event.occurred_at)
    .bind(event.received_at)
    .bind(event.retry_count)
    .bind(event.x_death_count)
    .execute(pool)
    .await?;

    Ok(res.rows_affected() > 0)
}

/// CBK-26: las entregas repetidas por reintento traen el mismo eventId con
/// `x-retry-count` mayor; se conserva el máximo observado sin duplicar el evento.
pub async fn update_retry_metadata(
    pool: &PgPool,
    event_id: Uuid,
    retry_count: Option<i64>,
    x_death_count: Option<i64>,
) -> Result<(), sqlx::Error> {
    sqlx::query(
        r#"
UPDATE audit_schema.saga_audit_events
SET retry_count = CASE WHEN $2 IS NULL THEN retry_count
                       ELSE GREATEST(COALESCE(retry_count, 0), $2) END,
    x_death_count = CASE WHEN $3 IS NULL THEN x_death_count
                         ELSE GREATEST(COALESCE(x_death_count, 0), $3) END
WHERE event_id = $1
"#,
    )
    .bind(event_id)
    .bind(retry_count)
    .bind(x_death_count)
    .execute(pool)
    .await?;
    Ok(())
}

pub async fn find_by_correlation_id(
    pool: &PgPool,
    correlation_id: Uuid,
) -> Result<Vec<AuditEvent>, sqlx::Error> {
    let rows = sqlx::query(
        r#"
SELECT event_id, correlation_id, event_type, routing_key, source_service, payload, occurred_at, received_at, retry_count, x_death_count
FROM audit_schema.saga_audit_events
WHERE correlation_id = $1
ORDER BY occurred_at ASC, received_at ASC
"#,
    )
    .bind(correlation_id)
    .fetch_all(pool)
    .await?;

    Ok(rows.into_iter().map(row_to_event).collect())
}

fn row_to_event(row: sqlx::postgres::PgRow) -> AuditEvent {
    AuditEvent {
        event_id: row.get("event_id"),
        correlation_id: row.get("correlation_id"),
        event_type: row.get("event_type"),
        routing_key: row.get("routing_key"),
        source_service: row.get("source_service"),
        payload: row.get("payload"),
        occurred_at: row.get("occurred_at"),
        received_at: row.get("received_at"),
        retry_count: row.get("retry_count"),
        x_death_count: row.get("x_death_count"),
    }
}

/// Eventos posteriores al `Last-Event-ID` recibido (CBK-26/P14): replay acotado
/// tras una reconexión SSE. Si el id no existe, no se reproduce nada.
pub async fn find_after_event(
    pool: &PgPool,
    last_event_id: Uuid,
    limit: i64,
) -> Result<Vec<AuditEvent>, sqlx::Error> {
    let anchor: Option<chrono::DateTime<chrono::Utc>> = sqlx::query_scalar(
        "SELECT received_at FROM audit_schema.saga_audit_events WHERE event_id = $1",
    )
    .bind(last_event_id)
    .fetch_optional(pool)
    .await?;
    let Some(received_after) = anchor else {
        return Ok(Vec::new());
    };
    let rows = sqlx::query(
        r#"
SELECT event_id, correlation_id, event_type, routing_key, source_service, payload, occurred_at, received_at, retry_count, x_death_count
FROM audit_schema.saga_audit_events
WHERE received_at > $1
ORDER BY received_at ASC
LIMIT $2
"#,
    )
    .bind(received_after)
    .bind(limit)
    .fetch_all(pool)
    .await?;
    Ok(rows.into_iter().map(row_to_event).collect())
}
