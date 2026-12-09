# 03. Modelo de Datos, Aislamiento y Contratos de Interoperabilidad

> **Referencias:** [02-arquitectura-y-componentes.md](../SRS/02-arquitectura-y-componentes.md) · [03-requisitos-funcionales.md](../SRS/03-requisitos-funcionales.md)

---

## 3.1 Estrategia de aislamiento de datos en PostgreSQL

Aunque la infraestructura utiliza una sola instancia de PostgreSQL (`postgres:16-alpine`), la **propiedad de datos (`RNF-06`)** se hace cumplir a nivel de base de datos mediante **4 esquemas independientes y 4 usuarios/roles dedicados** con privilegios restringidos exclusivamente a su esquema:

| Servicio | Esquema PostgreSQL | Usuario DB | Tablas de su exclusiva propiedad |
| :--- | :--- | :--- | :--- |
| **`rides-service` (Java)** | `rides_schema` | `rides_user` | `routes`, `ride_requests`, `outbox_events`, `processed_events` |
| **`contributions-service` (Python)** | `contributions_schema` | `contributions_user` | `student_wallets`, `contributions`, `processed_events` |
| **`route-matcher-service` (Go)** | `geo_schema` | `geo_user` | `proximity_evaluations`, `confirmed_dropoffs`, `processed_events` |
| **`audit-stream-service` (Rust · voluntario)** | `audit_schema` | `audit_user` | `saga_audit_events` |

> **Regla estricta:** Ningún servicio tiene permisos `SELECT/INSERT/UPDATE/DELETE` sobre tablas de otro esquema. Toda sincronización de datos entre fronteras ocurre únicamente por REST, gRPC o eventos en RabbitMQ.

---

## 3.2 Modelo Entidad-Relación por dominio

```mermaid
erDiagram
    ROUTES {
        uuid id PK
        string driver_id
        string driver_name
        string vehicle_label
        string origin_name
        string destination_name
        jsonb waypoints
        double end_lat
        double end_lng
        int max_detour_meters
        int contribution_cents
        int total_seats
        int available_seats
        string departure_time
        timestamp created_at
    }

    RIDE_REQUESTS {
        uuid id PK
        uuid correlation_id
        uuid route_id FK
        string passenger_id
        double dropoff_lat
        double dropoff_lng
        double distance_meters
        int quoted_amount_cents
        string status
        string failure_reason
        timestamp created_at
        timestamp updated_at
    }

    OUTBOX_EVENTS {
        uuid id PK
        uuid event_id
        uuid correlation_id
        string event_type
        string routing_key
        jsonb payload
        string status
        int retry_count
        timestamp created_at
        timestamp sent_at
    }

    STUDENT_WALLETS {
        string student_id PK
        string display_name
        int balance_cents
        timestamp updated_at
    }

    CONTRIBUTIONS {
        uuid id PK
        uuid request_id
        uuid correlation_id
        string passenger_id
        int amount_cents
        string status
        string reason
        timestamp created_at
    }

    PROXIMITY_EVALUATIONS {
        uuid id PK
        uuid correlation_id
        uuid route_id
        double distance_meters
        bool is_within_range
        timestamp evaluated_at
    }

    CONFIRMED_DROPOFFS {
        uuid request_id PK
        uuid correlation_id
        uuid route_id
        string passenger_id
        double dropoff_lat
        double dropoff_lng
        string status
        timestamp updated_at
    }

    SAGA_AUDIT_EVENTS {
        uuid event_id PK
        uuid correlation_id
        string event_type
        string routing_key
        string source_service
        jsonb payload
        timestamp occurred_at
        timestamp received_at
    }

    ROUTES ||--o{ RIDE_REQUESTS : "recibe solicitudes (rides_schema)"
    STUDENT_WALLETS ||--o{ CONTRIBUTIONS : "debita aporte (contributions_schema)"
```

*(Cada esquema `rides_schema`, `contributions_schema` y `geo_schema` incluye además su propia tabla `processed_events(event_id UUID PRIMARY KEY, event_type VARCHAR, processed_at TIMESTAMPTZ)` para garantizar idempotencia).*

---

## 3.3 Contratos REST (HTTP/JSON)

Todos los endpoints externos se exponen a través de **`api-gateway` (`:8080`)**.

### 3.3.1 `rides-service` (Java)

