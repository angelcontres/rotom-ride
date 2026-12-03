# 03. Requisitos Funcionales y Contratos

> **Fuente:** [INDICACIONES.md](../../INDICACIONES.md)

Los requisitos funcionales se agrupan en cuatro bloques según las especificaciones del reto (`RF-A`, `RF-B`, `RF-C`, `RF-D`) e incorporan los contratos concretos del dominio de **Carpooling Universitario**.

---

## A. Diseño del dominio, límites y contratos

| ID | Requisito | Criterio de cumplimiento en el dominio |
| :--- | :--- | :--- |
| **RF-A1** | **Capacidades y autoridad de datos** | `rides-service` (Java) es autoridad de rutas, cupos y estado Saga; `contributions-service` (Python) es autoridad de billeteras estudiantiles y aportes; `route-matcher-service` (Go) es autoridad de evaluaciones de proximidad y paradas confirmadas. |
| **RF-A2** | **Modelado del proceso empresarial** | Solicitud de cupo: validar cercanía (Go gRPC) → cotizar aporte (Python REST) → reservar cupo + Outbox (`SEAT_RESERVED`) → debitar aporte (Python RabbitMQ) → confirmar (`CONFIRMED` + `RideConfirmed`) o compensar (`CANCELLED_COMPENSATED` + `available_seats + 1`). |
| **RF-A3** | **Contratos documentados y justificación** | Contratos REST, RabbitMQ y gRPC definidos abajo. **Síncrono (gRPC/REST):** validación inmediata de cercanía y cotización antes de bloquear cupo. **Asíncrono (RabbitMQ):** cobro del aporte, resultados de Saga y notificación de paradas para tolerar fallos temporales sin bloquear la petición HTTP. |
| **RF-A4** | **Coordinación y aislamiento de datos** | `rides-service` coordina la Saga. Ningún servicio consulta o modifica tablas privadas de otro servicio. |

### Contratos REST principales

| Servicio | Método y ruta | Uso |
| :--- | :--- | :--- |
| `api-gateway` → `rides-service` | `POST /api/v1/routes` | Estudiante conductor publica ruta y `availableSeats`. |
| `api-gateway` → `rides-service` | `GET /api/v1/routes` | Estudiantes pasajeros consultan rutas disponibles. |
| `api-gateway` → `rides-service` | `POST /api/v1/ride-requests` | Estudiante pasajero solicita cupo con coordenadas de bajada (inicia Saga y retorna `correlationId` / `requestId`). |
| `api-gateway` → `rides-service` | `GET /api/v1/ride-requests/{requestId}` | Consulta el estado persistido de la Saga. |
| `api-gateway` / `rides-service` → `contributions-service` | `POST /api/v1/contributions/quote` | Calcula el aporte simbólico estimado del tramo y verifica elegibilidad básica de la billetera estudiantil. |

---

## B. Comunicación asíncrona con RabbitMQ

| ID | Requisito | Criterio de cumplimiento en el dominio |
| :--- | :--- | :--- |
| **RF-B1** | **Topología del broker** | Exchange `carpool.events` de tipo `topic` (durable) y colas durables por consumidor con sus DLQ dedicadas. |
| **RF-B2** | **Eventos de negocio** | Se publican `SeatReserved`, `ContributionApproved`, `ContributionRejected`, `RideConfirmed` y `RideCancelled`. |
| **RF-B3** | **Participación políglota en mensajería** | Los tres servicios participan: Java produce (`SeatReserved`, `RideConfirmed`, `RideCancelled`) y consume (`ContributionApproved`, `ContributionRejected`); Python consume (`SeatReserved`) y produce (`ContributionApproved`, `ContributionRejected`); Go consume (`RideConfirmed`, `RideCancelled`). |
| **RF-B4** | **Esquema mínimo de evento** | Todo mensaje incluye `eventId`, `eventType`, `occurredAt`, `correlationId` y `payload` con los datos mínimos del contrato, persistidos en tablas de eventos/outbox/idempotencia. |
| **RF-B5** | **Durabilidad y publisher confirms** | Colas y exchange durables, mensajes con `delivery_mode=2` (persistentes), y confirmación explícita de publicación (publisher confirms) antes de marcar el outbox como enviado. |
| **RF-B6** | **ACK, reintentos limitados y DLQ** | ACK manual únicamente tras confirmar persistencia local. Ante fallos transitorios (ej. error temporal simulado), aplicar reintentos limitados (ej. máximo 3 intentos). Al agotar reintentos o ante fallo permanente/mensaje inválido, enrutar a la DLQ correspondiente sin bucles infinitos. |

### Topología RabbitMQ (`carpool.events`, tipo `topic`)

| Cola durable | Routing keys (bindings) | Consumidor | DLQ asociada |
| :--- | :--- | :--- | :--- |
| `contributions.seat-reserved.q` | `ride.seat.reserved` | `contributions-service` (Python) | `contributions.seat-reserved.dlq` |
| `rides.contribution-results.q` | `contribution.approved`, `contribution.rejected` | `rides-service` (Java) | `rides.contribution-results.dlq` |
| `geo.ride-lifecycle.q` | `ride.confirmed`, `ride.cancelled` | `route-matcher-service` (Go) | `geo.ride-lifecycle.dlq` |

