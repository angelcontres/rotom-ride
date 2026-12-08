# Registro de Decisiones Arquitectónicas (ADR) · CARBOOK

**Plataforma:** **CARBOOK** — Biblioteca de Carros Estudiantil  
**Referencias:** [INDICACIONES.md](../../INDICACIONES.md) · [SRS](../SRS/README.md) · [SAD](../SAD/README.md)

Este directorio sigue un formato **ADR modular** (un archivo por decisión arquitectónica) para mantener trazabilidad individual entre requisitos del SRS, diseño en el SAD, pruebas experimentales (`P01`–`P10`) y futuras evoluciones del equipo.

---

## Catálogo de decisiones

| ID | Título | Estado | Alcance | Archivo |
| :--- | :--- | :--- | :--- | :--- |
| **Template** | Plantilla estándar para nuevos ADRs | Activa | Proceso | [000-template.md](./000-template.md) |
| **ADR-001** | Saga por Orquestación en `rides-service` frente a Coreografía | Aceptada | Núcleo obligatorio (`RF-C1`) | [ADR-001-saga-orquestacion-rides-service.md](./ADR-001-saga-orquestacion-rides-service.md) |
| **ADR-002** | Selección de protocolos: REST vs. gRPC vs. RabbitMQ vs. SSE | Aceptada | Núcleo + SSE (`RF-D7`) | [ADR-002-seleccion-protocolos-rest-grpc-rabbitmq-sse.md](./ADR-002-seleccion-protocolos-rest-grpc-rabbitmq-sse.md) |
| **ADR-003** | Transactional Outbox y Consumidores Idempotentes (`processed_events`) | Aceptada | Núcleo obligatorio (`RF-C5`, `RF-C6`) | [ADR-003-transactional-outbox-e-idempotencia.md](./ADR-003-transactional-outbox-e-idempotencia.md) |
| **ADR-004** | Aislamiento lógico por esquemas en PostgreSQL | Aceptada | Núcleo obligatorio (`RNF-06`) | [ADR-004-aislamiento-esquemas-postgresql.md](./ADR-004-aislamiento-esquemas-postgresql.md) |
| **ADR-005** | Incorporación de Rust (`audit-stream-service` y `carbook-cli`) | Aceptada | Ampliación voluntaria | [ADR-005-rol-rust-auditoria-y-cli.md](./ADR-005-rol-rust-auditoria-y-cli.md) |
| **ADR-006** | OpenTelemetry + Jaeger y Resilience4j | Aceptada | Ampliación voluntaria | [ADR-006-observabilidad-jaeger-y-resilience4j.md](./ADR-006-observabilidad-jaeger-y-resilience4j.md) |
| **ADR-007** | Uso de React + TypeScript + Vite en `carbook-web` (servido por Nginx) | Aceptada | Ampliación voluntaria (`CBK-20`) | [ADR-007-frontend-react-vite-carbook-web.md](./ADR-007-frontend-react-vite-carbook-web.md) |

---

## Convención para agregar un nuevo ADR

1. Copiar [000-template.md](./000-template.md) como `ADR-00X-titulo-corto.md`.
2. Indicar explícitamente si corresponde al **Núcleo obligatorio** o a una **Ampliación voluntaria** según [INDICACIONES.md](../../INDICACIONES.md).
3. Enlazar los requisitos SRS (`RF-*` / `RNF-*`) y las pruebas experimentales (`P01`–`P10`) afectadas.
4. Registrar el nuevo ADR en la tabla superior y en [05-decisiones-arquitectonicas-adr.md](../SAD/05-decisiones-arquitectonicas-adr.md).
