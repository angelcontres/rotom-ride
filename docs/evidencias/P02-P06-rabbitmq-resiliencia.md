# Evidencias Experimentales `P02`–`P06` · RabbitMQ, Recuperación, Idempotencia, Reintentos y DLQ

**Ticket:** `CBK-22` (`EP-06`)  
**Script reproducible:** [scripts/verify-p02-p06.sh](../../scripts/verify-p02-p06.sh)  
**Colección Postman:** [carbook-postman-collection.json](./carbook-postman-collection.json)  
**Ejecución verificada:** `2026-12-08T15:50:50Z` – `2026-12-08T15:51:10Z` sobre entorno Docker Compose integrado (`postgres`, `rabbitmq`, `rabbitmq-topology`, `eureka-server`, `rides-service`, `contributions-service`, `route-matcher-service`, `api-gateway`).

---

## Cómo reproducir

```bash
docker compose --env-file .env.example --profile app up -d --build
./scripts/verify-p02-p06.sh
```

Ruta base creada para la corrida (`POST /api/v1/routes`):
- `id`: `db3d87bb-81a3-4472-99c0-8a08c3f6bca2`, `totalSeats`: `5`, `contributionCents`: `100`.
- Saldo inicial restablecido para `student-ana`: `500` centavos (`$5.00`).

---

## `P02` · Consumidor fuera de servicio (`contributions-service` detenido)

1. **Se detiene `contributions-service`:** `docker compose --env-file .env.example --profile app stop contributions-service`.
2. **Se publica evento `SeatReserved` (`eventId = 7278dbcf-e7ed-495b-8b4c-e0c25fda0ee1`)** en `carpool.events` (`ride.seat.reserved`).
3. **Consulta RabbitMQ Management API (`GET /api/queues/%2F/contributions.seat-reserved.q`):**
```json
{"name": "contributions.seat-reserved.q", "messages": 1, "messages_ready": 1, "consumers": 0}
```

---

## `P03` · Recuperación y consistencia eventual tras reiniciar `contributions-service`

1. **Se reinicia `contributions-service`:** `docker compose --env-file .env.example --profile app start contributions-service`.
2. **Registro en `contributions_schema.processed_events`:**
```text
               event_id               |  event_type  |         processed_at          
--------------------------------------+--------------+-------------------------------
 7278dbcf-e7ed-495b-8b4c-e0c25fda0ee1 | SeatReserved | 2026-12-08 15:50:54.100559+00
```
3. **Débito único en `contributions_schema.student_wallets`:** `student-ana` pasa de `500` → **`400`** centavos.

---

## `P04` · Entrega duplicada (mismo `eventId` sin doble débito)

1. **Se reenvía exactamente el mismo evento `SeatReserved`** (`eventId = 7278dbcf-e7ed-495b-8b4c-e0c25fda0ee1`) a `carpool.events` (`ride.seat.reserved`).
2. **Verificación en PostgreSQL (`contributions_schema`):**
   - `student_wallets` (`student-ana`): se mantiene en **`400`** centavos (sin doble débito).
   - `contributions` (`WHERE correlation_id = ...`): **`1`** fila registrada (`contributions_count = 1`).

---

## `P05` · Error transitorio durante el consumo (reintentos limitados vía `retry.q` y recuperación)

1. **`POST /api/v1/ride-requests`** con `"simulateTransientError": true` → **`HTTP 202 Accepted`**:
   `requestId = d10a3dc4-f6cf-489f-8be9-ada787da1ca1`, `correlationId = 6a434331-77e9-4741-87e0-4006b2fa43a8`, `status = SEAT_RESERVED`.
2. **Logs de reintento en `contributions-service` (`contributions.seat-reserved.retry.q`, TTL `2000 ms`):**
```text
Reintento 1 programado en contributions.seat-reserved.retry.q (correlationId=6a434331-77e9-4741-87e0-4006b2fa43a8)
Reintento 2 programado en contributions.seat-reserved.retry.q (correlationId=6a434331-77e9-4741-87e0-4006b2fa43a8)
```
3. **Recuperación al 3er intento (`GET /api/v1/ride-requests/d10a3dc4-f6cf-489f-8be9-ada787da1ca1`):**
   - `status = CONFIRMED` (`updatedAt = 2026-12-08T15:51:05.552366Z`).
   - Saldo `student-ana` debitado una sola vez: `400` → **`300`** centavos.

---

## `P06` · Mensaje no procesable enrutado a DLQ sin bloquear el flujo

1. **`POST /api/v1/ride-requests`** con `"simulatePermanentError": true`:
   `requestId = 79a0d4a7-bdeb-4e90-b4ff-bd9a2ef0ca41`, `correlationId = 6bc6cffa-c2ee-499e-befa-3ae61c9f0777`.
2. **Log de rechazo directo (`NACK requeue=false`) en `contributions-service`:**
```text
Mensaje no procesable en contributions.seat-reserved.q; va a DLQ: simulatePermanentError=true (fallo permanente simulado)
```
3. **Consulta RabbitMQ Management API (`GET /api/queues/%2F/contributions.seat-reserved.dlq`):**
```json
{"name": "contributions.seat-reserved.dlq", "messages": 1, "messages_ready": 1}
```
4. **Solicitud sana posterior (`requestId = 5740f7e1-6a8a-45e9-8b8a-cb86c8a1689a`):**
   Converge normalmente a **`CONFIRMED`**, demostrando que la DLQ aísla mensajes tóxicos sin bloquear la cola principal.
