# 01. Matriz RACI por Épicas y Entregables

> **Referencias:** [INDICACIONES.md](../../INDICACIONES.md) · [README.md](./README.md) · [02-matriz-trazabilidad.md](./02-matriz-trazabilidad.md)

---

## Convención RACI y reglas de gobierno

| Rol | Significado | Regla en CARBOOK |
| :--- | :--- | :--- |
| **`R`** | **Responsible** (Ejecutor) | Implementa, prueba o redacta el entregable en su rama y abre el Pull Request. |
| **`A`** | **Accountable** (Aprobador único) | **Exactamente una persona (`A` o `A/R`) por fila** responde por el cumplimiento de la rúbrica y aprueba el merge. |
| **`C`** | **Consulted** (Consultado) | Revisa contratos compartidos (`.proto`, eventos JSON, HTTP) y aprueba el PR cruzado. |
| **`I`** | **Informed** (Informado) | Conoce el resultado para integrar o documentar su tramo sin bloquearse. |

*(Nota: **`A/R`** indica que el mismo integrante ejecuta el ticket y es su único aprobador responsable de cierre).*

---

## Matriz RACI completa (`EP-01` a `EP-06`)

### EP-01 · Infraestructura, Base de Datos y Contratos Base

| Ticket | Entregable / Tarea | Dev 1 (Java/Gateway) | Dev 2 (Python/RMQ) | Dev 3 (Go/Rust/OTel) |
| :--- | :--- | :---: | :---: | :---: |
| `CBK-01` | `docker-compose.yml` unificado (`carbook-net`) y `.env.example` sin secretos | **`A/R`** | `C` | `C` |
| `CBK-02` | Inicialización PostgreSQL con 4 esquemas y roles aislados (`init.sql`) | **`A/R`** | `C` | `C` |
| `CBK-03` | Topología RabbitMQ (`carpool.events`, colas durables, retry TTL y DLQ) | `C` | **`A/R`** | `C` |
| `CBK-04` | Contrato gRPC `proto/route_matcher.proto` y generación de stubs Go/Java | `C` | `I` | **`A/R`** |
| `CBK-05` | `eureka-server` + `api-gateway` (enrutamiento a Java, Python y Rust SSE) | **`A/R`** | `C` | `C` |

### EP-02 · `rides-service` (Java · Spring Boot · Obligatorio)

| Ticket | Entregable / Tarea | Dev 1 (Java/Gateway) | Dev 2 (Python/RMQ) | Dev 3 (Go/Rust/OTel) |
| :--- | :--- | :---: | :---: | :---: |
| `CBK-06` | CRUD rutas (`POST/GET /api/v1/routes`), `available_seats` y entidad `ride_requests` | **`A/R`** | `I` | `I` |
| `CBK-07` | Cliente gRPC hacia Go (`deadline 2000ms`) y cliente REST hacia Python (`/quote`) | **`A/R`** | `C` | `C` |
| `CBK-08` | Orquestador Saga (`PENDING_VALIDATION` → `SEAT_RESERVED` / `FAILED_VALIDATION`) y consulta `GET /ride-requests/{id}` | **`A/R`** | `C` | `C` |
| `CBK-09` | Transactional Outbox (`outbox_events` + scheduler + Publisher Confirms) | **`A/R`** | `C` | `I` |
| `CBK-10` | Consumidor `rides.contribution-results.q` + `processed_events` + compensación real (`available_seats + 1`) + Resilience4j | **`A/R`** | `C` | `I` |

### EP-03 · `contributions-service` (Python · FastAPI · Obligatorio)

| Ticket | Entregable / Tarea | Dev 1 (Java/Gateway) | Dev 2 (Python/RMQ) | Dev 3 (Go/Rust/OTel) |
| :--- | :--- | :---: | :---: | :---: |
| `CBK-11` | API REST Python (`POST /api/v1/contributions/quote`, `GET /wallets/{studentId}`) y seed de billeteras | `C` | **`A/R`** | `I` |
| `CBK-12` | Consumidor `contributions.seat-reserved.q` + débito/rechazo (`ContributionApproved` / `ContributionRejected`) | `C` | **`A/R`** | `I` |
| `CBK-13` | Idempotencia (`processed_events`), ACK manual, reintentos limitados (x3) y enrutamiento a DLQ | `I` | **`A/R`** | `C` |

