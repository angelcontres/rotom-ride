# audit-stream-service (Rust · Tokio + Lapin + SQLx + Axum)

Ampliación voluntaria (`CBK-17` / `ADR-005`) desacoplada del camino crítico de la Saga.

## Qué hace
- Consume todos los mensajes de `carpool.events` (cola `audit.all-events.q`, binding `#`) con ACK manual e inserción idempotente (`ON CONFLICT (event_id) DO NOTHING`) en `audit_schema.saga_audit_events`.
- Expone `GET /api/v1/audit/sagas/{correlationId}` para consultar la línea de tiempo ordenada de una Saga.
- Expone `GET /api/v1/audit/stream` (`text/event-stream` SSE) para monitoreo en vivo desde `carbook-web`.

## Comandos

```bash
cargo test
cargo build --release
```
