# Estado Actual del Proyecto (Handoff Vivo)

- **Fase actual:** Entrega final (`CBK-24` en rama `feat/cbk-24-entrega-final`). `EP-01`–`EP-04`, `CBK-17`–`CBK-19`, `CBK-21`–`CBK-23` (`P01`–`P10`), `README.md`, guion storytelling y PDF Moodle completados. Solo resta grabar/subir video YouTube (pegando URL en PDF/`README.md`) y `CBK-20` (`carbook-web`, voluntario).
- **Última actualización:** 2026-12-08
- **Fuente de verdad de alcance:** `INDICACIONES.md` (reto técnico integrador, pruebas `P01`–`P10`, rúbrica).

## Documentación lista (`docs/`)
- **SRS** (`docs/SRS/`): introducción/alcance, arquitectura y componentes, requisitos funcionales (`RF-*`), no funcionales (`RNF-*`), plan de pruebas `P01`–`P10`, entregables y rúbrica.
- **SAD** (`docs/SAD/`): vistas C4, flujos Saga/resiliencia, datos y contratos (PostgreSQL, REST, `.proto`, RabbitMQ), despliegue/observabilidad/seguridad, índice de ADRs.
- **ADR** (`docs/ADR/`): `ADR-001`–`ADR-007` + plantilla `000-template.md` (`ADR-007` formaliza React + TypeScript + Vite + Nginx para `carbook-web`).
- **Planificación** (`docs/planificacion/`): matriz RACI (`EP-01`–`EP-06`) y matriz de trazabilidad (`CBK-01`–`CBK-24`).
- **Wireframes** (`docs/wireframes/`) y **prototipo** autocontenido (`docs/prototype/index.html`).

