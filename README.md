# Rotom Ride · CARBOOK (Biblioteca de Carros Estudiantil)

> **Más allá de REST: sistemas distribuidos orientados a eventos**  
> Mensajería asíncrona con **RabbitMQ**, coordinación distribuida mediante **Saga + Transactional Outbox** e interoperabilidad políglota **Java + Python + Go** *(con ampliaciones voluntarias en Rust, OpenTelemetry/Jaeger, Resilience4j y React)*.

**CARBOOK** es una plataforma de carpooling universitario entre pares (**sin despachador centralizado**): estudiantes conductores publican su trayecto, paraderos (`waypoints`) y cupos disponibles, mientras que otros estudiantes solicitan un cupo cerca de su punto de bajada a cambio de un aporte simbólico simulado.

- **Asignatura:** Aplicaciones Distribuidas — Reto Técnico Integrador ([INDICACIONES.md](./INDICACIONES.md))
- **Video demostración (YouTube, 5–8 min):** `PENDIENTE DE PUBLICAR (CBK-24)`

---

## 1. Proceso distribuido de negocio y compensación real

Una solicitud de cupo (`POST /api/v1/ride-requests`) ejecuta tres responsabilidades diferenciadas con **consistencia eventual** y **compensación persistente**:

1. **`route-matcher-service` (Go · gRPC):** valida sincrónicamente vía `EvaluateDropoffProximity` (fórmula de Haversine) que el punto de bajada del pasajero esté dentro del `maxDetourMeters` permitido. Si Go falla o supera el deadline de `2000 ms`, `rides-service` responde `503 Service Unavailable` sin reservar cupo ni emitir falsos positivos.
2. **`rides-service` (Java · Spring Boot):** solicita cotización síncrona REST a Python (`POST /api/v1/contributions/quote`) y, en una **única transacción ACID** en `rides_schema`, descuenta `available_seats - 1`, crea la solicitud en `SEAT_RESERVED` y guarda el evento en `outbox_events` (`PENDING`).
3. **`contributions-service` (Python · FastAPI):** consume `ride.seat.reserved` desde RabbitMQ, debita la billetera estudiantil en `contributions_schema` y publica:
   - `contribution.approved` → `rides-service` confirma `CONFIRMED` y publica `ride.confirmed` para que Go registre la parada en `confirmed_dropoffs`.
   - `contribution.rejected` (p. ej. saldo insuficiente de `student-luis`) → **compensación real**: `rides-service` restituye `available_seats + 1`, marca `CANCELLED_COMPENSATED` y publica `ride.cancelled` para que Go cancele la parada.

---

## 2. Arquitectura del sistema

```mermaid
flowchart LR
    Client["Cliente HTTP / Postman / carbook-cli / carbook-web (React :3000)"]
    GW["api-gateway (:8080)\nSpring Cloud Gateway"]
    Eureka["eureka-server (:8761)\nService Discovery (Java)"]

    Java["rides-service (:8081)\nJava 21 · Spring Boot\nSaga + Outbox + Resilience4j"]
    Python["contributions-service (:8000)\nPython 3.12 · FastAPI\nCotización REST + Billeteras"]
    Go["route-matcher-service (:9090)\nGo · Servidor gRPC + Haversine"]
    Rust["audit-stream-service (:8090)\nRust · Consumidor # + SSE + monitoreo (EP-07)"]

    RMQ[("RabbitMQ (:5672 / :15672)\ncarpool.events (topic)\ncarpool.dlx + retry TTL + DLQ")]
    PG[("PostgreSQL 16 (:5432)\n4 esquemas aislados")]
    Jaeger["Jaeger (:16686 / OTLP :4317)\nTrazas distribuidas (Voluntario)"]

    Client -->|"REST HTTP/JSON"| GW
    GW -->|"lb://rides-service (Eureka)"| Java
    GW -->|"DNS Compose"| Python
    GW -->|"DNS Compose /api/v1/audit/**, /api/v1/monitoring/**"| Rust
    Java -.->|"Registro"| Eureka

    Java -->|"REST síncrono POST /quote"| Python
    Java -->|"gRPC unary + deadline 2000ms"| Go

    Java <-->|"Outbox / contribution.approved|rejected"| RMQ
    RMQ <-->|"ride.seat.reserved / retry / DLQ"| Python
    RMQ -->|"ride.confirmed / ride.cancelled"| Go
    RMQ -->|"Binding # (solo lectura)"| Rust

    Java --- PG
    Python --- PG
    Go --- PG
    Rust --- PG

    GW -.->|"OTLP"| Jaeger
    Java -.->|"OTLP"| Jaeger
    Python -.->|"OTLP"| Jaeger
    Go -.->|"OTLP"| Jaeger
```

