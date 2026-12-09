# Evidencias Experimentales `P13` y `P15` · Concurrencia y fallo en paralelo

**Ticket:** `CBK-28` (`EP-07`), sobre CBK-25 (PR #58), CBK-26 (PR #59) y CBK-27 (PR #56)
**Script reproducible:** [scripts/verify-p13-p15.sh](../../scripts/verify-p13-p15.sh)
**Ejecución verificada:** `2026-12-09` (UTC 23:54–23:55, según `created_at`) sobre el stack completo con `--profile app`, vía `api-gateway` (`:8080`) y `carbook-web` (`:3000`). Resultado: **10/10 PASS**.

---

## Cómo reproducir

```bash
docker compose --env-file .env.example --profile app up -d --build
./scripts/verify-p13-p15.sh
```

Precondición de entorno local que el script establece: saldo semilla de `student-ana` (500 centavos) vía SQL, porque las corridas previas agotan la billetera de la base persistente. El script deja `contributions-service` arriba al terminar (`trap` de limpieza).

---

## `P13` · Concurrencia sobre recurso limitado (≥3 simultáneas)

Ruta creada en vivo con `available_seats = 2` (`02964e95-b4cc-477f-b62e-de55d406f3c7`) y **6 solicitudes simultáneas** (`POST /api/v1/ride-requests` en paralelo vía gateway):

```text
respuestas: 202=2 409=4 (409 409 202 409 202 409)
```

- Las dos aceptadas: `requestId = bbe2b75b-…` (`correlationId = 8694a301-…`) y `requestId = 0a735ff8-…` (`correlationId = 9da8e5ae-…`), ambas `202 SEAT_RESERVED` → `CONFIRMED`.
- **Sin sobreventa:** `available_seats` final = **0** (nunca negativo) y en DB exactamente 2 `CONFIRMED` + 4 `FAILED_VALIDATION` para esa ruta:

```sql
SELECT status, count(*) FROM rides_schema.ride_requests
WHERE route_id = '02964e95-b4cc-477f-b62e-de55d406f3c7' GROUP BY status ORDER BY status;
-- CONFIRMED|2
-- FAILED_VALIDATION|4
```

- **Cero débitos duplicados:** `student-ana` pasó de 500 → 300 centavos (exactamente 2 × $1.00, uno por cada confirmada; los `409` no debitan).
- La misma garantía está cubierta en unitario por `RideRequestConcurrencyIntegrationTest` (CBK-25, PR #58): 6 hilos/2 cupos y 4 hilos/1 cupo sobre HTTP real, estable en 3 corridas.

---

## `P15` · Indisponibilidad de servicio durante operaciones simultáneas

Ruta nueva con 3 cupos (`66a9e7a2-82b5-4e04-b9e6-3cdfae8a8261`); se detuvo `contributions-service` y se lanzaron **3 solicitudes simultáneas** observando ambas interfaces:

- **Panel de monitoreo** (`GET /api/v1/monitoring/overview` vía gateway, y captura del Panel en `#/sistema` → `/tmp/opencode/cbk28-p15-panel-down.png`): `contributions-service = DOWN` durante el corte (resto `UP`), con `queuesReady = 1` y `dlqMessages = 1` reportados por RabbitMQ Management.
- **Respuestas durante el corte:** `503 503 503` — la cotización REST falla y el circuit breaker de Resilience4j abre; **ningún `202` ni éxito prematuro**. En DB, las 3 solicitudes del corte quedaron `FAILED_VALIDATION` (sin consumir cupo).
- **Tras restablecer** `contributions-service`: el overview vuelve a `UP`, pero el breaker de `rides-service` permanece abierto unos segundos — el script reintenta el POST (cada intento es un `503` registrado, sin éxito falso) hasta obtener `202`.
- **Convergencia:** la solicitud `799c0b93-…` (`correlationId = 2156acf8-…`) llegó a **`CONFIRMED`** (`distanceMeters = 0.0`, `quotedAmountCents = 100`), con la secuencia en la línea de tiempo de auditoría `SeatReserved` (`11b2e177-…`) → `ContributionApproved` (`7a8855e9-…`) → `RideConfirmed` (`32e9f7d2-…`).

---

## Resultado de la corrida (salida del script)

```text
[PASS] P13 · gateway responde
[PASS] P13 · exactamente 2x202 y 4x409 202=2 409=4
[PASS] P13 · available_seats >= 0 (queda en 0) seats=0
[PASS] P13 · reservas exitosas <= cupos (sin sobreventa) exitosas=2
[PASS] P13 · cero debitos duplicados (delta = 2 x $1.00) 500 -> 300
[PASS] P15 · Panel/overview: contributions-service DOWN status=DOWN queuesReady=1 dlq=1
[PASS] P15 · sin exito prematuro ni 202 durante el corte 503 503 503
[PASS] P15 · al menos un 503 (quote REST caida)
[PASS] P15 · Panel/overview: contributions-service UP tras reinicio status=UP
[PASS] P15 · convergencia tras reinicio: nueva solicitud CONFIRMED post=202 final=CONFIRMED req=799c0b93-…
=== Resumen: PASS=10 FAIL=0 ===
```
