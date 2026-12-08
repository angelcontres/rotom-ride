# Evidencias Experimentales `P01`, `P07` y `P08` · Saga, Compensación y Transactional Outbox

**Ticket:** `CBK-21` (`EP-06`)  
**Script reproducible:** [scripts/verify-p01-p07-p08.sh](../../scripts/verify-p01-p07-p08.sh)  
**Ejecución verificada:** `2026-12-08T14:44:50Z` – `2026-12-08T14:46:00Z` sobre entorno Docker Compose integrado (`eureka-server`, `postgres`, `rabbitmq`, `rabbitmq-topology`, `rides-service`, `contributions-service`, `route-matcher-service`, `api-gateway`).

---

## Cómo reproducir

```bash
docker compose --env-file .env.example --profile app up -d --build
./scripts/verify-p01-p07-p08.sh
```

Ruta base creada para la corrida (`POST /api/v1/routes`):
- `id`: `44cfb0c3-ef5e-40f9-b327-ffbc1e19e299`
- `totalSeats`: `3`, `availableSeats`: `3`, `contributionCents`: `100`, `maxDetourMeters`: `500`

---

## `P01` · Flujo distribuido exitoso (`student-ana`)

1. **`POST /api/v1/ride-requests`** → **`HTTP 202 Accepted`**:
```json
{
  "requestId": "5de4ff94-cf34-4c46-988f-71094c344bde",
  "correlationId": "a8df6e45-1637-4b7a-8d30-8bc46bfcd8d7",
  "routeId": "44cfb0c3-ef5e-40f9-b327-ffbc1e19e299",
  "passengerId": "student-ana",
  "status": "SEAT_RESERVED",
  "distanceMeters": 94.18210286793976,
  "quotedAmountCents": 100,
  "failureReason": null
}
```
2. **Estado final (`GET /api/v1/ride-requests/5de4ff94-cf34-4c46-988f-71094c344bde`):** `status = CONFIRMED`.
3. **Billetera (`GET /api/v1/wallets/student-ana`):**
```json
{
  "studentId": "student-ana",
  "displayName": "Ana",
  "balanceCents": 400,
  "updatedAt": "2026-12-08T14:44:51.632003Z"
}
```
4. **Eventos Outbox:** `SeatReserved` (`3f716b52-7e01-41ac-87ab-9ece9b6c29c3` → `SENT`) y `RideConfirmed` (`cb799f1a-6224-429a-aa4b-2b6fd6bfb75f` → `SENT`), consumido por Go (`geo_schema.confirmed_dropoffs` → `CONFIRMED`).

---

## `P07` · Saga y compensación real (`student-luis`, saldo insuficiente)

1. **`POST /api/v1/ride-requests`** (`student-luis`, saldo inicial `50` centavos < `100` centavos) → **`HTTP 202 Accepted`**:
   `requestId = 12f0dd39-a063-425f-a50a-77cea6519488`, `correlationId = 96ab228a-9ab2-4d98-8173-f755c5f1363e`, `status = SEAT_RESERVED` (`available_seats` baja temporalmente de `2` a `1`).
2. **Consumo asíncrono y compensación en Java:** Python rechaza el débito (`ContributionRejected`), Java ejecuta `available_seats + 1` (vuelve a `2`), marca `CANCELLED_COMPENSATED` y encola `RideCancelled`.
3. **Estado final (`GET /api/v1/ride-requests/12f0dd39-a063-425f-a50a-77cea6519488`):**
```json
{
  "requestId": "12f0dd39-a063-425f-a50a-77cea6519488",
  "correlationId": "96ab228a-9ab2-4d98-8173-f755c5f1363e",
  "routeId": "44cfb0c3-ef5e-40f9-b327-ffbc1e19e299",
  "passengerId": "student-luis",
  "status": "CANCELLED_COMPENSATED",
  "distanceMeters": 94.18210286793976,
  "quotedAmountCents": 100,
  "failureReason": "Saldo insuficiente en la billetera estudiantil"
}
```
4. **Confirmación en Go (`geo_schema.confirmed_dropoffs`):** parada registrada con `status = CANCELLED`.

---

## `P08` · Caída de RabbitMQ y recuperación vía Transactional Outbox