### Servicios y propiedad de datos

| Clasificación | Servicio / Herramienta | Tecnología | Puerto(s) | Esquema BD (aislado) | Responsabilidad principal |
| :--- | :--- | :--- | :---: | :--- | :--- |
| **Obligatorio** | **`api-gateway`** | Java · Spring Cloud Gateway | `8080` | — | Punto de entrada HTTP único hacia Java (`lb://`), Python y Rust (DNS Compose). |
| **Obligatorio** | **`eureka-server`** | Java · Spring Cloud Eureka | `8761` | — | Descubrimiento dinámico para `rides-service`. |
| **Obligatorio** | **`rides-service`** | Java 21 · Spring Boot 3 + Flyway | `8081` | `rides_schema` (`rides_user`) | Rutas, cupos, orquestación Saga, Transactional Outbox y compensación real. |
| **Obligatorio** | **`contributions-service`** | Python 3.12 · FastAPI + Alembic | `8000` | `contributions_schema` (`contributions_user`) | Cotización REST, billeteras estudiantiles, consumidor `contributions.seat-reserved.q`, retry y DLQ. |
| **Obligatorio** | **`route-matcher-service`** | Go · gRPC + pgx + amqp091 | `9090` | `geo_schema` (`geo_user`) | Servidor gRPC (`EvaluateDropoffProximity`), consumidor `geo.ride-lifecycle.q`, retry y DLQ. |
| **Obligatorio** | **`rabbitmq` + `rabbitmq-topology`** | RabbitMQ 3.13 Management | `5672` / `15672` | — | Broker AMQP, declaración idempotente de exchanges, colas durables, TTL retries y DLQ. |
| **Obligatorio** | **`postgres`** | PostgreSQL 16 Alpine | `5432` | 4 esquemas/roles | Persistencia con aislamiento lógico por servicio (`ADR-004`). |
| **Obligatorio (EP-07)** | **`audit-stream-service`** | Rust (`tokio` · `lapin` · `sqlx` · `axum`) | `8090` | `audit_schema` (`audit_user`) | Consumidor universal (`#`), timeline por `correlationId` con reintentos (`retryCount`/`x-death`), stream SSE resiliente y `GET /api/v1/monitoring/overview` (salud + colas/DLQ reales). |
| **Obligatorio (EP-07)** | **`carbook-web`** | **React + TypeScript + Vite + Nginx** (`ADR-007`) | `3000` | — | SPA (Portal de usuario + Panel de monitoreo, `W01`–`W04`) con mapas Leaflet/OpenStreetMap y SSE vía `api-gateway`; en `--profile app`. |
| **Voluntario** | **`carbook-cli`** *(local)* | Rust (`clap` · `reqwest` · `lapin`) | CLI | — | Automatización de pruebas Saga, duplicados (`P04`), DLQ (`P06`) y checks gRPC. |
| **Voluntario** | **OpenTelemetry + Jaeger** | `jaegertracing/all-in-one:1.62.0` | `16686` / `4317` | — | Trazabilidad distribuida end-to-end (`traceparent` HTTP, gRPC y AMQP). |
| **Voluntario** | **Resilience4j** | Java (`resilience4j-spring-boot3`) | En `rides-service` | — | Circuit Breaker y TimeLimiter sobre llamadas síncronas a Go y Python. |
| **Voluntario** | **`carbook-web` (referencia visual)** | Prototipo autocontenido | — | — | Prototipo estático en [docs/prototype/index.html](./docs/prototype/index.html), origen del sistema de diseño de la SPA real. |

