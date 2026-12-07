# 02. Flujos de la Saga, Consistencia Eventual y Resiliencia

> **Referencias:** [03-requisitos-funcionales.md](../SRS/03-requisitos-funcionales.md) · [05-plan-de-pruebas.md](../SRS/05-plan-de-pruebas.md)

---

## 2.1 Máquina de estados de la Saga (`ride_requests.status`)

`rides-service` (Java) es la autoridad única del estado de cada solicitud de cupo. Toda transición queda persistida en `rides_schema.ride_requests` y es consultable vía `GET /api/v1/ride-requests/{requestId}`.

```mermaid
stateDiagram-v2
    [*] --> PENDING_VALIDATION: POST /api/v1/ride-requests
    PENDING_VALIDATION --> FAILED_VALIDATION: Go gRPC fuera de rango, timeout/503 o sin cupos
    PENDING_VALIDATION --> SEAT_RESERVED: Tx ACID local (available_seats - 1 + Outbox PENDING)
    SEAT_RESERVED --> CONFIRMED: Evento ContributionApproved -> publica RideConfirmed
    SEAT_RESERVED --> CANCELLED_COMPENSATED: Evento ContributionRejected -> available_seats + 1 + RideCancelled
    FAILED_VALIDATION --> [*]
    CONFIRMED --> [*]
    CANCELLED_COMPENSATED --> [*]
```

| Estado | Significado en el negocio | Efecto sobre `available_seats` | Estado final |
| :--- | :--- | :--- | :--- |
| `PENDING_VALIDATION` | Solicitud recibida; ejecutando validación gRPC (Go) y cotización REST (Python). | Sin cambios (`0`) | No |
| `FAILED_VALIDATION` | Punto de bajada fuera de radio, `route-matcher-service` caído/timeout (`503`) o error en cotización. | Sin cambios (`0`) | Sí |
| `SEAT_RESERVED` | Cupo bloqueado temporalmente; evento `SeatReserved` en Outbox pendiente/despachado. | `-1` | No |
| `CONFIRMED` | Billetera debitada en Python (`ContributionApproved`); viaje confirmado y parada enviada a Go. | `-1` (definitivo) | Sí |
| `CANCELLED_COMPENSATED` | Débito rechazado (`ContributionRejected`); cupo devuelto por compensación real. | `-1` seguido de `+1` (neto `0`) | Sí |

---

## 2.2 Secuencia 1 — Flujo distribuido exitoso (`P01`)

Este diagrama muestra el recorrido completo de una solicitud válida, combinando comunicación síncrona (**gRPC** y **REST**) con comunicación asíncrona (**Outbox + RabbitMQ**) y la captura pasiva en **Rust**.

