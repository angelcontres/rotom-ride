# Estado Actual del Proyecto (Handoff Vivo)

- **Fase actual:** Implementación. EP-01 y `CBK-06`–`CBK-09` mergeados en `main`. `CBK-10` implementado en rama `feat/cbk-10-consumer-compensation-resilience` (cierra EP-02 Java). Siguen EP-03 (Python), EP-04 (Go).
- **Última actualización:** 2026-12-08
- **Fuente de verdad de alcance:** `INDICACIONES.md` (reto técnico integrador, pruebas `P01`–`P10`, rúbrica).

## Documentación lista (`docs/`)
- **SRS** (`docs/SRS/`): introducción/alcance, arquitectura y componentes, requisitos funcionales (`RF-*`), no funcionales (`RNF-*`), plan de pruebas `P01`–`P10`, entregables y rúbrica.
- **SAD** (`docs/SAD/`): vistas C4, flujos Saga/resiliencia, datos y contratos (PostgreSQL, REST, `.proto`, RabbitMQ), despliegue/observabilidad/seguridad, índice de ADRs.
- **ADR** (`docs/ADR/`): `ADR-001`–`ADR-006` + plantilla `000-template.md`.
- **Planificación** (`docs/planificacion/`): matriz RACI (`EP-01`–`EP-06`) y matriz de trazabilidad (`CBK-01`–`CBK-24`).
- **Wireframes** (`docs/wireframes/`) y **prototipo** autocontenido (`docs/prototype/index.html`).

## Estado de implementación
- [x] **EP-01 hecho:** `docker-compose.yml` + `.env.example`, PostgreSQL con 4 esquemas/roles aislados (`infra/postgres/`), topología RabbitMQ aplicada al arrancar (`infra/rabbitmq/` + servicio one-shot), `proto/route_matcher.proto` con stubs Go (versionados) y Java (vía Maven) compilando, `eureka-server` + `api-gateway` reales y `rides-service` (solo esqueleto de arranque/registro) en Eureka.
- [x] **`CBK-06` (`rides-service`):** migración Flyway `V1__init_rides_schema.sql` (`rides_schema.routes` con `waypoints` JSONB y `rides_schema.ride_requests`), entidades JPA, repositorios, validación `422` y endpoints `POST /api/v1/routes` y `GET /api/v1/routes` (en rama `feat/cbk-06-rides-routes-crud`).
- [x] **`CBK-07` (`rides-service`):** cliente gRPC `RouteMatcherGrpcClient` (`route-matcher-service:9090`, deadline `2000 ms`, mapeo `DEADLINE_EXCEEDED`/`UNAVAILABLE` → `503`) y cliente REST `ContributionsRestClient` (`POST /api/v1/contributions/quote` propagando `correlationId`) en rama `feat/cbk-07-grpc-rest-clients`.
- [x] **`CBK-08` (`rides-service`):** `RideSagaOrchestrator`, bloqueo atómico de cupo (`available_seats - 1`) y endpoints `POST /api/v1/ride-requests` (`202`/`409`/`422`/`503`) y `GET /api/v1/ride-requests/{requestId}` en rama `feat/cbk-08-saga-orchestrator`.
- [x] **`CBK-09` (`rides-service`):** migración Flyway `V2__add_outbox_events.sql`, `OutboxService` (ACID junto a `available_seats - 1` y `SEAT_RESERVED`), `RabbitEventPublisher` (`delivery_mode = 2` + Publisher Confirms) y `OutboxDispatcher` (`@Scheduled` con backoff) en rama `feat/cbk-09-transactional-outbox`.
- [x] **`CBK-10` (`rides-service`):** migración `V3__add_processed_events.sql`, consumidor manual-ACK `ContributionResultsListener` (`rides.contribution-results.q`), `ContributionResultHandler` (`CONFIRMED` + `RideConfirmed` / compensación `available_seats + 1` + `CANCELLED_COMPENSATED` + `RideCancelled` + deduplicación `P04`), y `Resilience4j` (`routeMatcherGrpc`, `contributionsQuoteRest`) en rama `feat/cbk-10-consumer-compensation-resilience`.
- [ ] Núcleo obligatorio — **en curso** (EP-02 Java completo pendiente de merge; restan EP-03 Python y EP-04 Go). Stack canónico (detalle en `docs/SAD/01` §1.5 y `docs/SAD/04` §4.1):
  - `rides-service` — Java 21 · Spring Boot 3 · `:8081` · `rides_schema` / `rides_user`.
  - `contributions-service` — Python 3.12 · FastAPI · `:8000` · `contributions_schema` / `contributions_user`.
  - `route-matcher-service` — Go 1.22 · gRPC · `:9090` · `geo_schema` / `geo_user`.
  - `eureka-server` `:8761` + `api-gateway` `:8080`; `rabbitmq` `:5672`/`:15672` (exchange `carpool.events` topic + `carpool.dlx`); `postgres` `:5432` (PostgreSQL 16, 4 esquemas aislados).
  - Comunicaciones por DNS de Compose (sin IPs fijas); gRPC Java→Go con deadline `2000 ms`.
- [ ] Ampliaciones voluntarias (Rust `audit-stream-service` `:8090`/`carbook-cli`, OpenTelemetry/Jaeger `:4317`/`:16686`, Resilience4j, `carbook-web` `:3000`) — **no implementadas**.
- [ ] Pruebas `P01`–`P10` — **no ejecutadas** como escenarios formales (solo verificaciones parciales de infraestructura y registro en Eureka durante EP-01).

> La hoja de ruta por tickets `CBK-01`–`CBK-24` y sus criterios de aceptación están en `docs/planificacion/02-matriz-trazabilidad.md`.

## Notas de continuidad para el siguiente agente
- El repo **ya no es solo documentación**: hay código del EP-01 (Java: `eureka-server`, `api-gateway`, esqueleto de `rides-service`; Go: solo stubs generados bajo `services/route-matcher-service/gen/`; en ramas secuenciales `feat/cbk-11-contributions-service`, `feat/cbk-12-rabbitmq-consumer` y `feat/cbk-13-consumer-resilience` están implementados la API de `contributions-service` y su consumidor RabbitMQ idempotente (cotización, billeteras, semilla, débito/rechazo, reintentos y DLQ; CBK-11 a CBK-13, con tests) pendientes de merge, y Rust aún no existe). Los comandos reales están en la sección «Comandos» de `AGENTS.md`; verifica el tooling antes de proponer otros.
- Paulo (`@Soulsilver-awsd`) asumió el rol **Dev 2 (Python/RabbitMQ/Web)**: CBK-11, CBK-12, CBK-13, CBK-20 y CBK-22 como responsable; no asignarle issues donde solo figura como apoyo (R).
- Flujo de ramas del EP-01: secuencial y apilado; tras un squash a `main`, la rama siguiente se rebasó sobre el nuevo `main` descartando el commit ya absorbido. Si se repite ese flujo, mergear con squash y rebasar la siguiente rama antes de mergearla.
- Mantén la consistencia entre SRS, SAD, ADR y la matriz de trazabilidad al cambiar requisitos.
- Al agregar un ADR, regístralo en **dos** tablas: `docs/ADR/README.md` y `docs/SAD/05-decisiones-arquitectonicas-adr.md`.
- Actualiza este archivo al cerrar cada tarea.
