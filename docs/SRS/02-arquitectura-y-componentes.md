# 02. Arquitectura y Componentes

> **Fuente:** [INDICACIONES.md](../../INDICACIONES.md)

---

## 2.1 Componentes de la arquitectura

| Componente | Nombre del servicio / tecnología | Responsabilidad en el dominio |
| :--- | :--- | :--- |
| **Java · Spring Boot** | `rides-service` (Servicio A) | Gestiona rutas de estudiantes conductores y cupos disponibles, coordina la Saga de solicitud de cupo, aplica Transactional Outbox y ejecuta la compensación de cupos. |
| **Python · FastAPI** | `contributions-service` (Servicio B) | Expone la cotización REST síncrona del aporte simbólico (`POST /api/v1/contributions/quote`) y consume/publica eventos en RabbitMQ para debitar la billetera estudiantil simulada. |
| **Go** | `route-matcher-service` (Servicio C) | Expone la operación unary gRPC `EvaluateDropoffProximity` para validar cercanía de bajada respecto a la ruta y consume eventos de ciclo de vida de viaje en RabbitMQ para registrar paradas confirmadas/canceladas. |
| **RabbitMQ** | `rabbitmq` (1 broker) | Exchange `carpool.events` (`topic`), colas durables por consumidor, colas de reintento/espera o reencolado controlado y DLQ (`*.dlq`). |
| **Spring Cloud Eureka + Gateway** | `eureka-server` + `api-gateway` | Mantiene el punto de entrada HTTP único y descubrimiento de `rides-service` mediante Eureka; enruta hacia `contributions-service` por nombre de servicio. |
| **Persistencia** | PostgreSQL (estado propio por servicio) | Aislamiento lógico por servicio/esquema: estado de negocio, `outbox_events` y `processed_events` para idempotencia. |
| **Docker Compose** | `docker-compose.yml` | Orquesta de forma reproducible `rides-service`, `contributions-service`, `route-matcher-service`, `eureka-server`, `api-gateway`, `rabbitmq` y `postgres`. |

---

## 2.2 Arquitectura del sistema (etiquetada)

```text
                         Cliente HTTP
                              │
                              ▼
                     Spring Cloud Gateway
        Eureka (rides-service) │ DNS Compose (contributions-service, route-matcher-service)
                              │
                              ▼
   ┌────────────────────────────────────────────────────────┐
   │             rides-service · Java / Spring Boot         │
   │   Rutas · Cupos · Coordinador Saga · Outbox · Comp.    │
   └────────────────────────────────────────────────────────┘
       │                       │                       ▲
       │ gRPC (.proto)         │ REST (HTTP/JSON)      │
       │ EvaluateDropoff       │ POST /api/v1/         │
       │ Proximity (deadline)  │ contributions/quote   │
       ▼                       ▼                       │
   ┌──────────────────┐   ┌───────────────────────────────┐
   │ route-matcher-   │   │    contributions-service      │
   │ service · Go     │   │      Python / FastAPI         │
   │ Proximidad geo y │   │ Cotización REST + Billetera   │
   │ paradas confirm. │   │ estudiantil simulada          │
   └──────────────────┘   └───────────────────────────────┘
       ▲                               │         ▲
       │ RabbitMQ                      │         │
       │ ride.confirmed /              ▼         │
       │ ride.cancelled      ┌───────────────────────────┐
       └─────────────────────│ RabbitMQ · carpool.events │
                             │ (exchange: topic)         │◄──── rides-service:
                             │ · SeatReserved            │      publica SeatReserved,
                             │ · ContributionApproved    │      RideConfirmed, RideCancelled;
                             │ · ContributionRejected    │      consume resultados aporte
                             │ Colas durables · DLQ      │
                             └───────────────────────────┘
```

---

## 2.3 Matriz de autoridad y propiedad de datos

Ningún servicio puede leer o escribir tablas privadas pertenecientes a otro servicio, incluso si comparten instancia de PostgreSQL.

| Servicio | Autoridad de negocio | Tablas propias |
| :--- | :--- | :--- |
| **`rides-service` (Java)** | Rutas publicadas, cupos disponibles (`available_seats`), estado de solicitudes de cupo (Saga) y despacho Outbox. | `routes`, `ride_requests`, `outbox_events`, `processed_events` |
| **`contributions-service` (Python)** | Saldo simulado de billeteras estudiantiles y registros de aportes simbólicos por solicitud. | `student_wallets`, `contributions`, `processed_events` |
| **`route-matcher-service` (Go)** | Evaluaciones de proximidad geográfica de puntos de bajada y registro de paradas confirmadas/canceladas por ruta. | `proximity_evaluations`, `confirmed_dropoffs`, `processed_events` |

---

## 2.4 Reglas de comunicación entre servicios

1. **REST Java → Python (`POST /api/v1/contributions/quote`):** Consulta síncrona previa a reservar cupo para calcular/validar el aporte simbólico del tramo según distancia/zona. Finalidad de negocio distinta de gRPC.
2. **gRPC Java → Go (`EvaluateDropoffProximity`):** Llamada unary síncrona definida en `route_matcher.proto` con **deadline configurado en Java** para verificar si la casa/punto de bajada del pasajero está dentro del radio aceptable de la ruta.
3. **RabbitMQ (Java ↔ Python, Java → Go):** Comunicación asíncrona para desacoplar el débito del aporte simbólico (`SeatReserved` → `ContributionApproved` / `ContributionRejected`) y la actualización de paradas confirmadas/canceladas (`RideConfirmed` / `RideCancelled`).
4. **No** se convierten todas las comunicaciones en eventos ni se duplican operaciones sin justificación.

---

## 2.5 Alcance de infraestructura

- **Balanceo y réplicas:** No se exige volver a implementar el balanceo ni la topología de réplicas PostgreSQL del taller anterior. Si se reutilizan, deben conservarse operativas.
- **Descubrimiento y DNS:** Eureka y Spring Cloud Gateway se mantienen para `rides-service` (Java). `contributions-service` (Python) y `route-matcher-service` (Go) se localizan mediante los nombres de servicio de Docker Compose, sin exigir registro en Eureka.
- **Direccionamiento:** Está prohibido utilizar direcciones IP fijas entre servicios.
- **Aislamiento de datos:** Compartir una instancia de PostgreSQL implica esquemas/tablas separadas por servicio y cero accesos cruzados.
