# CARBOOK · Rotom Ride

Biblioteca de Carros Estudiantil: carpooling universitario entre pares, sin
despachador centralizado. Saga orquestada en Java, REST a Python, gRPC a Go
y eventos por RabbitMQ. Arquitectura y servicios: README.md.

## Fuentes de verdad (en este orden)

1. INDICACIONES.md — enunciado oficial, pruebas P01–P10 y rúbrica.
2. docs/ADR/ — decisiones aceptadas (ADR-001 a ADR-006).
3. docs/SAD/ — diseño, contratos y despliegue.
4. docs/SRS/ — requisitos RF-*/RNF-* y plan de pruebas.

Si hay contradicción entre documentos, señálala; no la resuelvas en silencio.

## Estado actual del repo

La implementación avanza por épicas sobre `docs/`: `EP-01` (infra/contratos), `EP-02` (`rides-service` Java), `EP-03` (`contributions-service` Python), `EP-04` (`route-matcher-service` Go) y parte de `EP-05` (`audit-stream-service` + `carbook-cli` en Rust, Resilience4j) están implementados; restan `CBK-19` (Jaeger), `CBK-20` (`carbook-web`) y `EP-06` (evidencias `P01`–`P10` y entrega). Consulta `.agents/STATE.md` antes de asumir que un servicio o comando ya existe.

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

## Configuración de agentes (`.agents/`)

- `.agents/STATE.md` — handoff vivo entre sesiones: léelo al iniciar y actualízalo al cerrar una tarea.
- `.agents/skills/data-validation/SKILL.md` — doble validación (REST `422`, gRPC `InvalidArgument`, evento inválido→DLQ) gobernada por `docs/SAD/03`; incluye validación de coordenadas para `route-matcher-service`.
- `.opencode/opencode.json` — carga `AGENTS.md` + `.agents/STATE.md` como instrucciones (OpenCode lee config de proyecto desde `.opencode/` o la raíz).
- `.agents/GEMINI.md` y `.agents/.windsurfrules.md` — directivas equivalentes para Gemini y Windsurf; apuntan a este `AGENTS.md` y a `STATE.md`.
