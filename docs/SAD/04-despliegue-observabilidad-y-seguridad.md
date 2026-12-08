# 04. Despliegue, Observabilidad y Verificación

> **Referencias:** [04-requisitos-no-funcionales-y-despliegue.md](../SRS/04-requisitos-no-funcionales-y-despliegue.md) · [05-plan-de-pruebas.md](../SRS/05-plan-de-pruebas.md)

---

## 4.1 Vista de despliegue (`docker-compose.yml`)

Todos los servicios operan dentro de una red bridge dedicada (`carbook-net`) y se resuelven exclusivamente mediante **nombres de servicio DNS de Docker Compose** o **Eureka** (para Java), sin IPs fijas (`RNF-07`).

```mermaid
flowchart TB
    subgraph Net["Red Docker Compose · carbook-net"]
        subgraph Infra["Infraestructura y Observabilidad"]
            PG["postgres :5432\nHealthcheck pg_isready"]
            RMQ["rabbitmq :5672 / :15672\nManagement UI + Healthcheck"]
            Jaeger["jaeger :4317 OTLP / :16686 UI\nVoluntario"]
        end

        subgraph Discovery["Registro y Entrada"]
            Eureka["eureka-server :8761"]
            Gateway["api-gateway :8080"]
            Web["carbook-web :3000\nVoluntario"]
        end

        subgraph Services["Microservicios de Negocio y Auditoría"]
            Java["rides-service :8081\nJava / Spring Boot"]
            Python["contributions-service :8000\nPython / FastAPI"]
            Go["route-matcher-service :9090\nGo / gRPC"]
            Rust["audit-stream-service :8090\nRust · Voluntario"]
        end
    end

    Web --> Gateway
    Gateway --> Eureka
    Java --> Eureka
    Gateway --> Java
    Gateway --> Python
    Gateway --> Rust

    Java --> PG
    Python --> PG
    Go --> PG
    Rust --> PG

    Java --> RMQ
    Python --> RMQ
    Go --> RMQ
    Rust --> RMQ

    Java --> Go
    Java --> Python

    Gateway -.-> Jaeger
    Java -.-> Jaeger
    Python -.-> Jaeger
    Go -.-> Jaeger
    Rust -.-> Jaeger
```

### Puertos expuestos al host y orden de arranque (`depends_on` con `service_healthy`)

| Contenedor | Puerto host → contenedor | Depende de | Rol |
| :--- | :--- | :--- | :--- |
| `postgres` | `5432:5432` | — | Base de datos con script de inicialización de los 4 esquemas. |
| `rabbitmq` | `5672:5672`, `15672:15672` | — | Broker AMQP y consola RabbitMQ Management. |
| `jaeger` *(voluntario)* | `16686:16686`, `4317:4317` | — | Recolección OTLP y visualización de trazas. |
| `eureka-server` | `8761:8761` | — | Registro de servicios Spring Cloud. |
| `route-matcher-service` | `9090:9090` | `postgres`, `rabbitmq` | Servidor gRPC Go y consumidor de `geo.ride-lifecycle.q`. |
| `contributions-service` | `8000:8000` | `postgres`, `rabbitmq` | API REST FastAPI y consumidor de `contributions.seat-reserved.q`. |
| `rides-service` | `8081:8081` | `postgres`, `rabbitmq`, `eureka-server` | Orquestador Java + Outbox + Resilience4j. |
| `audit-stream-service` *(voluntario)* | `8090:8090` | `postgres`, `rabbitmq` | Consumidor `#` y servidor SSE en Rust. |
| `api-gateway` | `8080:8080` | `eureka-server`, `rides-service` | Punto único HTTP hacia clientes. |
| `carbook-web` *(voluntario)* | `3000:80` | `api-gateway` | Interfaz web CARBOOK en React + TypeScript + Vite servida por Nginx (`W01`–`W04`, [ADR-007](../ADR/ADR-007-frontend-react-vite-carbook-web.md)). |

---

## 4.2 Estructura de variables de entorno (`.env.example`)

El repositorio incluirá un `.env.example` **sin contraseñas reales, tokens ni secretos** (`RNF-02`), siguiendo esta estructura:

```dotenv
# === PostgreSQL ===
POSTGRES_HOST=postgres
POSTGRES_PORT=5432
POSTGRES_DB=carbook
POSTGRES_ADMIN_USER=postgres
POSTGRES_ADMIN_PASSWORD=CHANGE_ME_LOCAL_ONLY

RIDES_DB_USER=rides_user
RIDES_DB_PASSWORD=CHANGE_ME_RIDES
CONTRIBUTIONS_DB_USER=contributions_user
CONTRIBUTIONS_DB_PASSWORD=CHANGE_ME_CONTRIBUTIONS
GEO_DB_USER=geo_user
GEO_DB_PASSWORD=CHANGE_ME_GEO
AUDIT_DB_USER=audit_user
AUDIT_DB_PASSWORD=CHANGE_ME_AUDIT

# === RabbitMQ ===
RABBITMQ_HOST=rabbitmq
RABBITMQ_PORT=5672
RABBITMQ_USER=carbook_mq
RABBITMQ_PASSWORD=CHANGE_ME_MQ
RABBITMQ_EXCHANGE=carpool.events

# === Descubrimiento y Endpoints Internos (DNS Compose) ===
EUREKA_URI=http://eureka-server:8761/eureka/
CONTRIBUTIONS_BASE_URL=http://contributions-service:8000
ROUTE_MATCHER_GRPC_HOST=route-matcher-service
ROUTE_MATCHER_GRPC_PORT=9090
ROUTE_MATCHER_GRPC_DEADLINE_MS=2000
AUDIT_SERVICE_BASE_URL=http://audit-stream-service:8090

# === Observabilidad (Voluntario: OpenTelemetry + Jaeger) ===
OTEL_EXPORTER_OTLP_ENDPOINT=http://jaeger:4317
OTEL_TRACES_SAMPLER=always_on
```