| Método y ruta | Uso | Códigos de respuesta |
| :--- | :--- | :--- |
| `POST /api/v1/routes` | Estudiante conductor publica una ruta con `waypoints` y cupos. | `201 Created`, `400 Bad Request` |
| `GET /api/v1/routes` | Lista rutas disponibles (opcionalmente filtradas por cupos > 0). | `200 OK` |
| `POST /api/v1/ride-requests` | Estudiante pasajero solicita cupo; ejecuta gRPC Go + REST Python + reserva local + Outbox. | `202 Accepted` (`SEAT_RESERVED`), `409 Conflict` (sin cupos), `422 Unprocessable Entity` (fuera de rango), `503 Service Unavailable` (Go/Python caído o timeout) |
| `GET /api/v1/ride-requests/{requestId}` | Consulta estado persistido de la Saga (`PENDING_VALIDATION`, `FAILED_VALIDATION`, `SEAT_RESERVED`, `CONFIRMED`, `CANCELLED_COMPENSATED`). | `200 OK`, `404 Not Found` |
| `GET /api/v1/ride-requests` | Historial persistido del Portal (CBK-25/P11): filtrable por `passengerId` y/o `status`, ordenado por `created_at DESC`. Recupera el estado real tras recargar la app. | `200 OK`, `422 Unprocessable Entity` (status inválido) |
| `GET /api/v1/ride-requests/summary` | Conteos reales por estado + eventos `PENDING` en `outbox_events` (CBK-25); lo consume el monitoreo (CBK-26). | `200 OK` |

**Ejemplo `POST /api/v1/ride-requests` (Request):**
```json
{
  "routeId": "6f3e2b10-9a12-4c2b-9d18-0123456789ab",
  "passengerId": "student-ana",
  "dropoffLat": -0.180653,
  "dropoffLng": -78.484863,
  "simulateTransientError": false,
  "simulatePermanentError": false
}
```

**Ejemplo respuesta `202 Accepted`:**
```json
{
  "requestId": "9a8b7c6d-1234-4f00-abcd-001122334455",
  "correlationId": "c1112222-3333-4444-8888-99990000aaaa",
  "status": "SEAT_RESERVED",
  "distanceMeters": 182.4,
  "quotedAmountCents": 100
}
```

### 3.3.2 `contributions-service` (Python · FastAPI)

| Método y ruta | Uso | Códigos de respuesta |
| :--- | :--- | :--- |
| `POST /api/v1/contributions/quote` | Llamada síncrona desde `rides-service`: calcula el aporte simbólico del tramo y valida existencia de la billetera. | `200 OK`, `404 Not Found` |
| `GET /api/v1/wallets/{studentId}` | Consulta saldo actual de la billetera estudiantil simulada (útil para UI y verificación `P01`/`P07`). | `200 OK`, `404 Not Found` |

**Ejemplo `POST /api/v1/contributions/quote`:**
```json
// Request (Java -> Python)
{
  "correlationId": "c1112222-3333-4444-8888-99990000aaaa",
  "passengerId": "student-ana",
  "distanceMeters": 182.4,
  "baseContributionCents": 100
}

// Response 200 OK
{
  "passengerId": "student-ana",
  "quotedAmountCents": 100,
  "walletExists": true,
  "currentBalanceCents": 500
}
```

### 3.3.3 `audit-stream-service` (Rust · Voluntario)

| Método y ruta | Uso | Códigos de respuesta |
| :--- | :--- | :--- |
| `GET /api/v1/audit/sagas/{correlationId}` | Devuelve la línea de tiempo ordenada de todos los eventos RabbitMQ capturados para una Saga, con metadatos reales de reintentos por evento (`retryCount` desde el header `x-retry-count` y `xDeathCount` desde `x-death`; CBK-26). | `200 OK` |
| `GET /api/v1/audit/stream` | Stream Server-Sent Events (`text/event-stream`) en tiempo real hacia la vista `Sistema` de CARBOOK. Cada evento lleva `id: <eventId>`; ante reconexión se acepta `Last-Event-ID` (cabecera o `?lastEventId=`) y se reproducen los eventos persistidos posteriores antes del broadcast en vivo. Keep-alive cada 15 s. | `200 OK (stream)` |
| `GET /api/v1/monitoring/overview` | Monitoreo real (CBK-26/P15): salud+latencia de rides/contributions/route-matcher/rabbitmq/audit, conteos de Sagas vía rides-service y `messages_ready`/`unacknowledged`/DLQ vía RabbitMQ Management API. Cero datos simulados. | `200 OK` |

---

## 3.4 Contrato gRPC (`proto/route_matcher.proto`)

