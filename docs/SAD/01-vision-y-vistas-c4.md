# 01. Visión Arquitectónica y Vistas C4

> **Referencias:** [INDICACIONES.md](../../INDICACIONES.md) · [02-arquitectura-y-componentes.md](../SRS/02-arquitectura-y-componentes.md) · [04-requisitos-no-funcionales-y-despliegue.md](../SRS/04-requisitos-no-funcionales-y-despliegue.md)

---

## 1.1 Drivers arquitectónicos y atributos de calidad

La arquitectura de **CARBOOK** responde directamente a los criterios de la rúbrica (`100 pts`) y a los requisitos no funcionales (`RNF-01`–`RNF-09`):

| Driver / Atributo | Requisito SRS | Mecanismo arquitectónico adoptado |
| :--- | :--- | :--- |
| **Consistencia eventual sin 2PC** | `RF-C1`–`RF-C4`, `RNF-08` | **Saga por Orquestación** en `rides-service` con estados persistidos (`PENDING_VALIDATION` → `SEAT_RESERVED` → `CONFIRMED` / `CANCELLED_COMPENSATED`) y compensación real en PostgreSQL (`available_seats + 1`). |
| **Publicación confiable ante caída del broker** | `RF-C6`, `P08` | **Transactional Outbox** en `rides-service`: el descuento de cupo y el evento `SeatReserved` se guardan en una misma transacción ACID; un despachador publica con *Publisher Confirms*. |
| **Consumo robusto e idempotente** | `RF-B6`, `RF-C5`, `P04`–`P06` | ACK manual únicamente tras commit local, tabla `processed_events` (`event_id` único) en cada consumidor, reintentos limitados (máximo 3) y enrutamiento a DLQ (`*.dlq`). |
| **Interoperabilidad políglota real** | `RF-D1`–`RF-D7`, `P09`, `P10` | **Java** (orquestación), **Python** (cotización REST y billetera RabbitMQ), **Go** (validación geográfica gRPC + registro de paradas) y **Rust** *(voluntario)* (auditoría universal y stream SSE). |
| **Propiedad estricta de datos** | `RF-A4`, `RNF-06` | Una instancia PostgreSQL con 4 esquemas independientes (`rides_schema`, `contributions_schema`, `geo_schema`, `audit_schema`) y roles dedicados; prohibido el acceso SQL cruzado. |
| **Resiliencia síncrona acotada** | `RF-D6`, `P10` | Deadline gRPC explícito (`2000 ms`) hacia Go y protección opcional con **Resilience4j** (Circuit Breaker + TimeLimiter) en `rides-service`. |
| **Observabilidad y trazabilidad** | `RNF-03`, `RNF-04` | Correlación por `correlationId` + `eventId` en logs JSON, timeline en vivo por Rust (`audit-stream-service`) y trazas distribuidas W3C `traceparent` exportadas a **Jaeger**. |

---

## 1.2 Vista de Contexto (C4 · Nivel 1)

CARBOOK opera bajo un modelo peer-to-peer **sin despachador centralizado**: los conductores ofertan sus trayectos y los pasajeros eligen una ruta cercana a su punto de bajada.

```mermaid
flowchart TD
    Driver["Estudiante Conductor\nPublica rutas, cupos y desvío máximo"]
    Passenger["Estudiante Pasajero\nBusca cercanía y solicita cupo"]
    Operator["Evaluador / Desarrollador\nEjecuta P01-P10, carbook-cli y revisa trazas"]

    Carbook["CARBOOK · Sistema Distribuido\nCarpooling universitario orientado a eventos\nJava + Python + Go + RabbitMQ + Rust opcional"]

    Driver -->|"Publica ruta y consulta cupos (HTTPS / UI Web)"| Carbook
    Passenger -->|"Explora rutas, solicita cupo y sigue estado (HTTPS / UI Web)"| Carbook
    Operator -->|"Pruebas HTTP, gRPC, RabbitMQ, Jaeger y carbook-cli"| Carbook
```

