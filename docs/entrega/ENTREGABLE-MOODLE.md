% CARBOOK · Rotom Ride — Entrega Final del Reto Integrador
% Más allá de REST: sistemas distribuidos orientados a eventos
% 2026-12-08

# CARBOOK · Rotom Ride — Biblioteca de Carros Estudiantil

**Asignatura / Reto:** Más allá de REST: sistemas distribuidos orientados a eventos  
**Fecha de entrega:** 2026-12-08  
**Integrantes del equipo:**
- **Carlos Fernando Patiño García** (`@carlosfernandev`) — Dev 1 · Java / Saga / Gateway
- **Paulo** (`@Soulsilver-awsd`) — Dev 2 · Python / RabbitMQ / Web
- **Ángel Alejandro Villón Panimboza** (`@angelcontres`) — Dev 3 · Go gRPC / Rust / Observabilidad

---

## 1. Enlaces de la entrega

| Recurso | Enlace |
| :--- | :--- |
| **Repositorio GitHub** | https://github.com/angelcontres/rotom-ride |
| **Video de YouTube (5–8 min, 3 voces)** | `[PENDIENTE: insertar enlace público o no listado de YouTube antes de subir a Moodle]` |
| **Guion narrativo del video** | `docs/entrega/GUION-VIDEO-STORYTELLING.md` |
| **Colección HTTP (Postman v2.1)** | `docs/evidencias/carbook-postman-collection.json` |

---

## 2. Arquitectura, protocolos y propiedad de datos

CARBOOK implementa una arquitectura distribuida políglota sin despachador centralizado, aislada por **4 esquemas independientes en PostgreSQL 16** (`ADR-004`, `RNF-06`):

| Servicio | Lenguaje / Puerto | Esquema / Usuario DB | Protocolos y responsabilidades |
| :--- | :--- | :--- | :--- |
| **`api-gateway`** | Java 21 · Spring Cloud Gateway (`:8080`) | — | Punto único de entrada HTTP (`/api/v1/routes`, `/ride-requests`, `/wallets`, `/audit`). |
| **`eureka-server`** | Java 21 · Netflix Eureka (`:8761`) | — | Descubrimiento dinámico para `rides-service`. |
| **`rides-service`** | Java 21 · Spring Boot 3 (`:8081`) | `rides_schema` (`rides_user`) | Autoridad única de la Saga (`RideSagaOrchestrator`), CRUD rutas, cliente gRPC (`2000 ms`), cliente REST Python, Transactional Outbox (`outbox_events` + Publisher Confirms), consumidor `rides.contribution-results.q`, compensación real (`available_seats + 1`) y `Resilience4j`. |
| **`contributions-service`** | Python 3.12 · FastAPI (`:8000`) | `contributions_schema` (`contributions_user`) | Cotización REST (`POST /api/v1/contributions/quote`), billeteras estudiantiles, consumidor manual-ACK `contributions.seat-reserved.q`, idempotencia (`processed_events`), reintentos (`retry.q` TTL `2000 ms`) y DLQ. |
| **`route-matcher-service`** | Go 1.22 · gRPC (`:9090`) | `geo_schema` (`geo_user`) | Servidor gRPC (`EvaluateDropoffProximity` con Haversine, `proto/route_matcher.proto`), consumidor `geo.ride-lifecycle.q` (`RideConfirmed`/`RideCancelled`), idempotencia y DLQ. |
| **`audit-stream-service`** *(voluntario)* | Rust · `tokio`/`axum`/`sqlx` (`:8090`) | `audit_schema` (`audit_user`) | Consumidor pasivo (`#` sobre `carpool.events`), línea de tiempo `/api/v1/audit/sagas/{correlationId}` y stream SSE. |
| **`rabbitmq` + `rabbitmq-topology`** | RabbitMQ 3.13 (`:5672`/`:15672`) | — | Exchange `carpool.events` (`topic`, durable) + `carpool.dlx` (`direct`, durable), 11 colas durables (negocio, `*.retry.q`, `*.dlq`). |

**Flujo resumido de protocolos (`RF-D7`):**
1. **gRPC (`Java → Go`)** en la validación de proximidad por contrato estricto `.proto`, baja latencia y `deadline` explícito de `2000 ms`.
2. **REST (`Gateway → Java`, `Java → Python`)** para consulta/cotización síncrona antes de bloquear cupos.
3. **RabbitMQ (`AMQP 0-9-1`)** para desacoplar débito de billetera, confirmación/compensación de la Saga y auditoría, con ACK manual, reintentos acotados y DLQ.

---

## 3. Resumen de pruebas experimentales (`P01`–`P10`)

Todas las pruebas `P01`–`P10` fueron ejecutadas en vivo sobre el stack Docker Compose integrado y documentadas con salidas reales en `docs/evidencias/` y `scripts/verify-*.sh`:

