# 05. Decisiones Arquitectónicas (Resumen e Índice ADR)

> **Catálogo ADR completo:** [docs/ADR/README.md](../ADR/README.md) · **Plantilla:** [000-template.md](../ADR/000-template.md)

Las decisiones arquitectónicas de **CARBOOK** se gestionan de forma modular en [docs/ADR/](../ADR/README.md) (un documento por decisión). La siguiente tabla resume cada ADR y enlaza a su especificación completa (contexto, alternativas descartadas, compromisos y verificación en `P01`–`P10`):

| ID | Decisión resumida | Alcance | Documento completo |
| :--- | :--- | :--- | :--- |
| **ADR-001** | **Saga por Orquestación en `rides-service`** frente a coreografía pura, centralizando estados y compensación real (`available_seats + 1`). | Núcleo obligatorio (`RF-C1`, `P01`, `P07`) | [ADR-001-saga-orquestacion-rides-service.md](../ADR/ADR-001-saga-orquestacion-rides-service.md) |
| **ADR-002** | **Selección de protocolos** (`gRPC` para proximidad, `REST` para cotización/API, `RabbitMQ` para eventos de Saga, `SSE` para monitor en vivo). | Núcleo + SSE (`RF-D7`, `P01`, `P09`, `P10`) | [ADR-002-seleccion-protocolos-rest-grpc-rabbitmq-sse.md](../ADR/ADR-002-seleccion-protocolos-rest-grpc-rabbitmq-sse.md) |
| **ADR-003** | **Transactional Outbox + Consumidores Idempotentes (`processed_events`)** con ACK manual, 3 reintentos y DLQ. | Núcleo obligatorio (`RF-C5`, `RF-C6`, `P04`–`P08`) | [ADR-003-transactional-outbox-e-idempotencia.md](../ADR/ADR-003-transactional-outbox-e-idempotencia.md) |
| **ADR-004** | **Aislamiento lógico por esquemas PostgreSQL** (`rides_schema`, `contributions_schema`, `geo_schema`, `audit_schema`) con roles dedicados. | Núcleo obligatorio (`RNF-06`) | [ADR-004-aislamiento-esquemas-postgresql.md](../ADR/ADR-004-aislamiento-esquemas-postgresql.md) |
| **ADR-005** | **Rol de Rust desacoplado:** consumidor pasivo `audit-stream-service` (`#` + SSE) y CLI local `carbook-cli` para pruebas `P01`–`P10`. | Ampliación voluntaria | [ADR-005-rol-rust-auditoria-y-cli.md](../ADR/ADR-005-rol-rust-auditoria-y-cli.md) |
| **ADR-006** | **Observabilidad y resiliencia extendida:** OpenTelemetry + Jaeger (`traceparent`) y Resilience4j en `rides-service`. | Ampliación voluntaria | [ADR-006-observabilidad-jaeger-y-resilience4j.md](../ADR/ADR-006-observabilidad-jaeger-y-resilience4j.md) |
| **ADR-007** | **Frontend `carbook-web` en React + TypeScript + Vite:** SPA servida por Nginx con reverse proxy `/api/` → `api-gateway` y soporte SSE/Leaflet. | Ampliación voluntaria (`CBK-20`) | [ADR-007-frontend-react-vite-carbook-web.md](../ADR/ADR-007-frontend-react-vite-carbook-web.md) |