---

## 1.3 Vista de Contenedores (C4 · Nivel 2)

Todos los contenedores se comunican por nombres DNS dentro de la red interna de Docker Compose (`carbook-net`), sin direcciones IP fijas (`RNF-07`).

```mermaid
flowchart TD
    User["Usuario / Navegador / carbook-cli"]

    subgraph Edge["Borde y Descubrimiento"]
        Web["carbook-web · React + Vite + Nginx + Leaflet + SSE\nObligatorio EP-07 · Puerto 3000"]
        Gateway["api-gateway · Spring Cloud Gateway\nObligatorio · Puerto 8080"]
        Eureka["eureka-server · Spring Cloud Netflix\nObligatorio · Puerto 8761"]
    end

    subgraph Core["Servicios de Negocio Obligatorios"]
        Java["rides-service · Java / Spring Boot + Resilience4j\nRutas · Cupos · Orquestador Saga · Outbox"]
        Python["contributions-service · Python / FastAPI\nCotización REST · Billetera simulada"]
        Go["route-matcher-service · Go / gRPC Server\nProximidad Haversine · Paradas confirmadas"]
        Rust["audit-stream-service · Rust / Tokio + Lapin + Axum\nConsumidor universal # · Timeline + SSE + monitoreo (EP-07)"]
    end

    subgraph Voluntary["Ampliaciones Voluntarias"]
        Jaeger["jaeger · OpenTelemetry Collector + UI\nTrazas OTLP 4317 · UI 16686"]
    end

    subgraph Infra["Mensajería y Persistencia"]
        RMQ["rabbitmq · Broker AMQP 0-9-1\nExchange topic carpool.events · Colas · DLQ"]
        PG["postgres · PostgreSQL 16\nEsquemas aislados por servicio"]
    end

    User -->|"HTTP :3000"| Web
    Web -->|"REST /api/v1/* y SSE"| Gateway
    User -->|"REST /api/v1/*"| Gateway

    Gateway -->|"Descubrimiento Eureka"| Eureka
    Java -->|"Registro Eureka"| Eureka

    Gateway -->|"HTTP/JSON · rutas y solicitudes"| Java
    Gateway -->|"HTTP/JSON · consulta billetera/cotización"| Python
    Gateway -->|"HTTP/SSE · timeline de auditoría + /monitoring/overview"| Rust

    Java -->|"gRPC / Protobuf :9090 · deadline 2000ms"| Go
    Java -->|"REST HTTP/JSON :8000 · POST /quote"| Python

    Java -->|"AMQP Publish Outbox + Consume results"| RMQ
    Python -->|"AMQP Consume SeatReserved + Publish Approved/Rejected"| RMQ
    Go -->|"AMQP Consume RideConfirmed/RideCancelled"| RMQ
    Rust -->|"AMQP Consume binding # solo lectura negocio"| RMQ

    Java -->|"JDBC · rides_schema"| PG
    Python -->|"SQLAlchemy/asyncpg · contributions_schema"| PG
    Go -->|"pgx · geo_schema"| PG
    Rust -->|"SQLx · audit_schema"| PG

    Gateway -.->|"OTLP :4317"| Jaeger
    Java -.->|"OTLP :4317"| Jaeger
    Python -.->|"OTLP :4317"| Jaeger
    Go -.->|"OTLP :4317"| Jaeger
    Rust -.->|"OTLP :4317"| Jaeger
```

---

## 1.4 Vista de Componentes (C4 · Nivel 3)

### 1.4.1 Componentes internos de `rides-service` (Java · Spring Boot)

`rides-service` concentra la coordinación de la Saga, la atomicidad del Transactional Outbox y la protección ante fallos de dependencias síncronas.