| Prueba | Escenario | Resultado esperado | Resultado obtenido | Evidencia en repo |
| :---: | :--- | :--- | :--- | :--- |
| **`P01`** | Flujo distribuido exitoso | `202 SEAT_RESERVED` → `CONFIRMED`, débito único y parada en Go | `CONFIRMED`, `student-ana` `500→400`, `RideConfirmed` en `geo_schema` | `docs/evidencias/P01-P07-P08-saga-outbox.md` |
| **`P02`** | Consumidor detenido | Mensaje retenido en cola `Ready` sin pérdida | `contributions.seat-reserved.q`: `messages_ready=1, consumers=0` | `docs/evidencias/P02-P06-rabbitmq-resiliencia.md` |
| **`P03`** | Recuperación del consumidor | Consumo automático y débito único al reiniciar Python | `processed_events` registrado, `student-ana` `500→400` | `docs/evidencias/P02-P06-rabbitmq-resiliencia.md` |
| **`P04`** | Entrega duplicada | Mismo `eventId` ignorado sin doble débito | Saldo intacto (`400`), `contributions_count=1` | `docs/evidencias/P02-P06-rabbitmq-resiliencia.md` |
| **`P05`** | Error transitorio | Reintentos acotados (`retry.q`) y convergencia | Reintentos 1 y 2 en logs; éxito al 3er intento (`CONFIRMED`) | `docs/evidencias/P02-P06-rabbitmq-resiliencia.md` |
| **`P06`** | Mensaje no procesable (DLQ) | Enrutado a `*.dlq` sin bloquear mensajes válidos | `contributions.seat-reserved.dlq` (`messages=1`); flujo sano `CONFIRMED` | `docs/evidencias/P02-P06-rabbitmq-resiliencia.md` |
| **`P07`** | Saga y compensación real | `ContributionRejected` → `available_seats + 1` y `CANCELLED_COMPENSATED` | `student-luis` (`50` cts) compensado; `RideCancelled` en Go (`CANCELLED`) | `docs/evidencias/P01-P07-P08-saga-outbox.md` |
| **`P08`** | Caída de RabbitMQ / Outbox | `outbox_events(PENDING)` con broker caído → `SENT` al reiniciar | `SeatReserved` retenido en `PENDING` y despachado a `SENT` / `CONFIRMED` | `docs/evidencias/P01-P07-P08-saga-outbox.md` |
| **`P09`** | Java → Go gRPC (`.proto`) | Dentro de rango `202`/`CONFIRMED`; fuera de rango `422` | `94.2 m` (`CONFIRMED`) y `5559.7 m` (`422` sin descontar cupo) | `docs/evidencias/P09-P10-grpc-go.md` |
| **`P10`** | Fallo de Go (`503`) y recuperación | `DEADLINE_EXCEEDED`/`UNAVAILABLE` → `503`, cupo intacto, recuperación | `503` con `FAILED_VALIDATION`, `available_seats=2` intacto, recupera `CONFIRMED` | `docs/evidencias/P09-P10-grpc-go.md` |

---

## 4. Participación verificable del equipo

| Integrante | GitHub | Rol | Contribuciones clave (PRs / tickets) | Tramo en video |
| :--- | :--- | :--- | :--- | :---: |
| **Carlos Fernando Patiño García** | `@carlosfernandev` | Dev 1 | `CBK-01`, `CBK-02`, `CBK-05`, `rides-service` completo (`CBK-06`–`CBK-10`, PRs `#33`–`#37`), evidencias `P01`/`P07`/`P08` (`CBK-21`, PR `#46`), cierre `CBK-24`. | `0:00–3:00` |
| **Paulo** | `@Soulsilver-awsd` | Dev 2 | Infraestructura `EP-01` (`PR #25`–`#29`), `contributions-service` (`CBK-11`–`CBK-13`), evidencias `P02`–`P06` + colección Postman (`CBK-22`, PR `#47`). | `3:00–5:00` |
| **Ángel Alejandro Villón Panimboza** | `@angelcontres` | Dev 3 | `route-matcher-service` Go gRPC (`CBK-14`–`CBK-16`), `audit-stream-service` + `carbook-cli` Rust (`CBK-17`–`CBK-18`), OpenTelemetry + Jaeger (`CBK-19`), evidencias `P09`–`P10` (`CBK-23`), ADRs (`ADR-001`–`ADR-007`). | `5:00–7:30` |

---

## 5. Conclusión técnica, problemas observados y limitaciones

### Problemas observados y cómo se resolvieron
1. **Tiempo de recuperación de RabbitMQ frente al sondeo de pruebas (`P08`):** Al detener y reiniciar el contenedor `rabbitmq`, el broker tarda ~25–55 s en completar el arranque de Erlang y aceptar conexiones AMQP. El `OutboxDispatcher` en Java retuvo el evento en `PENDING` y lo despachó automáticamente en cuanto el broker volvió a estar disponible, ajustando el script de verificación para esperar el `rabbitmq-diagnostics ping` antes de validar la convergencia final.
2. **Refresco asíncrono de métricas en RabbitMQ Management (`P02`–`P06`):** La API HTTP de Management actualiza contadores de colas cada ~5 segundos; en `P03` y `P06` se verificó tanto contra la cola como directamente contra PostgreSQL (`processed_events` y `student_wallets`) para confirmar consumo inmediato e idempotente.
3. **Compatibilidad SQL en pruebas aisladas vs. PostgreSQL 16:** Las migraciones Flyway de `rides-service` usaron `TIMESTAMP WITH TIME ZONE` estándar en lugar del alias `TIMESTAMPTZ` para asegurar validación idéntica entre PostgreSQL 16 en Docker y H2 en modo PostgreSQL durante pruebas unitarias/integración.
4. **Permisos SELinux en contenedores Linux/Podman:** Los montajes de `infra/postgres` e `infra/rabbitmq` requirieron contexto `container_file_t` en Fedora para permitir la lectura de scripts de inicialización.

### Limitaciones conocidas
- **Garantía *at-least-once* en Transactional Outbox:** Si `rides-service` cae justo después de recibir el *Publisher Confirm* pero antes de actualizar `status = SENT`, reenviará el mismo `eventId` al reiniciar; esto queda mitigado por las tablas `processed_events` en Python, Java y Go.
- **Ampliación voluntaria `carbook-web` (`CBK-20`):** La interfaz React + Vite (`ADR-007`) queda especificada en wireframes y prototipo (`docs/prototype/index.html`) fuera del núcleo obligatorio de evaluación (`P01`–`P10`), el cual opera íntegramente vía `api-gateway` (`:8080`), scripts reproducibles y `carbook-cli`.