## Estado de implementación
- [x] **EP-01 hecho:** `docker-compose.yml` + `.env.example`, PostgreSQL con 4 esquemas/roles aislados (`infra/postgres/`), topología RabbitMQ aplicada al arrancar (`infra/rabbitmq/` + servicio one-shot), `proto/route_matcher.proto` con stubs Go (versionados) y Java (vía Maven) compilando, `eureka-server` + `api-gateway` reales y `rides-service` (solo esqueleto de arranque/registro) en Eureka.
- [x] **`CBK-06` (`rides-service`):** migración Flyway `V1__init_rides_schema.sql` (`rides_schema.routes` con `waypoints` JSONB y `rides_schema.ride_requests`), entidades JPA, repositorios, validación `422` y endpoints `POST /api/v1/routes` y `GET /api/v1/routes` (en rama `feat/cbk-06-rides-routes-crud`).
- [x] **`CBK-07` (`rides-service`):** cliente gRPC `RouteMatcherGrpcClient` (`route-matcher-service:9090`, deadline `2000 ms`, mapeo `DEADLINE_EXCEEDED`/`UNAVAILABLE` → `503`) y cliente REST `ContributionsRestClient` (`POST /api/v1/contributions/quote` propagando `correlationId`) en rama `feat/cbk-07-grpc-rest-clients`.
- [x] **`CBK-08` (`rides-service`):** `RideSagaOrchestrator`, bloqueo atómico de cupo (`available_seats - 1`) y endpoints `POST /api/v1/ride-requests` (`202`/`409`/`422`/`503`) y `GET /api/v1/ride-requests/{requestId}` en rama `feat/cbk-08-saga-orchestrator`.
- [x] **`CBK-09` (`rides-service`):** migración Flyway `V2__add_outbox_events.sql`, `OutboxService` (ACID junto a `available_seats - 1` y `SEAT_RESERVED`), `RabbitEventPublisher` (`delivery_mode = 2` + Publisher Confirms) y `OutboxDispatcher` (`@Scheduled` con backoff) en rama `feat/cbk-09-transactional-outbox`.
- [x] **`CBK-10` (`rides-service`):** migración `V3__add_processed_events.sql`, consumidor manual-ACK `ContributionResultsListener` (`rides.contribution-results.q`), `ContributionResultHandler` (`CONFIRMED` + `RideConfirmed` / compensación `available_seats + 1` + `CANCELLED_COMPENSATED` + `RideCancelled` + deduplicación `P04`), y `Resilience4j` (`routeMatcherGrpc`, `contributionsQuoteRest`) en rama `feat/cbk-10-consumer-compensation-resilience`.
- [x] **EP-02 hecho (`rides-service`, Java):** `CBK-06`–`CBK-10` mergeados en `main` (rutas/cupos, cliente gRPC `2000ms`, cliente REST Python, Orquestador Saga, Transactional Outbox + Publisher Confirms, consumidor `rides.contribution-results.q`, compensación real `available_seats + 1` y Resilience4j).
- [x] **EP-03 hecho (`contributions-service`, Python):** `CBK-11`–`CBK-13` mergeados en `main` (`POST /api/v1/contributions/quote`, `GET /api/v1/wallets/{studentId}`, semilla `student-ana`/`student-luis`, consumidor manual-ACK `contributions.seat-reserved.q`, Publisher Confirms, idempotencia en `processed_events`, reintentos acotados vía `contributions.seat-reserved.retry.q` con TTL 2000ms y DLQ `contributions.seat-reserved.dlq`).
- [x] **EP-04 hecho (`route-matcher-service`, Go):** `CBK-14`–`CBK-16` mergeados en `main` (servidor gRPC `EvaluateDropoffProximity` con Haversine, validación `InvalidArgument`, persistencia `geo_schema.proximity_evaluations`, consumidor RabbitMQ `geo.ride-lifecycle.q` para `RideConfirmed`/`RideCancelled`, `confirmed_dropoffs`, idempotencia en `processed_events`, ACK manual, reintentos vía `geo.ride-lifecycle.retry.q` y DLQ `geo.ride-lifecycle.dlq`, `Dockerfile` multi-stage y pruebas unitarias).
- [x] **`CBK-21` hecho (`P01`, `P07`, `P08` en vivo, rama `feat/cbk-21-evidencias-p01-p07-p08`):** `scripts/verify-p01-p07-p08.sh` y evidencias reales en `docs/evidencias/P01-P07-P08-saga-outbox.md` (flujo `CONFIRMED`, compensación `CANCELLED_COMPENSATED` + `available_seats + 1`, caída de RabbitMQ con `outbox_events(PENDING)` y despacho `SENT` al reiniciar).
- [x] **`CBK-22` hecho (`P02`–`P06` en vivo, rama `feat/cbk-22-evidencias-p02-p06`):** `scripts/verify-p02-p06.sh`, colección Postman `docs/evidencias/carbook-postman-collection.json` y evidencias reales en `docs/evidencias/P02-P06-rabbitmq-resiliencia.md` (`Ready`, recuperación, deduplicación `processed_events`, reintentos `retry.q` y DLQ).
- [x] **`CBK-23` hecho (`P09` y `P10` en vivo, mergeado en `main`):** `scripts/verify-p09-p10.ps1`, `scripts/verify-p09-p10.sh` y evidencias reales en `docs/evidencias/P09-P10-grpc-go.md` (`grpcurl`, `202`/`CONFIRMED`, `422` fuera de rango, caída Go `503`/`FAILED_VALIDATION` con cupo intacto y recuperación; además fijados fines de línea LF en `*.sh` vía `.gitattributes` para Windows/Docker).
- [x] **`CBK-24` (`EP-06` entrega final, rama `feat/cbk-24-entrega-final`):** `README.md` actualizado con estado `P01`–`P10` y tramos de video, guion narrativo en `docs/entrega/GUION-VIDEO-STORYTELLING.md` y PDF Moodle en `docs/entrega/CARBOOK-Entrega-Moodle.pdf` (pendiente insertar URL de YouTube tras grabar).
- [x] **`CBK-19` hecho (OpenTelemetry + Jaeger, mergeado en `main`):** Java agent en `api-gateway` y `rides-service`, `otelgrpc` + OTLP + extracción AMQP `traceparent` en `route-matcher-service` (Go), `FastAPIInstrumentor` + OTLP + propagación AMQP `traceparent` en `contributions-service` (Python) y variables OTel en `docker-compose.yml` / `.env.example`.
- [x] **`CBK-17` y `CBK-18` hechos (Rust, `EP-05`):** `services/audit-stream-service/` (`tokio` + `lapin` `#` + `sqlx` `audit_schema` + `axum` REST/SSE + `Dockerfile`) y `tools/carbook-cli/` (`clap` + `reqwest` + `lapin` + `grpcurl` para `P01`/`P04`/`P06`/`P07`/`P09`).
- [x] Núcleo obligatorio — **listo en `main`** (`EP-01`–`EP-04` mergeados; `P09`–`P10` verificadas en vivo; faltan evidencias `P01`–`P08` y entrega `CBK-24`). Stack canónico (detalle en `docs/SAD/01` §1.5 y `docs/SAD/04` §4.1):
  - `rides-service` — Java 21 · Spring Boot 3 · `:8081` · `rides_schema` / `rides_user`.
  - `contributions-service` — Python 3.12 · FastAPI · `:8000` · `contributions_schema` / `contributions_user`.
  - `route-matcher-service` — Go 1.22 · gRPC · `:9090` · `geo_schema` / `geo_user`.
  - `eureka-server` `:8761` + `api-gateway` `:8080`; `rabbitmq` `:5672`/`:15672` (exchange `carpool.events` topic + `carpool.dlx`); `postgres` `:5432` (PostgreSQL 16, 4 esquemas aislados).
  - Comunicaciones por DNS de Compose (sin IPs fijas); gRPC Java→Go con deadline `2000 ms`.