---

## 3. Despliegue reproducible y configuración (Docker Compose)

Todos los servicios se resuelven mediante **DNS interno de Docker Compose** (`postgres`, `rabbitmq`, `eureka-server`, `contributions-service`, `route-matcher-service`, `audit-stream-service`, `jaeger`), sin direcciones IP fijas.

### Variables de entorno
El archivo [.env.example](./.env.example) contiene únicamente valores de ejemplo locales (sin contraseñas reales, tokens ni secretos). Docker Compose carga estos valores por defecto o desde un archivo `.env` propio no versionado.

### Comandos de inicio y verificación

```powershell
# 1. Infraestructura base (PostgreSQL con 4 esquemas + RabbitMQ + topología automática)
docker compose --env-file .env.example up -d --wait postgres rabbitmq

# 2. Núcleo obligatorio completo + Adenda EP-07 (Eureka, Gateway, Java, Python, Go gRPC,
#    audit-stream-service y carbook-web en :3000)
docker compose --env-file .env.example --profile app up -d --build

# 3. (Opcional) Ampliación de observabilidad con Jaeger UI (:16686)
docker compose --env-file .env.example --profile app --profile observability up -d --build jaeger

# 4. Verificar estado de contenedores
docker compose ps

# 5. Apagar y limpiar volúmenes al terminar pruebas
docker compose --env-file .env.example --profile app --profile observability down -v
```

> **Nota para Windows:** el repositorio incluye [.gitattributes](./.gitattributes) forzando saltos de línea `LF` en `*.sh` para evitar errores al inicializar PostgreSQL en Docker.

### Endpoints de administración y salud

- **API Gateway:** `http://localhost:8080`
- **Eureka Dashboard:** `http://localhost:8761`
- **RabbitMQ Management:** `http://localhost:15672` *(credenciales locales en `.env.example`)*
- **Jaeger UI (voluntario):** `http://localhost:16686`
- **carbook-web (EP-07):** `http://localhost:3000` · **Monitoreo real:** `http://localhost:8080/api/v1/monitoring/overview`
- **Audit Stream SSE:** `http://localhost:8090/health` · `http://localhost:8090/api/v1/audit/stream`

---

## 4. Contratos e interoperabilidad

### 4.1 Contratos REST principales (vía `api-gateway :8080`)

- **Rutas y cupos (`rides-service`):**
  - `POST /api/v1/routes` → `201 Created` (crea ruta con `waypoints`: lista de `{ name, lat, lng }`, `maxDetourMeters`, `contributionCents`, `totalSeats`).
  - `GET /api/v1/routes?availableOnly=true|false` → `200 OK`.
- **Saga de solicitud de cupo (`rides-service`):**
  - `POST /api/v1/ride-requests` → `202 Accepted` (retorna `requestId`, `correlationId`, `status: SEAT_RESERVED`), `422` si está fuera de radio o inválido, `409` sin cupos, `503` si Go no responde dentro del deadline.
  - `GET /api/v1/ride-requests/{requestId}` → `200 OK` (consulta estado persistido: `SEAT_RESERVED`, `CONFIRMED`, `CANCELLED_COMPENSATED`, `FAILED_VALIDATION`).
  - `GET /api/v1/ride-requests?passengerId=&status=` → `200 OK` (historial persistido del Portal, `created_at DESC`; `422` si el status es inválido) y `GET /api/v1/ride-requests/summary` → conteos reales por estado + `outboxPending` (ambos EP-07/CBK-25).
- **Cotización y billeteras (`contributions-service`, interno + Gateway):**
  - `POST /api/v1/contributions/quote` (llamado sincrónicamente por Java antes de bloquear cupo).
  - `GET /api/v1/wallets/{studentId}` (semillas de prueba: `student-ana` con saldo suficiente, `student-luis` con saldo insuficiente para disparar compensación `P07`).
