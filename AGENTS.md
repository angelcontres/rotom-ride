# CARBOOK · Rotom Ride

Biblioteca de Carros Estudiantil: carpooling universitario entre pares, sin
despachador centralizado. Saga orquestada en Java, REST a Python, gRPC a Go
y eventos por RabbitMQ. Arquitectura y servicios: README.md.

## Fuentes de verdad (en este orden)

1. INDICACIONES.md — enunciado oficial, pruebas P01–P10 y rúbrica.
2. docs/ADR/ — decisiones aceptadas (ADR-001 a ADR-007).
3. docs/SAD/ — diseño, contratos y despliegue.
4. docs/SRS/ — requisitos RF-*/RNF-* y plan de pruebas.

Si hay contradicción entre documentos, señálala; no la resuelvas en silencio.

## Estado actual del repo

La implementación avanza por épicas sobre `docs/`: `EP-01` (infra/contratos), `EP-02` (`rides-service` Java), `EP-03` (`contributions-service` Python), `EP-04` (`route-matcher-service` Go), `EP-05` casi completo (`audit-stream-service` + `carbook-cli` en Rust, `Resilience4j`, `OpenTelemetry` + Jaeger) y `CBK-23` (`P09`–`P10` en vivo) están implementados en `main`; restan `CBK-20` (`carbook-web` en React + Vite según `ADR-007`, voluntario), `CBK-22` (evidencias `P02`–`P06`, PR #47 abierto) y `CBK-24` (PDF Moodle y video YouTube); `CBK-21` (`P01`/`P07`/`P08`) ya está mergeado en `main` (PR #46). Consulta `.agents/STATE.md` antes de asumir que un servicio o comando ya existe.

## Según la tarea, consulta

| Tarea | Fuente |
| :--- | :--- |
| Contratos REST / gRPC / RabbitMQ y modelo de datos | docs/SAD/03-datos-y-contratos.md |
| Saga, Outbox, idempotencia, reintentos y DLQ | docs/SAD/02-flujos-saga-y-resiliencia.md |
| Esquemas PostgreSQL y propiedad de datos | docs/SAD/03 §3.1 y docs/ADR/ADR-004 |
| Despliegue, puertos y variables de entorno | docs/SAD/04-despliegue-observabilidad-y-seguridad.md |
| Pruebas P01–P10 y evidencias | docs/SRS/05-plan-de-pruebas.md |
| Tickets, responsables y trazabilidad CBK-* | docs/planificacion/02-matriz-trazabilidad.md |
| Validación de entrada (REST `422`, gRPC `InvalidArgument`, evento inválido→DLQ) | .agents/skills/data-validation/SKILL.md |
| Frontend React SPA (`carbook-web`): arquitectura, API, mapas, diseño | .agents/skills/react-frontend/SKILL.md + docs/wireframes/WIREFRAMES.md |
| Estilos: tokens, CSS Modules, Leaflet override | .agents/skills/css-architecture/SKILL.md |

## Comandos

- Infra: `docker compose --env-file .env.example up -d --wait postgres rabbitmq`
  (el servicio one-shot `rabbitmq-topology` aplica la topología al arrancar).
- Java (`eureka-server`, `api-gateway`, `rides-service`): `mvn -f services/<servicio>/pom.xml test`
- Go (`route-matcher-service`): `go test -v ./...` y `go build ./...` dentro de `services/route-matcher-service`.
- Python (`contributions-service`): `uv run --project services/contributions-service pytest -q` (o `uv run pytest -q` dentro de `services/contributions-service`).
- Rust (`audit-stream-service`, `carbook-cli`): `cargo test` dentro de `services/audit-stream-service` o `tools/carbook-cli`.

## Al terminar un cambio

- Actualiza la documentación dueña (SRS/SAD/ADR/trazabilidad) en el mismo cambio.
- Si el cambio toca el flujo distribuido, deja evidencia reproducible de la
  prueba Pxx afectada (script, logs con correlationId/eventId, estado de colas/DB).
- Trabaja por ticket CBK-*; no inventes responsables ni usuarios (RACI está
  incompleto para Dev 2 y Dev 3).
- Nunca subas secretos reales: solo .env.example.
- Actualiza `.agents/STATE.md` (handoff vivo) con lo hecho, lo pendiente y las decisiones nuevas.

## Frontend (`carbook-web`) — React SPA

El frontend de CARBOOK se implementa como **SPA React + Vite** en `frontend/`,
servida en `:3000` y conectada **solo** al `api-gateway` (`:8080`).

- Arquitectura feature-based y sistema de diseño: `.agents/skills/react-frontend/SKILL.md`.
- Tokens/CSS Modules y overrides de Leaflet: `.agents/skills/css-architecture/SKILL.md`.
- Fuente de verdad visual: `docs/wireframes/WIREFRAMES.md` (`W01`–`W04`) y el
  prototipo `docs/prototype/index.html`; de ahí salen las tokens, no se inventan.
- Contratos consumidos: `docs/SAD/03` (REST `/api/v1/*`), SSE de auditoría
  (`ADR-002`) y estados de la Saga (`docs/SAD/02`).

> **Contradicción abierta (no corregir en `docs/`):** `README.md`, `docs/SAD/01`,
> `docs/SAD/04` y la matriz de trazabilidad describen `carbook-web` como
> **Nginx + HTML/JS**; el equipo decidió implementarlo en **React + Vite**. Las
> reglas agénticas siguen esta decisión; `docs/` queda pendiente de actualizar
> cuando se autorice.

## Configuración de agentes (`.agents/`)

- `.agents/STATE.md` — handoff vivo entre sesiones: léelo al iniciar y actualízalo al cerrar una tarea.
- `.agents/skills/data-validation/SKILL.md` — doble validación (REST `422`, gRPC `InvalidArgument`, evento inválido→DLQ) gobernada por `docs/SAD/03`; incluye validación de coordenadas para `route-matcher-service`.
- `.agents/skills/react-frontend/SKILL.md` — frontend React SPA: feature-based, `httpClient`, Leaflet/CartoDB Dark, consumo del Gateway (`:8080`) y SSE de auditoría.
- `.agents/skills/css-architecture/SKILL.md` — tokens del prototipo + CSS Modules por componente (sin CSS monolítico).
- `.opencode/opencode.json` — carga `AGENTS.md` + `.agents/STATE.md` como instrucciones (OpenCode lee config de proyecto desde `.opencode/` o la raíz).
- `.agents/GEMINI.md` y `.agents/.windsurfrules.md` — directivas equivalentes para Gemini y Windsurf; apuntan a este `AGENTS.md` y a `STATE.md`.