```mermaid
sequenceDiagram
    autonumber
    participant Client as Cliente / carbook-web
    participant GW as api-gateway
    participant Java as rides-service (Java)
    participant Go as route-matcher-service (Go)
    participant Py as contributions-service (Python)
    participant DB as PostgreSQL (esquemas)
    participant RMQ as RabbitMQ (carpool.events)
    participant Rust as audit-stream-service (Rust)

    Client->>GW: POST /api/v1/ride-requests
    GW->>Java: Reenvía solicitud (correlationId)
    Java->>DB: INSERT ride_requests (PENDING_VALIDATION)

    Java->>Go: gRPC EvaluateDropoffProximity (deadline 2000ms)
    Go->>DB: INSERT geo_schema.proximity_evaluations
    Go-->>Java: is_within_range=true, distance_meters=180

    Java->>Py: REST POST /api/v1/contributions/quote
    Py-->>Java: amountCents=100, eligible=true

    rect rgb(30, 41, 59)
        Note over Java,DB: Transacción ACID local (Transactional Outbox)
        Java->>DB: UPDATE routes SET available_seats = available_seats - 1
        Java->>DB: UPDATE ride_requests SET status = SEAT_RESERVED
        Java->>DB: INSERT outbox_events (SeatReserved, PENDING)
    end
    Java-->>Client: 202 Accepted (requestId, correlationId, SEAT_RESERVED)

    loop Outbox Dispatcher Scheduler
        Java->>RMQ: Publish SeatReserved (routingKey: ride.seat.reserved)
        RMQ-->>Java: Publisher Confirm (ACK)
        Java->>DB: UPDATE outbox_events SET status = SENT
    end

    RMQ-->>Rust: Deliver SeatReserved (audit.all-events.q)
    Rust->>DB: INSERT audit_schema.saga_audit_events + Push SSE

    RMQ-->>Py: Deliver SeatReserved (contributions.seat-reserved.q)
    Py->>DB: Verifica processed_events + debita student_wallets
    Py->>RMQ: Publish ContributionApproved + ACK manual a RMQ

    RMQ-->>Rust: Deliver ContributionApproved
    Rust->>DB: INSERT audit_schema.saga_audit_events + Push SSE

    RMQ-->>Java: Deliver ContributionApproved (rides.contribution-results.q)
    rect rgb(30, 41, 59)
        Note over Java,DB: Cierre de Saga + Outbox RideConfirmed
        Java->>DB: Verifica processed_events + UPDATE ride_requests = CONFIRMED
        Java->>DB: INSERT outbox_events (RideConfirmed, PENDING)
    end
    Java-->>RMQ: ACK manual + Dispatcher publica RideConfirmed

    RMQ-->>Go: Deliver RideConfirmed (geo.ride-lifecycle.q)
    Go->>DB: Verifica processed_events + INSERT confirmed_dropoffs + ACK manual

    RMQ-->>Rust: Deliver RideConfirmed
    Rust->>DB: INSERT audit_schema.saga_audit_events + Push SSE
```

---

## 2.3 Secuencia 2 — Fallo posterior y Compensación Real (`P07`)

La compensación ocurre cuando el cupo ya fue reservado en PostgreSQL (`SEAT_RESERVED`, `available_seats - 1`), pero en el paso asíncrono posterior `contributions-service` rechaza el aporte simulado (por ejemplo, estudiante Luis con saldo `$0.50` para un aporte de `$1.00`).

```mermaid
sequenceDiagram
    autonumber
    participant Java as rides-service (Java)
    participant Py as contributions-service (Python)
    participant Go as route-matcher-service (Go)
    participant DB as PostgreSQL (esquemas)
    participant RMQ as RabbitMQ (carpool.events)
    participant Rust as audit-stream-service (Rust)

    Note over Java,DB: Cupo ya descontado (available_seats - 1, status = SEAT_RESERVED)
    RMQ-->>Py: Deliver SeatReserved (contributions.seat-reserved.q)
    Py->>DB: Verifica processed_events (eventId único)
    Py->>DB: Evalúa saldo en student_wallets -> INSUFICIENTE
    Py->>DB: INSERT contributions (REJECTED) + INSERT processed_events
    Py->>RMQ: Publish ContributionRejected (routingKey: contribution.rejected)
    Py-->>RMQ: ACK manual

    RMQ-->>Rust: Deliver ContributionRejected -> audit_schema + Push SSE

    RMQ-->>Java: Deliver ContributionRejected (rides.contribution-results.q)
    rect rgb(69, 26, 26)
        Note over Java,DB: Transacción ACID de Compensación Real
        Java->>DB: Verifica processed_events (sin doble devolución)
        Java->>DB: UPDATE routes SET available_seats = available_seats + 1
        Java->>DB: UPDATE ride_requests SET status = CANCELLED_COMPENSATED
        Java->>DB: INSERT outbox_events (RideCancelled, PENDING)
        Java->>DB: INSERT processed_events
    end
    Java-->>RMQ: ACK manual + Outbox publica RideCancelled

    RMQ-->>Go: Deliver RideCancelled (geo.ride-lifecycle.q)
    Go->>DB: Registra cancelación en confirmed_dropoffs (status = CANCELLED) + ACK manual

    RMQ-->>Rust: Deliver RideCancelled -> audit_schema + Push SSE
```