- **Auditoría, SSE y monitoreo (`audit-stream-service`):**
  - `GET /api/v1/audit/sagas/{correlationId}` (timeline con `retryCount`/`xDeathCount`) · `GET /api/v1/audit/stream` (SSE con `id` por evento, keep-alive y replay por `Last-Event-ID`) · `GET /api/v1/monitoring/overview` (salud/latencia de los 5 servicios, conteos de Sagas y colas/DLQ reales).

### 4.2 Contrato gRPC (`proto/route_matcher.proto`)

Servicio `routematcher.v1.RouteMatcherService` expuesto en `route-matcher-service:9090` con **gRPC Server Reflection** habilitado:

```protobuf
rpc EvaluateDropoffProximity (ProximityRequest) returns (ProximityResponse);
```

- **Regla de negocio:** calcula distancia Haversine entre `(route_end_lat, route_end_lng)` y `(dropoff_lat, dropoff_lng)` contra `max_detour_meters`, valida coordenadas (`InvalidArgument`), persiste el resultado en `geo_schema.proximity_evaluations` y retorna `is_within_range` + `distance_meters`.
- **Resiliencia en Java:** `RouteMatcherGrpcClient` aplica deadline configurable (`ROUTE_MATCHER_GRPC_DEADLINE_MS=2000`) y traduce `DEADLINE_EXCEEDED` / `UNAVAILABLE` en HTTP `503` sin dejar cupos bloqueados.

### 4.3 Topología RabbitMQ (`infra/rabbitmq/definitions.json`)

- **Exchanges durables:** `carpool.events` (`topic`) y `carpool.dlx` (`direct`).
- **Colas principales, retry TTL (2000 ms) y DLQ:**

| Cola principal | Binding en `carpool.events` | Cola de reintento (`TTL 2000ms`) | Cola DLQ (`carpool.dlx`) | Consumidor |
| :--- | :--- | :--- | :--- | :--- |
| `contributions.seat-reserved.q` | `ride.seat.reserved` | `contributions.seat-reserved.retry.q` | `contributions.seat-reserved.dlq` | `contributions-service` (Python) |
| `rides.contribution-results.q` | `contribution.approved`, `contribution.rejected` | `rides.contribution-results.retry.q` | `rides.contribution-results.dlq` | `rides-service` (Java) |
| `geo.ride-lifecycle.q` | `ride.confirmed`, `ride.cancelled` | `geo.ride-lifecycle.retry.q` | `geo.ride-lifecycle.dlq` | `route-matcher-service` (Go) |
| `audit.all-events.q` | `#` | — | `audit.all-events.dlq` | `audit-stream-service` (Rust, EP-07) |

---

## 5. Análisis comparativo de protocolos (`RF-D7`)

> Cumplimiento explícito de `INDICACIONES.md §04.D`: análisis basado en el comportamiento real observado en **CARBOOK**.

| Dimensión | REST (`HTTP/JSON`) | gRPC (`Protobuf / HTTP2`) | RabbitMQ (`AMQP 0-9-1`) | SSE (`text/event-stream`, EP-07) |
| :--- | :--- | :--- | :--- | :--- |
| **Uso real en CARBOOK** | API pública (`api-gateway`) y cotización síncrona `Java → Python` (`POST /quote`). | Validación geográfica previa `Java → Go` (`EvaluateDropoffProximity`). | Desacoplar cobro (`SeatReserved`), resultado (`ContributionApproved`/`Rejected`) y ciclo final (`RideConfirmed`/`Cancelled`). | Push de eventos de auditoría y monitoreo hacia `carbook-web` (feed en vivo + panel sin recargar). |
| **Acoplamiento temporal** | Síncrono: bloquea al llamador hasta recibir respuesta o timeout. | Síncrono: exige que Go esté arriba (`P10` devuelve `503` si cae). | Asíncrono: el productor avanza con `Outbox`; Python o Go pueden estar caídos (`P02`) y convergen al volver (`P03`). | Unidireccional sobre HTTP abierto. |
| **Contrato y tipado** | Esquema JSON/OpenAPI validado en bordes (`422`), menor rigidez binaria. | Contrato estricto `.proto` compilado en Java y Go; evolución segura de campos. | Envolvente JSON versionada (`eventId`, `eventType`, `correlationId`, `occurredAt`, `payload`). | Eventos JSON serializados por `audit-stream-service`. |
| **Manejo de fallos observado** | Códigos semánticos HTTP (`422`, `409`, `503`) + Resilience4j. | Deadline nativo (`2000 ms`); `DEADLINE_EXCEEDED`/`UNAVAILABLE` tratados explícitamente sin falso éxito. | Publisher Confirms + ACK manual tras commit local + retry con TTL (`2000 ms`, máx. 3 intentos) + DLQ + deduplicación (`processed_events`). | Reconexión con backoff exponencial + jitter, replay por `Last-Event-ID` de lo persistido y resincronización REST al reconectar (`P14`). |
| **Criterio de elección** | Ideal para borde externo y consultas síncronas simples de negocio. | Ideal para RPC interno de baja latencia entre lenguajes distintos con contrato estricto. | Obligatorio cuando dos pasos deben desacoplarse en el tiempo, tolerar caídas y soportar compensación. | Ligero para monitoreo en vivo sin WebSockets bidireccionales: el flujo es unidireccional servidor→navegador, corre sobre HTTP estándar del gateway y se reconcilia con REST; frente al polling evita consultas vacías y latencia de refresco innecesarias. |

