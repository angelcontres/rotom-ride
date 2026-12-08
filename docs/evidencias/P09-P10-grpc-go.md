# Evidencias Experimentales `P09` y `P10` · Java ↔ Go (gRPC)

**Ticket:** `CBK-23` (`EP-06`)  
**Contrato:** [proto/route_matcher.proto](../../proto/route_matcher.proto)  
**Scripts reproducibles:** [scripts/verify-p09-p10.ps1](../../scripts/verify-p09-p10.ps1) · [scripts/verify-p09-p10.sh](../../scripts/verify-p09-p10.sh)  
**Ejecución verificada:** `2026-12-08T05:14:42Z` – `2026-12-08T05:15:00Z` sobre entorno Docker Compose integrado (`eureka-server`, `postgres`, `rabbitmq`, `rabbitmq-topology`, `rides-service`, `contributions-service`, `route-matcher-service`, `api-gateway`).

---

## Cómo reproducir

```powershell
docker compose --env-file .env.example --profile app up -d --build
powershell -ExecutionPolicy Bypass -File .\scripts\verify-p09-p10.ps1
```

*(En Linux/macOS: `./scripts/verify-p09-p10.sh`)*.

---

## `P09` · Invocación Java → Go mediante gRPC (`.proto`)

### 1. Verificación directa con `grpcurl`

- **Caso dentro de rango (`-0.1815, -78.484863`, desvío máx `500 m`):**
```json
{
  "isWithinRange": true,
  "distanceMeters": 94.18210286793976,
  "evaluationId": "30a902ce-43ae-42fc-a9f7-7d9b4b29ae6b",
  "reason": "Punto de bajada a 94.2 m (dentro del desvío máximo de 500.0 m)"
}
```

- **Caso fuera de rango (`-0.230653, -78.484863`, desvío máx `500 m`):**
```json
{
  "distanceMeters": 5559.746332227935,
  "evaluationId": "db7935ca-0dec-49e1-8792-fb43497e2c88",
  "reason": "Punto de bajada a 5559.7 m (supera el desvío máximo de 500.0 m)"
}
```

### 2. Flujo real Java (`rides-service`) → Go (`route-matcher-service`) vía Gateway (`:8080`)

- **Ruta creada (`POST /api/v1/routes`):** `3fa54f30-a0b8-4cee-875b-dea6fe3395be` (`availableSeats = 3`, `maxDetourMeters = 500`).
- **Solicitud dentro de rango (`student-ana`):**
  - `POST /api/v1/ride-requests` → **`HTTP 202 Accepted`**:
    `requestId = 024817f0-2525-45f9-970b-8a51d8fd7a6e`, `correlationId = aced89b7-39c8-433e-888a-5e205503df97`, `status = SEAT_RESERVED`, `distanceMeters = 94.18210286793976`, `quotedAmountCents = 100`.
  - Consulta posterior (`GET /api/v1/ride-requests/024817f0-2525-45f9-970b-8a51d8fd7a6e`) → **`CONFIRMED`**.
- **Solicitud fuera de rango (`student-ana`, `-0.230653, -78.484863`):**
  - `POST /api/v1/ride-requests` → **`HTTP 422 Unprocessable Entity`**:
    `{"distanceMeters":5559.746332227935,"message":"Dropoff location exceeds max detour of 500m"}` (no descuenta cupos).

### 3. Persistencia verificada en PostgreSQL (`geo_schema`)

```sql
SELECT id, correlation_id, route_id, round(distance_meters::numeric, 2) AS distance_m, is_within_range
FROM geo_schema.proximity_evaluations ORDER BY evaluated_at DESC LIMIT 2;
```
```text
                  id                  |            correlation_id            |               route_id               | distance_m | is_within_range
--------------------------------------+--------------------------------------+--------------------------------------+------------+-----------------
 32736b8d-f91f-477c-aac8-2264c3ede230 | 9e180e14-e764-4160-85cd-d81fac96083c | 3fa54f30-a0b8-4cee-875b-dea6fe3395be |    5559.75 | f
 7ef29c04-513e-4b22-8bf4-b657aeae0a75 | aced89b7-39c8-433e-888a-5e205503df97 | 3fa54f30-a0b8-4cee-875b-dea6fe3395be |      94.18 | t
```

