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
    Ok(())
}

pub async fn insert_event_idempotent(pool: &PgPool, event: &AuditEvent) -> Result<bool, sqlx::Error> {
    let res = sqlx::query(
        r#"
INSERT INTO audit_schema.saga_audit_events
    (event_id, correlation_id, event_type, routing_key, source_service, payload, occurred_at, received_at)
VALUES ($1, $2, $3, $4, $5, $6, $7, $8)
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
    .execute(pool)
    .await?;

    Ok(res.rows_affected() > 0)
}

pub async fn find_by_correlation_id(
    pool: &PgPool,
    correlation_id: Uuid,
) -> Result<Vec<AuditEvent>, sqlx::Error> {
    let rows = sqlx::query(
        r#"
SELECT event_id, correlation_id, event_type, routing_key, source_service, payload, occurred_at, received_at
FROM audit_schema.saga_audit_events
WHERE correlation_id = $1
ORDER BY occurred_at ASC, received_at ASC
"#,
    )
    .bind(correlation_id)
    .fetch_all(pool)
    .await?;

    let events = rows
        .into_iter()
        .map(|row| AuditEvent {
            event_id: row.get("event_id"),
            correlation_id: row.get("correlation_id"),
            event_type: row.get("event_type"),
            routing_key: row.get("routing_key"),
            source_service: row.get("source_service"),
            payload: row.get("payload"),
            occurred_at: row.get("occurred_at"),
            received_at: row.get("received_at"),
        })
        .collect();

    Ok(events)
}