---

## 4.3 Observabilidad distribuida (OpenTelemetry + Jaeger + Logs)

### 4.3.1 Propagación de contexto extremo a extremo
Para unir el rastro de una petición de negocio con su trazabilidad técnica (`RNF-03`), cada solicitud propaga tres identificadores:
1. **`correlationId`** (UUID de la Saga): generado en `POST /api/v1/ride-requests`, viajando en cabecera HTTP (`X-Correlation-Id`), metadata gRPC (`x-correlation-id`) y campo JSON del evento RabbitMQ.
2. **`eventId`** (UUID único de cada mensaje): generado al insertar en `outbox_events` o al publicar desde Python.
3. **`traceparent`** (W3C Trace Context): inyectado por OpenTelemetry en cabeceras HTTP, metadata gRPC y headers AMQP de RabbitMQ (`headers.traceparent`), unificando toda la Saga en un solo *Trace* dentro de **Jaeger** (`http://localhost:16686`).

### 4.3.2 Esquema mínimo de log estructurado (JSON)
Java, Python, Go y Rust emiten logs por `stdout` en JSON con los mismos campos clave para facilitar `docker compose logs` y capturas de evidencia:

```json
{
  "timestamp": "2026-12-07T17:25:10.123Z",
  "level": "INFO",
  "service": "rides-service",
  "correlationId": "c1112222-3333-4444-8888-99990000aaaa",
  "eventId": "d4e5f6a7-1111-4222-8333-444455556666",
  "traceId": "4bf92f3577b34da6a3ce929d0e0e4736",
  "action": "SAGA_COMPENSATION_EXECUTED",
  "message": "Cupo devuelto (+1) tras ContributionRejected"
}
```

---

## 4.4 Configuración de Resilience4j en `rides-service` (Voluntario)

`rides-service` protege sus dos dependencias síncronas críticas con **Resilience4j** (`CircuitBreaker` + `TimeLimiter`) sin alterar los requisitos de falla controlada de `P10`:

| Instancia | Dependencia protegida | Parámetros clave | Comportamiento al abrirse |
| :--- | :--- | :--- | :--- |
| **`routeMatcherGrpc`** | Go (`EvaluateDropoffProximity`) | `slidingWindowSize: 10`, `failureRateThreshold: 50%`, `waitDurationInOpenState: 15s`, `permittedNumberOfCallsInHalfOpenState: 3`, deadline gRPC `2000ms`. | Falla rápido con `503 Service Unavailable`, registra `FAILED_VALIDATION` y protege `available_seats`. |
| **`contributionsQuoteRest`** | Python (`POST /contributions/quote`) | `slidingWindowSize: 10`, `failureRateThreshold: 50%`, `waitDurationInOpenState: 15s`, `timeoutDuration: 2000ms`. | Falla rápido con `503 Service Unavailable` antes de bloquear cupos en PostgreSQL. |

---

## 4.5 Estrategia de verificación y `carbook-cli` (Rust · Voluntario)

Para cumplir `RNF-04` y documentar `P01`–`P10` de forma reproducible, la verificación combina herramientas estándar del reto y una CLI en Rust:

1. **Colección HTTP (Postman / Bruno / scripts):** pruebas contra `http://localhost:8080/api/v1/*` (`routes`, `ride-requests`, `wallets`, `audit`).
2. **Verificación directa gRPC:** comandos `grpcurl -plaintext -import-path proto -proto route_matcher.proto ... localhost:9090 routematcher.v1.RouteMatcherService/EvaluateDropoffProximity` para validar el contrato `.proto` (`P09`).
3. **Inspección RabbitMQ:** RabbitMQ Management UI (`http://localhost:15672`) y `rabbitmqadmin` / API HTTP para demostrar mensajes `Ready` (`P02`), vaciado tras reinicio (`P03`) y llegada a `*.dlq` (`P06`).
4. **Inspección de trazas:** Jaeger UI (`http://localhost:16686`) filtrando por `correlationId` para mostrar el árbol completo Gateway → Java → Go → Python → RabbitMQ → Rust.
5. **`carbook-cli` (binario Rust opcional):** automatiza los escenarios `P01`–`P10` mediante subcomandos (`carbook-cli run-all`, `carbook-cli inject-duplicate --event-id ...`, `carbook-cli inject-dlq`, `carbook-cli check-grpc`), generando un resumen estructurado para el informe PDF.
