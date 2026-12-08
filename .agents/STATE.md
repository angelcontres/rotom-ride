# Estado Actual del Proyecto (Handoff Vivo)

- **Fase actual:** Diseño/documentación. No existe código de servicios ni pipeline de build todavía.
- **Última actualización:** 2026-12-07
- **Fuente de verdad de alcance:** `INDICACIONES.md` (reto técnico integrador, pruebas `P01`–`P10`, rúbrica).

## Documentación lista (`docs/`)
- **SRS** (`docs/SRS/`): introducción/alcance, arquitectura y componentes, requisitos funcionales (`RF-*`), no funcionales (`RNF-*`), plan de pruebas `P01`–`P10`, entregables y rúbrica.
- **SAD** (`docs/SAD/`): vistas C4, flujos Saga/resiliencia, datos y contratos (PostgreSQL, REST, `.proto`, RabbitMQ), despliegue/observabilidad/seguridad, índice de ADRs.
- **ADR** (`docs/ADR/`): `ADR-001`–`ADR-006` + plantilla `000-template.md`.
- **Planificación** (`docs/planificacion/`): matriz RACI (`EP-01`–`EP-06`) y matriz de trazabilidad (`CBK-01`–`CBK-24`).
- **Wireframes** (`docs/wireframes/`) y **prototipo** autocontenido (`docs/prototype/index.html`).

## Estado de implementación
- [ ] Núcleo obligatorio — **no implementado**. Stack canónico (detalle en `docs/SAD/01` §1.5 y `docs/SAD/04` §4.1):
  - `rides-service` — Java 21 · Spring Boot 3 · `:8081` · `rides_schema` / `rides_user`.
  - `contributions-service` — Python 3.12 · FastAPI · `:8000` · `contributions_schema` / `contributions_user`.
  - `route-matcher-service` — Go 1.22 · gRPC · `:9090` · `geo_schema` / `geo_user`.
  - `eureka-server` `:8761` + `api-gateway` `:8080`; `rabbitmq` `:5672`/`:15672` (exchange `carpool.events` topic + `carpool.dlx`); `postgres` `:5432` (PostgreSQL 16, 4 esquemas aislados).
  - Comunicaciones por DNS de Compose (sin IPs fijas); gRPC Java→Go con deadline `2000 ms`.
- [ ] Ampliaciones voluntarias (Rust `audit-stream-service` `:8090`/`carbook-cli`, OpenTelemetry/Jaeger `:4317`/`:16686`, Resilience4j, `carbook-web` `:3000`) — **no implementadas**.
- [ ] Pruebas `P01`–`P10` — **no ejecutadas** (no hay sistema en ejecución).

> La hoja de ruta por tickets `CBK-01`–`CBK-24` y sus criterios de aceptación están en `docs/planificacion/02-matriz-trazabilidad.md`.

## Notas de continuidad para el siguiente agente
- Este repositorio es **solo documentación** hoy. No inventes pipelines (`npm`, `go test`, `mvn`, `cargo`) que aún no existen; verifica antes de proponer comandos.
- Mantén la consistencia entre SRS, SAD, ADR y la matriz de trazabilidad al cambiar requisitos.
- Al agregar un ADR, regístralo en **dos** tablas: `docs/ADR/README.md` y `docs/SAD/05-decisiones-arquitectonicas-adr.md`.
- Actualiza este archivo al cerrar cada tarea.