- [ ] Ampliaciones voluntarias: Rust (`audit-stream-service` `:8090` + `carbook-cli`), OpenTelemetry/Jaeger (`:4317`/`:16686`, `CBK-19`) y `Resilience4j` **implementados**; resta `carbook-web` (`:3000`, `CBK-20`).
  - **Decisión 2026-12-08 (`ADR-007`):** `carbook-web` se implementa como **SPA React + TypeScript + Vite** (carpeta `frontend/`, servida por Nginx) y la documentación (`README.md`, `docs/SAD/*`, `docs/planificacion/*`) ya fue alineada a `ADR-007`. Reglas de desarrollo en `.agents/skills/react-frontend/` y `.agents/skills/css-architecture/`.
- [x] Pruebas `P01`–`P10` — **100 % ejecutadas y documentadas** (`docs/evidencias/P01-P07-P08-saga-outbox.md`, `P02-P06-rabbitmq-resiliencia.md`, `P09-P10-grpc-go.md`).

> La hoja de ruta por tickets `CBK-01`–`CBK-24` y sus criterios de aceptación están en `docs/planificacion/02-matriz-trazabilidad.md`.

## Notas de continuidad para el siguiente agente
- El repo tiene implementados `EP-01`–`EP-04`, `CBK-17`/`CBK-18` (Rust), `CBK-19` (Jaeger), `CBK-23` (`P09`–`P10`), `ADR-007` (React en frontend) y documentación/`README.md` actualizados; restan `CBK-20` (`carbook-web` en React, voluntario), `CBK-21`/`CBK-22` (`P01`–`P08`) y el PDF/video final (`CBK-24`). Los comandos reales están en la sección «Comandos» de `AGENTS.md`.
- Ángel (`@angelcontres`) asumió el rol **Dev 3 (Go gRPC / Rust / Observabilidad)**.
- Paulo (`@Soulsilver-awsd`) asumió el rol **Dev 2 (Python/RabbitMQ/Web)**: CBK-11, CBK-12, CBK-13, CBK-20 y CBK-22 como responsable; no asignarle issues donde solo figura como apoyo (R).
- Flujo de ramas del EP-01: secuencial y apilado; tras un squash a `main`, la rama siguiente se rebasó sobre el nuevo `main` descartando el commit ya absorbido. Si se repite ese flujo, mergear con squash y rebasar la siguiente rama antes de mergearla.
- Mantén la consistencia entre SRS, SAD, ADR y la matriz de trazabilidad al cambiar requisitos.
- Al agregar un ADR, regístralo en **dos** tablas: `docs/ADR/README.md` y `docs/SAD/05-decisiones-arquitectonicas-adr.md`.
- Actualiza este archivo al cerrar cada tarea.