1. **Se detiene RabbitMQ:** `docker compose --env-file .env.example stop rabbitmq`.
2. **Solicitud durante la caída (`POST /api/v1/ride-requests`, `student-ana`):**
   - Respuesta **`HTTP 202 Accepted`**: `requestId = 5506c31f-993f-47d0-952a-cb5ea674fd5d`, `correlationId = 641b0aa7-d753-4bd8-ae03-06038d9bee1c`, `status = SEAT_RESERVED`.
   - **Estado inmediato en `rides_schema.outbox_events` con el broker detenido (`PENDING`):**
```text
               event_id               |            correlation_id            |  event_type  | status  | retry_count | sent_at 
--------------------------------------+--------------------------------------+--------------+---------+-------------+---------
 be07504d-3f87-4a4d-ae4a-f00ab431fb69 | 641b0aa7-d753-4bd8-ae03-06038d9bee1c | SeatReserved | PENDING |           0 | 
```
3. **Reinicio de RabbitMQ (`docker compose --env-file .env.example start rabbitmq`):**
   - El `OutboxDispatcher` despacha automáticamente `SeatReserved` (`sent_at = 2026-12-08 14:45:55.795617+00`, `status = SENT`), Python debita `student-ana` (`400` → `300`) y Java cierra la Saga en **`CONFIRMED`** publicando `RideConfirmed` (`ab73d636-0249-4200-bcc1-303ea25ed069` → `SENT`) sin duplicados.

---

## Persistencia consolidada en PostgreSQL

```sql
SELECT id, available_seats, total_seats FROM rides_schema.routes
WHERE id = '44cfb0c3-ef5e-40f9-b327-ffbc1e19e299';
```
```text
                  id                  | available_seats | total_seats 
--------------------------------------+-----------------+-------------
 44cfb0c3-ef5e-40f9-b327-ffbc1e19e299 |               1 |           3
```

```sql
SELECT id, correlation_id, passenger_id, status, failure_reason
FROM rides_schema.ride_requests
WHERE route_id = '44cfb0c3-ef5e-40f9-b327-ffbc1e19e299' ORDER BY created_at;
```
```text
                  id                  |            correlation_id            | passenger_id |        status         |                 failure_reason                 
--------------------------------------+--------------------------------------+--------------+-----------------------+------------------------------------------------
 5de4ff94-cf34-4c46-988f-71094c344bde | a8df6e45-1637-4b7a-8d30-8bc46bfcd8d7 | student-ana  | CONFIRMED             | 
 12f0dd39-a063-425f-a50a-77cea6519488 | 96ab228a-9ab2-4d98-8173-f755c5f1363e | student-luis | CANCELLED_COMPENSATED | Saldo insuficiente en la billetera estudiantil
 5506c31f-993f-47d0-952a-cb5ea674fd5d | 641b0aa7-d753-4bd8-ae03-06038d9bee1c | student-ana  | CONFIRMED             | 
```

```sql
SELECT event_id, correlation_id, event_type, status, retry_count, sent_at
FROM rides_schema.outbox_events
WHERE correlation_id IN (
  'a8df6e45-1637-4b7a-8d30-8bc46bfcd8d7',
  '96ab228a-9ab2-4d98-8173-f755c5f1363e',
  '641b0aa7-d753-4bd8-ae03-06038d9bee1c'
) ORDER BY created_at;
```
```text
               event_id               |            correlation_id            |  event_type   | status | retry_count |            sent_at            
--------------------------------------+--------------------------------------+---------------+--------+-------------+-------------------------------
 3f716b52-7e01-41ac-87ab-9ece9b6c29c3 | a8df6e45-1637-4b7a-8d30-8bc46bfcd8d7 | SeatReserved  | SENT   |           0 | 2026-12-08 14:44:51.636864+00
 cb799f1a-6224-429a-aa4b-2b6fd6bfb75f | a8df6e45-1637-4b7a-8d30-8bc46bfcd8d7 | RideConfirmed | SENT   |           0 | 2026-12-08 14:44:52.661769+00
 6c96e5a1-98e9-449e-843e-f92bb7bccc88 | 96ab228a-9ab2-4d98-8173-f755c5f1363e | SeatReserved  | SENT   |           0 | 2026-12-08 14:44:53.6823+00
 3f9e171e-5337-4fcc-b010-5d5fd155dbe8 | 96ab228a-9ab2-4d98-8173-f755c5f1363e | RideCancelled | SENT   |           2 | 2026-12-08 14:46:00.702004+00
 be07504d-3f87-4a4d-ae4a-f00ab431fb69 | 641b0aa7-d753-4bd8-ae03-06038d9bee1c | SeatReserved  | SENT   |           0 | 2026-12-08 14:45:55.795617+00
 ab73d636-0249-4200-bcc1-303ea25ed069 | 641b0aa7-d753-4bd8-ae03-06038d9bee1c | RideConfirmed | SENT   |           0 | 2026-12-08 14:45:59.68381+00
```