---

## 6. Garantías y límites de la implementación

- **Consistencia eventual sin 2PC global:** la reserva del cupo ocurre de forma ACID en `rides_schema`, mientras que el cobro de billetera y el registro de parada en Go convergen vía Saga y mensajes persistentes (`delivery_mode = 2`).
- **Entrega *at-least-once* e idempotencia obligatoria:** tanto el **Transactional Outbox** (`rides-service`) como RabbitMQ pueden reentregar mensajes ante caídas de red o de proceso (por ejemplo, si Java publica en RabbitMQ y cae justo antes de marcar `outbox_events.status = SENT`). Por ello, Java, Python, Go y Rust registran `event_id` en su tabla `processed_events` dentro de la misma transacción de negocio antes de hacer `ACK`.
- **Reintentos acotados sin bucles infinitos:** errores transitorios se redirigen a colas `*.retry.q` con `x-message-ttl: 2000` hasta un máximo de `3` intentos (`x-retry-count` / `x-death`); superado el límite o ante payload inválido, el mensaje pasa a `*.dlq` vía `carpool.dlx`.
- **Alcance simulado del dominio y ampliaciones:** las billeteras estudiantiles son simuladas (sin pasarela bancaria real). Las ampliaciones (`Rust`, `Jaeger`, `Resilience4j`) no sustituyen las pruebas obligatorias `P01`–`P10`; desde la Adenda EP-07, `carbook-web` + SSE + monitoreo son obligatorios (`P11`–`P15`).

---

## 7. Comandos de verificación rápida

### Pruebas unitarias por servicio

```powershell
# Java (rides-service)
mvn -f services/rides-service/pom.xml test

# Python (contributions-service)
uv run --project services/contributions-service pytest -q

# Go (route-matcher-service)
Push-Location services/route-matcher-service; go test -count=1 -v ./...; Pop-Location

# Rust (audit-stream-service EP-07 y carbook-cli)
cargo test --manifest-path services/audit-stream-service/Cargo.toml
cargo test --manifest-path tools/carbook-cli/Cargo.toml
```

### Verificación gRPC directa (`grpcurl`) y consultas RabbitMQ

```powershell
# Listar servicios gRPC por reflection
docker run --rm --network carbook_carbook-net fullstorydev/grpcurl:latest -plaintext route-matcher-service:9090 list

# Probar EvaluateDropoffProximity directamente contra Go
'{"correlation_id":"00000000-0000-4000-8000-000000000001","route_id":"00000000-0000-4000-8000-000000000002","route_end_lat":-0.180653,"route_end_lng":-78.484863,"dropoff_lat":-0.181500,"dropoff_lng":-78.484863,"max_detour_meters":500}' |
  docker run --rm -i --network carbook_carbook-net fullstorydev/grpcurl:latest -plaintext -d '@' route-matcher-service:9090 routematcher.v1.RouteMatcherService/EvaluateDropoffProximity

# Consultar estado de colas en RabbitMQ Management API
curl.exe -u carbook_mq:CHANGE_ME_MQ http://localhost:15672/api/queues
```