---

## 2.4 Mecanismos de resiliencia, recuperación y garantías (`P02`–`P10`)

### 2.4.1 Transactional Outbox y caída del broker (`P08`)
- **Garantía de atomicidad:** La modificación de negocio (`available_seats - 1`, `ride_requests`) y la inserción en `outbox_events` (`status = PENDING`) comparten la misma transacción PostgreSQL.
- **Cuando RabbitMQ está caído:** La reserva local se completa y el usuario recibe `202 Accepted` (`SEAT_RESERVED`), mientras el despachador de `rides-service` falla al publicar y conserva el registro en `PENDING` con `retry_count` y `next_attempt_at`.
- **Recuperación:** Al volver RabbitMQ, el despachador publica con `delivery_mode = 2`, espera el *Publisher Confirm* del broker y recién entonces marca `SENT`.
- **Riesgo documentado (at-least-once):** Si el despachador logra publicar en RabbitMQ pero el contenedor Java cae antes de ejecutar `UPDATE outbox_events SET status = 'SENT'`, al reiniciar volverá a despachar el evento con el **mismo `eventId`**. Por eso la idempotencia en los consumidores es obligatoria.

### 2.4.2 Idempotencia en consumidores (`P04`)
Todos los consumidores (`Java`, `Python`, `Go`, y `Rust`) implementan el patrón *Idempotent Receiver* usando su tabla local `processed_events(event_id PRIMARY KEY)`:
1. El consumidor abre una transacción local en su esquema PostgreSQL.
2. Intenta `INSERT INTO processed_events(event_id, event_type, processed_at) VALUES (...) ON CONFLICT (event_id) DO NOTHING`.
3. Si `rows_affected == 0`, el evento ya fue procesado anteriormente: registra un log de deduplicación (`duplicate_event_ignored`), realiza `ACK` manual y **no** vuelve a debitar saldo ni a devolver cupos.

### 2.4.3 ACK manual, reintentos limitados y DLQ (`P02`, `P03`, `P05`, `P06`)
- **Cola durable y prefetch controlado (`prefetch = 10`):** Si un consumidor está apagado (`P02`), RabbitMQ retiene los mensajes en disco (`Ready`) y los entrega al reiniciar (`P03`).
- **Errores transitorios (`P05`):** Ante errores temporales (ej. pérdida breve de conexión o simulación mediante `payload.simulateTransientError = true`), el consumidor rechaza el mensaje (`NACK` con `requeue = false` hacia una cola de reintento con TTL o republicación incrementando cabecera `x-retry-count`).
- **Límite de 3 intentos y DLQ (`P06`):**
  - Si `x-retry-count < 3`, se reintenta tras un backoff corto (ej. `2000 ms`).
  - Si `x-retry-count >= 3`, o si el error es permanente (JSON malformado, esquema inválido o `payload.simulatePermanentError = true`), el mensaje se envía a la DLQ dedicada (`*.dlq`) y se confirma (`ACK`) en la cola principal para **no bloquear** mensajes posteriores ni generar bucles infinitos.

### 2.4.4 Degradación controlada ante caída de Go gRPC (`P09`, `P10`)
- **Deadline estricto:** `rides-service` configura `withDeadlineAfter(2000, TimeUnit.MILLISECONDS)` en cada invocación gRPC hacia `route-matcher-service:9090`.
- **Resilience4j (ampliación voluntaria):** Un `CircuitBreaker` (`routeMatcherGrpc`) evita saturar hilos si Go permanece caído en ráfagas continuas.
- **Efecto de negocio ante fallo (`P10`):** Si Go responde `DEADLINE_EXCEEDED`, `UNAVAILABLE` o el Circuit Breaker está en estado `OPEN`:
  1. `rides-service` **no** llama a Python ni descuenta `available_seats`.
  2. Actualiza `ride_requests.status = FAILED_VALIDATION`.
  3. Responde al cliente `HTTP 503 Service Unavailable` con el `correlationId` y mensaje explícito (nunca devuelve éxito falso).