```sql
SELECT student_id, balance_cents FROM contributions_schema.student_wallets
WHERE student_id IN ('student-ana','student-luis') ORDER BY student_id;
```
```text
  student_id  | balance_cents 
--------------+---------------
 student-ana  |           300
 student-luis |            50
```

```sql
SELECT request_id, correlation_id, passenger_id, status FROM geo_schema.confirmed_dropoffs
WHERE route_id = '44cfb0c3-ef5e-40f9-b327-ffbc1e19e299' ORDER BY updated_at;
```
```text
              request_id              |            correlation_id            | passenger_id |  status   
--------------------------------------+--------------------------------------+--------------+-----------
 5de4ff94-cf34-4c46-988f-71094c344bde | a8df6e45-1637-4b7a-8d30-8bc46bfcd8d7 | student-ana  | CONFIRMED
 5506c31f-993f-47d0-952a-cb5ea674fd5d | 641b0aa7-d753-4bd8-ae03-06038d9bee1c | student-ana  | CONFIRMED
 12f0dd39-a063-425f-a50a-77cea6519488 | 96ab228a-9ab2-4d98-8173-f755c5f1363e | student-luis | CANCELLED
```

---

## Extracto de logs estructurados (`correlationId` / `eventId`)

```json
{"action":"PROXIMITY_EVALUATED","correlationId":"a8df6e45-1637-4b7a-8d30-8bc46bfcd8d7","level":"INFO","message":"Punto de bajada a 94.2 m (dentro del desvío máximo de 500.0 m)","service":"route-matcher-service","timestamp":"2026-12-08T14:44:51.231822048Z"}
{"action":"DROPOFF_STATUS_PERSISTED","correlationId":"a8df6e45-1637-4b7a-8d30-8bc46bfcd8d7","eventId":"cb799f1a-6224-429a-aa4b-2b6fd6bfb75f","level":"INFO","message":"CONFIRMED","service":"route-matcher-service","timestamp":"2026-12-08T14:44:52.6566618Z"}
{"action":"PROXIMITY_EVALUATED","correlationId":"96ab228a-9ab2-4d98-8173-f755c5f1363e","level":"INFO","message":"Punto de bajada a 94.2 m (dentro del desvío máximo de 500.0 m)","service":"route-matcher-service","timestamp":"2026-12-08T14:44:52.730318761Z"}
{"action":"DROPOFF_STATUS_PERSISTED","correlationId":"96ab228a-9ab2-4d98-8173-f755c5f1363e","eventId":"3f9e171e-5337-4fcc-b010-5d5fd155dbe8","level":"INFO","message":"CANCELLED","service":"route-matcher-service","timestamp":"2026-12-08T14:46:00.699974104Z"}
{"action":"PROXIMITY_EVALUATED","correlationId":"641b0aa7-d753-4bd8-ae03-06038d9bee1c","level":"INFO","message":"Punto de bajada a 94.2 m (dentro del desvío máximo de 500.0 m)","service":"route-matcher-service","timestamp":"2026-12-08T14:44:55.638167075Z"}
{"action":"DROPOFF_STATUS_PERSISTED","correlationId":"641b0aa7-d753-4bd8-ae03-06038d9bee1c","eventId":"ab73d636-0249-4200-bcc1-303ea25ed069","level":"INFO","message":"CONFIRMED","service":"route-matcher-service","timestamp":"2026-12-08T14:45:59.683842452Z"}
```