```mermaid
flowchart LR
    GW["api-gateway"] --> RideCtrl["RouteController & RideRequestController\nREST API + consulta de estado"]

    RideCtrl --> RouteDomain["RouteDomainService\nPublicación rutas y control cupos"]
    RideCtrl --> SagaOrch["RideSagaOrchestrator\nCoordina pasos y transiciones"]

    SagaOrch --> GrpcClient["RouteMatcherGrpcClient\nDeadline 2000ms + Resilience4j CB"]
    SagaOrch --> RestClient["ContributionsRestClient\nPOST /quote + Resilience4j CB"]

    SagaOrch --> TxReserve["LocalReservationTx\navailable_seats - 1 + Outbox PENDING"]
    TxReserve --> DB[("PostgreSQL · rides_schema")]

    OutboxJob["OutboxDispatcherScheduler\nPolling + Publisher Confirms"] --> DB
    OutboxJob --> RMQ["RabbitMQ · carpool.events"]

    RMQ --> ResultConsumer["ContributionResultConsumer\nIdempotencia processed_events + ACK manual"]
    ResultConsumer --> CompTx["ConfirmOrCompensateTx\nCONFIRMED o CANCELLED_COMPENSATED + available_seats + 1"]
    CompTx --> DB
```

### 1.4.2 Componentes internos de `audit-stream-service` (Rust · Voluntario)

Se diseña como un servicio completamente desacoplado del camino crítico: si `audit-stream-service` se detiene, `P01`–`P10` siguen funcionando con normalidad; al reiniciarse, consume los mensajes encolados en `audit.all-events.q`.

```mermaid
flowchart LR
    RMQ["RabbitMQ · audit.all-events.q\nBinding: #"] --> LapinConsumer["Lapin AMQP Consumer\nTokio task + ACK manual + traceparent"]
    LapinConsumer --> AuditRepo["SQLx Repository\nINSERT ON CONFLICT DO NOTHING en audit_schema"]
    AuditRepo --> PG[("PostgreSQL · audit_schema")]
    LapinConsumer --> Broadcast["tokio::sync::broadcast\nCanal en memoria para eventos en vivo"]
    Broadcast --> AxumSSE["Axum HTTP Router\nGET /api/v1/audit/stream (SSE)"]
    AuditRepo --> AxumQuery["Axum HTTP Router\nGET /api/v1/audit/sagas/{correlationId}"]
```

---

## 1.5 Matriz consolidada de responsabilidades por servicio

| Servicio | Lenguaje / Stack | Protocolos de entrada | Protocolos de salida | Tablas propias |
| :--- | :--- | :--- | :--- | :--- |
| **`rides-service`** | Java 21 · Spring Boot 3 · Resilience4j | REST (vía Gateway), AMQP (`rides.contribution-results.q`) | gRPC (a Go), REST (a Python), AMQP (`SeatReserved`, `RideConfirmed`, `RideCancelled`), OTLP | `routes`, `ride_requests`, `outbox_events`, `processed_events` |
| **`contributions-service`** | Python 3.12 · FastAPI | REST (`POST /api/v1/contributions/quote`), AMQP (`contributions.seat-reserved.q`) | AMQP (`ContributionApproved`, `ContributionRejected`), OTLP | `student_wallets`, `contributions`, `processed_events` |
| **`route-matcher-service`** | Go 1.22 · `google.golang.org/grpc` | gRPC (`EvaluateDropoffProximity`), AMQP (`geo.ride-lifecycle.q`) | OTLP | `proximity_evaluations`, `confirmed_dropoffs`, `processed_events` |
| **`audit-stream-service`** *(voluntario)* | Rust · `tokio`, `lapin`, `sqlx`, `axum` | AMQP (`audit.all-events.q`, binding `#`), HTTP REST/SSE | SSE hacia `carbook-web` / clientes, OTLP | `saga_audit_events` |
| **`carbook-cli`** *(voluntario)* | Rust · `clap`, `reqwest`, `tonic`, `lapin` | CLI local | HTTP (Gateway), gRPC (Go), AMQP (RabbitMQ) | Sin persistencia propia (genera reportes en archivo) |