Definido en `proto/route_matcher.proto` como fuente única de verdad para generar el servidor en Go (`route-matcher-service:9090`) y el cliente en Java (`rides-service`).

```protobuf
syntax = "proto3";

package routematcher.v1;

option go_package = "carbook/route-matcher-service/gen/routematcher/v1;routematcherv1";
option java_multiple_files = true;
option java_package = "com.carbook.rides.grpc.routematcher.v1";

service RouteMatcherService {
  rpc EvaluateDropoffProximity (ProximityRequest) returns (ProximityResponse);
}

message ProximityRequest {
  string correlation_id = 1;
  string route_id = 2;
  double route_end_lat = 3;
  double route_end_lng = 4;
  double dropoff_lat = 5;
  double dropoff_lng = 6;
  double max_detour_meters = 7;
}

message ProximityResponse {
  bool is_within_range = 1;
  double distance_meters = 2;
  string evaluation_id = 3;
  string reason = 4;
}
```

**Códigos de estado gRPC manejados por Java:**
- `OK`: procesa `is_within_range` (`false` → `422 Unprocessable Entity` + estado `FAILED_VALIDATION`).
- `DEADLINE_EXCEEDED` / `UNAVAILABLE`: mapea a `503 Service Unavailable` + estado `FAILED_VALIDATION` sin descontar cupo (`P10`).
- `INVALID_ARGUMENT`: mapea a `400 Bad Request`.

---

## 3.5 Topología RabbitMQ y Contratos de Eventos

- **Exchange principal:** `carpool.events` (tipo `topic`, `durable = true`).
- **Exchange de Dead Letter:** `carpool.dlx` (tipo `direct`, `durable = true`).
- **Propiedades de publicación:** `delivery_mode = 2` (persistente), `content_type = application/json`, confirmación mediante *Publisher Confirms*.

| Cola durable | Binding sobre `carpool.events` | Consumidor | Cola de reintento (TTL 2000ms) | Dead Letter Queue (`*.dlq`) |
| :--- | :--- | :--- | :--- | :--- |
| `contributions.seat-reserved.q` | `ride.seat.reserved` | `contributions-service` (Python) | `contributions.seat-reserved.retry.q` | `contributions.seat-reserved.dlq` |
| `rides.contribution-results.q` | `contribution.approved`, `contribution.rejected` | `rides-service` (Java) | `rides.contribution-results.retry.q` | `rides.contribution-results.dlq` |
| `geo.ride-lifecycle.q` | `ride.confirmed`, `ride.cancelled` | `route-matcher-service` (Go) | `geo.ride-lifecycle.retry.q` | `geo.ride-lifecycle.dlq` |
| `audit.all-events.q` *(voluntario)* | `#` | `audit-stream-service` (Rust) | N/A (descarte a DLQ tras 3 fallos) | `audit.all-events.dlq` |

### Envolvente estándar de eventos (JSON)

Todos los eventos publicados en `carpool.events` comparten la misma envolvente para garantizar trazabilidad y deduplicación:

```json
{
  "eventId": "d4e5f6a7-1111-4222-8333-444455556666",
  "eventType": "SeatReserved",
  "occurredAt": "2026-12-07T17:20:00Z",
  "correlationId": "c1112222-3333-4444-8888-99990000aaaa",
  "traceparent": "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01",
  "payload": {
    "requestId": "9a8b7c6d-1234-4f00-abcd-001122334455",
    "routeId": "6f3e2b10-9a12-4c2b-9d18-0123456789ab",
    "passengerId": "student-ana",
    "dropoffLat": -0.180653,
    "dropoffLng": -78.484863,
    "amountCents": 100,
    "simulateTransientError": false,
    "simulatePermanentError": false
  }
}
```

| `eventType` | Routing Key | Productor | Consumidor(es) |
| :--- | :--- | :--- | :--- |
| `SeatReserved` | `ride.seat.reserved` | `rides-service` (Outbox) | `contributions-service` (Python), `audit-stream-service` (Rust) |
| `ContributionApproved` | `contribution.approved` | `contributions-service` | `rides-service` (Java), `audit-stream-service` (Rust) |
| `ContributionRejected` | `contribution.rejected` | `contributions-service` | `rides-service` (Java), `audit-stream-service` (Rust) |
| `RideConfirmed` | `ride.confirmed` | `rides-service` (Outbox) | `route-matcher-service` (Go), `audit-stream-service` (Rust) |
| `RideCancelled` | `ride.cancelled` | `rides-service` (Outbox) | `route-matcher-service` (Go), `audit-stream-service` (Rust) |