### EP-04 · `route-matcher-service` (Go · gRPC · Obligatorio)

| Ticket | Entregable / Tarea | Dev 1 (Java/Gateway) | Dev 2 (Python/RMQ) | Dev 3 (Go/Rust/OTel) |
| :--- | :--- | :---: | :---: | :---: |
| `CBK-14` | Servidor gRPC Go (`EvaluateDropoffProximity` con Haversine y `proximity_evaluations`) | `C` | `I` | **`A/R`** |
| `CBK-15` | Consumidor RabbitMQ `geo.ride-lifecycle.q` (`RideConfirmed` / `RideCancelled`) y `confirmed_dropoffs` | `C` | `I` | **`A/R`** |
| `CBK-16` | Idempotencia (`processed_events`), ACK manual y DLQ en Go | `I` | `C` | **`A/R`** |

### EP-05 · Ampliaciones Voluntarias (Rust, Jaeger y Frontend)

| Ticket | Entregable / Tarea | Dev 1 (Java/Gateway) | Dev 2 (Python/RMQ) | Dev 3 (Go/Rust/OTel) |
| :--- | :--- | :---: | :---: | :---: |
| `CBK-17` | `audit-stream-service` en Rust (`tokio` + `lapin` `#` + `sqlx` `audit_schema` + `axum` SSE) | `I` | `C` | **`A/R`** |
| `CBK-18` | `carbook-cli` en Rust (`clap` + `reqwest` + `tonic` + `lapin`) para automatizar `P01`–`P10` | `C` | `C` | **`A/R`** |
| `CBK-19` | Instrumentación OpenTelemetry (`traceparent`) + `jaeger` en Gateway, Java, Python, Go y Rust | `R` | `R` | **`A/R`** |
| `CBK-20` | `carbook-web` (React + TypeScript + Vite + Nginx + Leaflet + SSE, `ADR-007`) conectado al Gateway | `C` | **`A/R`** | `C` |

### EP-06 · Validación `P01`–`P10` y Entregables Finales

| Ticket | Entregable / Tarea | Dev 1 (Java/Gateway) | Dev 2 (Python/RMQ) | Dev 3 (Go/Rust/OTel) |
| :--- | :--- | :---: | :---: | :---: |
| `CBK-21` | Ejecución y evidencias de `P01`, `P07`, `P08` (Saga, compensación y Outbox) | **`A/R`** | `R` | `C` |
| `CBK-22` | Ejecución y evidencias de `P02`–`P06` (consumidor caído, duplicado, transitorio y DLQ) + colección HTTP | `C` | **`A/R`** | `R` |
| `CBK-23` | Ejecución y evidencias de `P09`, `P10` (`grpcurl`, fallo Go `503` + recuperación) y trazas Jaeger | `R` | `I` | **`A/R`** |
| `CBK-24` | `README.md` final, tabla de contribuciones, PDF Moodle y video YouTube (5–8 min, 3 voces) | **`A`** | `R` | `R` |

---

## Balance de carga por integrante

| Integrante | Tickets como `A` / `A/R` | Tickets como `R` adicional | Épicas principales |
| :--- | :---: | :---: | :--- |
| **Dev 1 · Java / Saga / Gateway** | **10** (`CBK-01, 02, 05, 06, 07, 08, 09, 10, 21`) + `A` en `CBK-24` | **2** (`CBK-19, 23`) | `EP-01`, `EP-02`, `EP-06` |
| **Paulo (`@Soulsilver-awsd`) · Dev 2 · Python / RabbitMQ / Web** | **6** (`CBK-03, 11, 12, 13, 20, 22`) | **3** (`CBK-19, 21, 24`) | `EP-01`, `EP-03`, `EP-05`, `EP-06` |
| **Dev 3 · Go gRPC / Rust / Observabilidad** | **8** (`CBK-04, 14, 15, 16, 17, 18, 19, 23`) | **2** (`CBK-22, 24`) | `EP-01`, `EP-04`, `EP-05`, `EP-06` |
| **Total** | **24 tickets (`100%` cobertura con 1 único `A` por fila)** | — | `EP-01`–`EP-06` |