```sql
SELECT request_id, correlation_id, passenger_id, status
FROM geo_schema.confirmed_dropoffs ORDER BY updated_at DESC LIMIT 1;
```
```text
              request_id              |            correlation_id            | passenger_id |  status
--------------------------------------+--------------------------------------+--------------+-----------
 024817f0-2525-45f9-970b-8a51d8fd7a6e | aced89b7-39c8-433e-888a-5e205503df97 | student-ana  | CONFIRMED
```

---

## `P10` · Fallo de `route-matcher-service` (Go) y recuperación

1. **Cupos antes de detener Go:** `availableSeats = 2`.
2. **Se detiene `route-matcher-service`:** `docker compose --env-file .env.example --profile app stop route-matcher-service`.
3. **Solicitud durante la caída (`POST /api/v1/ride-requests`):**
   - Respuesta controlada → **`HTTP 503 Service Unavailable`**:
     `{"service":"route-matcher-service","message":"route-matcher-service unavailable or deadline exceeded (DEADLINE_EXCEEDED)"}`
   - Cupos tras el fallo `503`: **`2` (intacto)**.
   - Estado persistido en `rides_schema.ride_requests`:
```text
                  id                  |            correlation_id            |      status       |                               failure_reason
--------------------------------------+--------------------------------------+-------------------+----------------------------------------------------------------------------
 9aa586ac-2b68-492a-a64e-f703854b3699 | e4b83bc5-9fb3-4eac-901f-3e0e61581315 | FAILED_VALIDATION | route-matcher-service unavailable or deadline exceeded (DEADLINE_EXCEEDED)
 f32cdc8f-16aa-429a-9650-dfd1aa9fa331 | 9e180e14-e764-4160-85cd-d81fac96083c | FAILED_VALIDATION | Dropoff location outside max detour range
 024817f0-2525-45f9-970b-8a51d8fd7a6e | aced89b7-39c8-433e-888a-5e205503df97 | CONFIRMED         |
```
4. **Reinicio y recuperación (`docker compose ... start route-matcher-service`):**
   - Nueva solicitud `POST /api/v1/ride-requests` → **`HTTP 202 Accepted`**:
     `requestId = 0d845f92-cc59-4a79-9012-be492a0a86c9`, `correlationId = c9a430b8-2db3-438a-958f-8a0721ced4c0`, `status = SEAT_RESERVED`.
   - Consulta de estado final → **`CONFIRMED`** y evento `RideConfirmed` consumido por Go (`geo.ride-lifecycle.q`).

---

## Extracto de logs estructurados (`route-matcher-service`)

```json
{"action":"PROXIMITY_EVALUATED","correlationId":"aced89b7-39c8-433e-888a-5e205503df97","level":"INFO","message":"Punto de bajada a 94.2 m (dentro del desvío máximo de 500.0 m)","service":"route-matcher-service","timestamp":"2026-12-08T05:14:45.438822588Z"}
{"action":"PROXIMITY_EVALUATED","correlationId":"9e180e14-e764-4160-85cd-d81fac96083c","level":"INFO","message":"Punto de bajada a 5559.7 m (supera el desvío máximo de 500.0 m)","service":"route-matcher-service","timestamp":"2026-12-08T05:14:46.77830453Z"}
{"action":"DROPOFF_STATUS_PERSISTED","correlationId":"aced89b7-39c8-433e-888a-5e205503df97","eventId":"3f9e8ee9-b37f-4b0a-b42f-09d453116ffe","level":"INFO","message":"CONFIRMED","service":"route-matcher-service","timestamp":"2026-12-08T05:14:47.553990289Z"}
{"action":"PROXIMITY_EVALUATED","correlationId":"c9a430b8-2db3-438a-958f-8a0721ced4c0","level":"INFO","message":"Punto de bajada a 94.2 m (dentro del desvío máximo de 500.0 m)","service":"route-matcher-service","timestamp":"2026-12-08T05:14:59.475416693Z"}
{"action":"DROPOFF_STATUS_PERSISTED","correlationId":"c9a430b8-2db3-438a-958f-8a0721ced4c0","eventId":"8f524252-73bc-40f2-965a-ba9aacbd37f3","level":"INFO","message":"CONFIRMED","service":"route-matcher-service","timestamp":"2026-12-08T05:15:00.636548995Z"}
```