### Automatización de pruebas `P09`–`P10` y `carbook-cli`

```powershell
# Ejecutar suite reproducible P09 y P10 sobre Docker Compose levantado
.\scripts\verify-p09-p10.ps1

# Subcomandos disponibles de la herramienta CLI en Rust (tools/carbook-cli)
cargo run --manifest-path tools/carbook-cli/Cargo.toml -- run-happy-path
cargo run --manifest-path tools/carbook-cli/Cargo.toml -- run-compensation
```

### Automatización de pruebas EP-07 (`P11`–`P14` y `P13`/`P15`)

```bash
# Web E2E + SSE en vivo + reconexión (requiere playwright+firefox)
python3 scripts/verify-p11-p12-p14.py

# Concurrencia >=3 sin sobreventa + fallo en paralelo con panel DOWN
./scripts/verify-p13-p15.sh
```

---

## 8. Estado de pruebas experimentales (`P01`–`P15`)

| Prueba | Escenario obligatorio (`INDICACIONES.md §05`) | Estado | Evidencia / Script en el repo |
| :--- | :--- | :--- | :--- |
| **`P01`** | Flujo distribuido exitoso (REST + Saga + RabbitMQ + Go) | **Ejecutada y documentada** (`CBK-21`) | [docs/evidencias/P01-P07-P08-saga-outbox.md](./docs/evidencias/P01-P07-P08-saga-outbox.md) · [verify-p01-p07-p08.sh](./scripts/verify-p01-p07-p08.sh) |
| **`P02`** | Consumidor fuera de servicio (mensajes `Ready` en cola) | **Ejecutada y documentada** (`CBK-22`) | [docs/evidencias/P02-P06-rabbitmq-resiliencia.md](./docs/evidencias/P02-P06-rabbitmq-resiliencia.md) · [verify-p02-p06.sh](./scripts/verify-p02-p06.sh) |
| **`P03`** | Recuperación del consumidor y consistencia eventual | **Ejecutada y documentada** (`CBK-22`) | [docs/evidencias/P02-P06-rabbitmq-resiliencia.md](./docs/evidencias/P02-P06-rabbitmq-resiliencia.md) · [verify-p02-p06.sh](./scripts/verify-p02-p06.sh) |
| **`P04`** | Entrega duplicada (mismo `eventId`, sin doble efecto) | **Ejecutada y documentada** (`CBK-22`) | [docs/evidencias/P02-P06-rabbitmq-resiliencia.md](./docs/evidencias/P02-P06-rabbitmq-resiliencia.md) · `processed_events` |
| **`P05`** | Error transitorio durante el consumo (reintentos limitados) | **Ejecutada y documentada** (`CBK-22`) | [docs/evidencias/P02-P06-rabbitmq-resiliencia.md](./docs/evidencias/P02-P06-rabbitmq-resiliencia.md) · `*.retry.q` (`TTL 2000ms`) |
| **`P06`** | Mensaje no procesable enviado a DLQ sin bloquear el flujo | **Ejecutada y documentada** (`CBK-22`) | [docs/evidencias/P02-P06-rabbitmq-resiliencia.md](./docs/evidencias/P02-P06-rabbitmq-resiliencia.md) · `*.dlq` vía `carpool.dlx` |
| **`P07`** | Saga con fallo y compensación real persistente (`available_seats + 1`) | **Ejecutada y documentada** (`CBK-21`) | [docs/evidencias/P01-P07-P08-saga-outbox.md](./docs/evidencias/P01-P07-P08-saga-outbox.md) · [verify-p01-p07-p08.sh](./scripts/verify-p01-p07-p08.sh) |
| **`P08`** | Caída de RabbitMQ y recuperación vía Transactional Outbox | **Ejecutada y documentada** (`CBK-21`) | [docs/evidencias/P01-P07-P08-saga-outbox.md](./docs/evidencias/P01-P07-P08-saga-outbox.md) · [verify-p01-p07-p08.sh](./scripts/verify-p01-p07-p08.sh) |
| **`P09`** | Comunicación Java → Go mediante gRPC (`.proto`, dentro/fuera radio) | **Ejecutada y documentada** (`CBK-23`) | [docs/evidencias/P09-P10-grpc-go.md](./docs/evidencias/P09-P10-grpc-go.md) · [verify-p09-p10.ps1](./scripts/verify-p09-p10.ps1) · [verify-p09-p10.sh](./scripts/verify-p09-p10.sh) |
| **`P10`** | Fallo de Go (`503` deadline, estado coherente) y recuperación | **Ejecutada y documentada** (`CBK-23`) | [docs/evidencias/P09-P10-grpc-go.md](./docs/evidencias/P09-P10-grpc-go.md) · [verify-p09-p10.ps1](./scripts/verify-p09-p10.ps1) |
| **`P11`** | Portal persistido: efectos en PostgreSQL y recuperación tras recargar | **Ejecutada y documentada** (`CBK-29`) | [docs/evidencias/P11-P12-P14-web-sse.md](./docs/evidencias/P11-P12-P14-web-sse.md) · [verify-p11-p12-p14.py](./scripts/verify-p11-p12-p14.py) |
| **`P12`** | Transiciones automáticas por SSE sin recargar | **Ejecutada y documentada** (`CBK-29`) | [docs/evidencias/P11-P12-P14-web-sse.md](./docs/evidencias/P11-P12-P14-web-sse.md) · SSE resiliente + replay |
| **`P13`** | Concurrencia ≥3 sobre cupos limitados (sin sobreventa) | **Ejecutada y documentada** (`CBK-28`/`CBK-25`) | [docs/evidencias/P13-P15-concurrencia-fallos.md](./docs/evidencias/P13-P15-concurrencia-fallos.md) · [verify-p13-p15.sh](./scripts/verify-p13-p15.sh) |
| **`P14`** | Corte SSE, avance backend y resincronización | **Ejecutada y documentada** (`CBK-29`) | [docs/evidencias/P11-P12-P14-web-sse.md](./docs/evidencias/P11-P12-P14-web-sse.md) · backoff + `Last-Event-ID` |
| **`P15`** | Fallo de servicio en paralelo observado en ambas interfaces | **Ejecutada y documentada** (`CBK-28`) | [docs/evidencias/P13-P15-concurrencia-fallos.md](./docs/evidencias/P13-P15-concurrencia-fallos.md) · panel `DOWN`/`UP` + `503` sin éxito prematuro |