### Contrato base de eventos (JSON)

```json
{
  "eventId": "uuid-v4",
  "eventType": "SeatReserved",
  "occurredAt": "2026-12-03T11:40:00Z",
  "correlationId": "uuid-v4-saga",
  "payload": {
    "requestId": "uuid-v4",
    "routeId": "uuid-v4",
    "passengerId": "student-ana",
    "amountCents": 100
  }
}
```

---

## C. Consistencia eventual y coordinación (Saga)

| ID | Requisito | Criterio de cumplimiento en el dominio |
| :--- | :--- | :--- |
| **RF-C1** | **Modalidad de Saga** | **Orquestación** coordinada por `rides-service` (Java). Se elige orquestación para centralizar la máquina de estados del cupo, facilitar la trazabilidad de la compensación de `available_seats` y exponer un único punto de consulta de estado de la solicitud. |
| **RF-C2** | **Coordinación multi-paso** | Paso 1: validación gRPC en Go → Paso 2: cotización REST + reserva local de cupo + evento `SeatReserved` → Paso 3: débito en Python (`ContributionApproved`/`ContributionRejected`) → Paso 4: confirmación o compensación en Java y notificación `RideConfirmed`/`RideCancelled` consumida por Go. |
| **RF-C3** | **Persistencia y consulta de estado** | Tabla `ride_requests` con consulta vía `GET /api/v1/ride-requests/{requestId}` y estados: `PENDING_VALIDATION`, `FAILED_VALIDATION`, `SEAT_RESERVED`, `CONFIRMED`, `CANCELLED_COMPENSATED`. |
| **RF-C4** | **Compensación real y persistente** | Ante `ContributionRejected`, `rides-service` ejecuta en transacción local `available_seats = available_seats + 1` en `routes`, actualiza `ride_requests.status = CANCELLED_COMPENSATED` y emite `RideCancelled`. |
| **RF-C5** | **Idempotencia en el consumo** | Cada consumidor verifica `eventId` en su tabla `processed_events` dentro de la misma transacción de negocio para evitar efectos duplicados (sin doble cobro en Python ni doble devolución de cupo en Java). |
| **RF-C6** | **Transactional Outbox** | Al reservar un cupo (`SEAT_RESERVED`), `rides-service` persiste el descuento en `routes`, la solicitud en `ride_requests` y el registro `PENDING` en `outbox_events` en la misma transacción ACID. Un scheduler despacha hacia RabbitMQ y marca `SENT` solo tras recibir publisher confirm. |

> **Riesgo documentado del Outbox:** Si el despachador publica el mensaje en RabbitMQ y el proceso cae antes de marcar el registro `outbox_events` como `SENT`, al reiniciar volverá a despacharlo con el **mismo `eventId`**. Los consumidores garantizan consistencia mediante su tabla `processed_events` (idempotencia).

---

## D. Arquitectura políglota e interoperabilidad REST / gRPC

| ID | Requisito | Criterio de cumplimiento en el dominio |
| :--- | :--- | :--- |
| **RF-D1** | **Servicio B en Python** | `contributions-service` (FastAPI) expone `POST /api/v1/contributions/quote`, persiste billeteras/aportes y consume `SeatReserved`. |
| **RF-D2** | **Servicio C en Go** | `route-matcher-service` (Go) calcula proximidad geográfica (distancia Haversine entre punto de bajada y ruta), persiste evaluaciones/paradas y consume eventos de ciclo de vida. |
| **RF-D3** | **Contrato `.proto`** | Contrato `proto/route_matcher.proto` con operación unary `EvaluateDropoffProximity`. |
| **RF-D4** | **Generación cliente/servidor** | Servidor gRPC generado e implementado en Go; cliente gRPC generado en Java (Spring Boot) consumiendo el servicio por DNS de Compose (`route-matcher-service:9090`). |
| **RF-D5** | **Uso de gRPC en flujo real** | Ejecutado en `POST /api/v1/ride-requests` para aprobar/rechazar la solicitud según si la distancia de desvío (`distance_meters`) está dentro del radio permitido (`max_detour_meters`). |
| **RF-D6** | **Deadline y manejo de indisponibilidad** | Cliente Java configura un deadline explícito (ej. `2000 ms`). Si `route-matcher-service` está caído o vence el timeout, la solicitud pasa a `FAILED_VALIDATION` sin descontar cupo y responde HTTP `503 Service Unavailable` (nunca éxito falso). |
| **RF-D7** | **Análisis comparativo** | Documentar en `README.md` y PDF las diferencias observadas entre REST (JSON/HTTP), gRPC (Protobuf/HTTP2/contrato estricto/deadline) y RabbitMQ (desacoplamiento temporal, durabilidad, consistencia eventual). |

### Contrato gRPC (`route_matcher.proto`)

```protobuf
syntax = "proto3";
package routematcher.v1;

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
