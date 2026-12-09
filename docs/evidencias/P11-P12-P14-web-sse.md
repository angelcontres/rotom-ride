# Evidencias Experimentales `P11`, `P12` y `P14` · Web E2E + SSE resiliente

**Ticket:** `CBK-29` (`EP-07`) sobre la base de `CBK-20` (PR #49) y `CBK-27` (PR #56)
**Script reproducible:** [scripts/verify-p11-p12-p14.py](../../scripts/verify-p11-p12-p14.py) (API + navegador real con Playwright/Firefox + PostgreSQL)
**Ejecución verificada:** `2026-12-09` (UTC 23:20–23:21, según marcas de `ride_requests`) sobre el stack completo con `--profile app` (`eureka-server`, `postgres`, `rabbitmq`, `rabbitmq-topology`, `rides-service`, `contributions-service`, `route-matcher-service`, `audit-stream-service`, `api-gateway`, `carbook-web`), todo vía `api-gateway` (`:8080`) y `carbook-web` (`:3000`). Resultado: **17/17 PASS**, sin errores JS de página.

---

## Cómo reproducir

```bash
docker compose --env-file .env.example --profile app up -d --build
pip install playwright && playwright install firefox
python3 scripts/verify-p11-p12-p14.py
# SKIP_DOCKER_P14=1 python3 scripts/verify-p11-p12-p14.py   # omite el corte de contenedor en P14
```

Precondiciones de entorno local que el propio script establece y documenta: saldo semilla de `student-ana` (500 centavos) vía SQL local, porque corridas previas agotan la billetera de la base persistente; y saldo 0 de `student-luis` solo durante el caso compensado de P12 (se restaura a 500 al terminar).

---

## `P11` · Portal → PostgreSQL → recuperación tras recargar

Proceso iniciado **desde la Cabina** (`#/cabina` → «Pedir cupo» sobre la ruta creada vía `POST /api/v1/routes`), con toast de confirmación en la UI:

- `requestId = 953ac867-438f-45aa-b6f8-5a039ef7d9fc`, `correlationId = ec4bf625-ffa9-4d39-a31d-a2482fe25e9f`, estado final **`CONFIRMED`**.
- **Efecto en `rides_schema.ride_requests`:**

```sql
SELECT status, round(distance_meters::numeric,2), quoted_amount_cents
FROM rides_schema.ride_requests
WHERE id = '953ac867-438f-45aa-b6f8-5a039ef7d9fc';
-- CONFIRMED|0.00|100
```

- **Efecto en `contributions_schema.student_wallets`:** débito real de la cotización: `student-ana` 500 → 400 centavos tras P11 (200 al cerrar la corrida, tras P12 y P14).
- **Efecto en `geo_schema.proximity_evaluations`:** fila con `correlation_id = ec4bf625-…`, `distance_m = 0.00`, `is_within_range = t` (evaluación Go).
- **Recuperación tras recargar:** `page.reload()` en el navegador y el panel «Tu historial persistido» sigue mostrando la solicitud `953ac867…` en `CONFIRMED`, recuperada desde `GET /api/v1/ride-requests` (sin depender de la memoria de la SPA).

Línea de tiempo de auditoría de la saga (`GET /api/v1/audit/sagas/ec4bf625-…`):

| Hora UTC | Evento | eventId |
| :--- | :--- | :--- |
| 23:20:12.297 | `SeatReserved` | `3af9c77f-80a2-453b-b401-d7c6f6efb608` |
| 23:20:12.305 | `ContributionApproved` | `d00c57a2-a61b-56a0-b66c-1143d3982ead` |
| 23:20:13.310 | `RideConfirmed` | `ce2d5300-dbe9-401b-9aea-13452fcd9abe` |

---

## `P12` · Transiciones automáticas por SSE sin recargar

Con el stream conectado desde `#/sistema` («SSE en vivo» vía gateway) y **sin recargar la página**, se dispararon dos sagas reales y el feed mostró sus transiciones:

- **Confirmada** (`correlationId = 3cca0044-383e-42f7-bdfb-426b8415ee35`): `SeatReserved` → `ContributionApproved` → **`RideConfirmed`** visible en el feed.
- **Compensada** (`correlationId = 29ea9d85-7b73-4f96-af00-ac06f81640fd`, `student-luis` sin saldo → Python publica `REJECTED`): `SeatReserved` → `ContributionRejected` → **`RideCancelled`** visible en el feed; en DB la solicitud quedó `CANCELLED_COMPENSATED` y el cupo se liberó.

> Nota de semántica verificada en la corrida: `simulatePermanentError=true` **no** compensa — el consumidor de Python publica el rechazo a DLQ sin resultado y la saga queda en `SEAT_RESERVED`. La compensación (`CANCELLED_COMPENSATED`) ocurre cuando el resultado publicado es `REJECTED` (p. ej. saldo insuficiente), que es el camino ejercido aquí.

---

## `P14` · Corte de conexión, avance del backend y resincronización

1. Con el SSE abierto en el navegador se detuvo el contenedor `audit-stream-service` (`docker compose stop`): la UI pasó a **«reconectando»** con backoff (sin recargar).
2. Durante el corte se inició una saga nueva (`correlationId = fd5275d3-deca-4166-a926-94559bcf9b97`, creada en DB a las 23:20:28Z) que el backend llevó a **`CONFIRMED`** pese a la caída del stream (los eventos quedaron encolados en `audit.all-events.q`).
3. Al restablecer el servicio (`docker compose up -d`), la UI volvió a **«SSE en vivo»** y el feed se resincronizó (segundo `RideConfirmed` recibido); la línea de tiempo REST muestra la saga del corte persistida tras la recuperación:

| Hora UTC | Evento | eventId |
| :--- | :--- | :--- |
| 23:20:30.763 | `SeatReserved` | `06cf42b9-6523-4007-b50f-52089f28665a` |
| 23:20:30.769 | `ContributionApproved` | `1023265c-1b38-530c-b42c-c495bab0e9b1` |
| 23:20:30.772 | `RideConfirmed` | `d0bff34a-a6c7-4609-888a-c587aba70e0a` |

4. **Replay por `Last-Event-ID`:** desde el primer evento de la saga confirmada de P12, reconectar con la cabecera reproduce los eventos posteriores persistidos (verificado también por API con `curl -H "Last-Event-ID: …"`): `ContributionApproved`, `RideConfirmed`, …

Al cerrar la corrida, `GET /api/v1/monitoring/overview` reportaba los 5 servicios en `UP` (rides 3 ms, contributions 1 ms, route-matcher 0 ms, rabbitmq 2 ms, audit-stream 0 ms).

---

## Resultado de la corrida (salida del script)

```text
[PASS] P11 · overview responde via gateway
[PASS] P11 · solicitud CONFIRMED desde la Cabina
[PASS] P11 · requestId/correlationId en historial persistido
[PASS] P11 · efecto en rides_schema.ride_requests ['CONFIRMED|0.00|100']
[PASS] P11 · efecto en contributions_schema (debito $1.00) 500 -> 400
[PASS] P11 · efecto en geo_schema.proximity_evaluations ['t']
[PASS] P11 · estado recuperado tras recargar (historial CONFIRMED visible) req=953ac867…
[PASS] P12 · SSE abierto via gateway
[PASS] P12 · terminal compensada en backend (via API) CANCELLED_COMPENSATED
[PASS] P12 · SSE: SEAT_RESERVED -> CONFIRMED en vivo
[PASS] P12 · SSE: CANCELLED_COMPENSATED en vivo
[PASS] P14 · frontend detecta la caida (estado reconectando)
[PASS] P14 · la Saga avanzo en backend durante el corte
[PASS] P14 · reconexion SSE tras restablecer
[PASS] P14 · feed resincronizado con el evento del corte RideConfirmed x2
[PASS] P14 · replay Last-Event-ID reproduce eventos posteriores
[PASS] P12/P14 · sin errores JS de pagina []
=== Resumen: 17/17 PASS ===
```

El script guarda capturas de Cabina/Sistema en `/tmp/opencode/cbk29-p11-cabina.png` y `/tmp/opencode/cbk29-p12-sistema.png` de cada corrida local.