*(Colección HTTP exportada para Postman/Bruno en [docs/evidencias/carbook-postman-collection.json](./docs/evidencias/carbook-postman-collection.json)).*

---

## 9. Equipo y contribuciones

| Rol | Integrante | GitHub | Tramo en video | Responsabilidades implementadas |
| :--- | :--- | :--- | :--- | :--- |
| **Dev 1 · Java / Saga / Gateway** | Carlos Fernando Patiño García | `@carlosfernandev` | `0:00–3:00` | Infraestructura Docker (`CBK-01`), PostgreSQL (`CBK-02`), `eureka-server` + `api-gateway` (`CBK-05`), `rides-service` completo (`CBK-06`–`CBK-10`: Saga, Outbox, compensación, Resilience4j), evidencias `P01`/`P07`/`P08` (`CBK-21`) e historial/concurrencia de cupos (`CBK-25`). |
| **Dev 2 · Python / RabbitMQ / Web** | Paulo | `@Soulsilver-awsd` | `3:00–5:00` | `contributions-service` FastAPI (`CBK-11`–`CBK-13`: `/quote`, `/wallets`, consumidor `contributions.seat-reserved.q`, idempotencia, reintentos y DLQ), `carbook-web` (`CBK-20`), evidencias `P02`–`P06` (`CBK-22`) y Adenda EP-07: Portal/monitoreo/SSE (`CBK-27`), evidencias `P11`/`P12`/`P14` (`CBK-29`) y `P13`/`P15` (`CBK-28`). |
| **Dev 3 · Go gRPC / Rust / Observabilidad** | Ángel Alejandro Villón Panimboza | `@angelcontres` | `5:00–7:30` | `route-matcher-service` en Go (`CBK-14`–`CBK-16`), `audit-stream-service` + `carbook-cli` en Rust (`CBK-17`–`CBK-18`), OpenTelemetry + Jaeger (`CBK-19`), evidencias `P09`–`P10` (`CBK-23`), monitoreo/SSE resiliente y reintentos (`CBK-26`), ADRs y arquitectura. |

**Video de demostración (YouTube, 5–8 min):** `[PENDIENTE: pegar URL público o no listado al subir el video]` · Guion narrativo: [docs/entrega/GUION-VIDEO-STORYTELLING.md](./docs/entrega/GUION-VIDEO-STORYTELLING.md).

---

## 10. Índice de documentación (`docs/`)

| Recurso | Descripción |
| :--- | :--- |
| [INDICACIONES.md](./INDICACIONES.md) | Enunciado oficial, pruebas obligatorias `P01`–`P15` (incl. Adenda EP-07), entregables y rúbrica. |
| [docs/SRS/README.md](./docs/SRS/README.md) | Especificación de Requisitos de Software (`RF-*`, `RNF-*` y plan de pruebas). |
| [docs/SAD/README.md](./docs/SAD/README.md) | Documento de Arquitectura: vistas C4, flujos Saga/Outbox, contratos (`03-datos-y-contratos.md`) y despliegue (`04`). |
| [docs/ADR/README.md](./docs/ADR/README.md) | Registro de Decisiones Arquitectónicas (`ADR-001` a `ADR-007`, incluyendo **React + Vite** en [ADR-007](./docs/ADR/ADR-007-frontend-react-vite-carbook-web.md)). |
| [docs/planificacion/README.md](./docs/planificacion/README.md) | Matriz RACI y Matriz de Trazabilidad (`CBK-01`–`CBK-30`, incl. Adenda EP-07). |
| [docs/wireframes/WIREFRAMES.md](./docs/wireframes/WIREFRAMES.md) | Wireframes y flujos UX de CARBOOK (`W01`–`W04`). |
| [docs/prototype/index.html](./docs/prototype/index.html) | Prototipo web interactivo de referencia visual. |
| [docs/evidencias/P01-P07-P08-saga-outbox.md](./docs/evidencias/P01-P07-P08-saga-outbox.md) | Evidencia reproducible de `P01`, `P07` y `P08` (Saga, compensación y Outbox). |
| [docs/evidencias/P02-P06-rabbitmq-resiliencia.md](./docs/evidencias/P02-P06-rabbitmq-resiliencia.md) | Evidencia reproducible de `P02`–`P06` (RabbitMQ, reintentos, idempotencia y DLQ). |
| [docs/evidencias/P09-P10-grpc-go.md](./docs/evidencias/P09-P10-grpc-go.md) | Evidencia reproducible de las pruebas `P09` y `P10` sobre Docker Compose. |
| [docs/evidencias/P11-P12-P14-web-sse.md](./docs/evidencias/P11-P12-P14-web-sse.md) | Evidencia Web E2E + SSE: `P11` (Portal/DB), `P12` (transiciones en vivo) y `P14` (corte/reconexión). |
| [docs/evidencias/P13-P15-concurrencia-fallos.md](./docs/evidencias/P13-P15-concurrencia-fallos.md) | Evidencia de `P13` (concurrencia sin sobreventa) y `P15` (fallo en paralelo con panel `DOWN`). |
| [docs/entrega/GUION-VIDEO-STORYTELLING.md](./docs/entrega/GUION-VIDEO-STORYTELLING.md) | Guion técnico narrativo (storytelling, 7:30 min, 3 voces) para el video de YouTube. |
| [docs/entrega/ENTREGABLE-MOODLE.md](./docs/entrega/ENTREGABLE-MOODLE.md) | Fuente del PDF único para Moodle ([CARBOOK-Entrega-Moodle.pdf](./docs/entrega/CARBOOK-Entrega-Moodle.pdf)). |
