# contributions-service · Python · FastAPI (CBK-11)

Cotización REST síncrona del aporte simbólico estudiantil y consulta de
billeteras simuladas. Es autoridad exclusiva de `contributions_schema`
(tablas `student_wallets` y `contributions`); ningún otro servicio lee
esas tablas (ADR-004).

## Endpoints (contrato SAD-03 §3.3.2)

| Método | Ruta | Respuestas |
| :--- | :--- | :--- |
| `POST` | `/api/v1/contributions/quote` | `200` cotización · `404` billetera inexistente · `422` entrada inválida |
| `GET` | `/api/v1/wallets/{studentId}` | `200` saldo · `404` billetera inexistente · `422` id inválido |
| `GET` | `/api/v1/health` | `200 {"status":"UP"}` |

Los errores `422`/`404` llevan el formato
`{"message": "...", "errors": {"<campo>": ["<motivo>"]}}`.

## Desarrollo local

```bash
uv sync
uv run uvicorn app.main:app --reload --port 8000
uv run pytest
uv run python scripts/seed.py   # billeteras semilla (idempotente)
```

Variables de entorno: `POSTGRES_HOST`, `POSTGRES_PORT`, `POSTGRES_DB`,
`CONTRIBUTIONS_DB_USER`, `CONTRIBUTIONS_DB_PASSWORD` (ver `.env.example`
de la raíz). Sin ellas se asume Postgres en `localhost:5432`.

Semilla por defecto: `student-ana` con 500 centavos y `student-luis`
con 50. Al arrancar, el servicio crea sus tablas si no existen y aplica
la semilla de forma idempotente.

## Consumidor RabbitMQ (CBK-12/13)

Al arrancar, el servicio levanta un consumidor manual-ACK sobre
`contributions.seat-reserved.q`:

- `SeatReserved` con saldo suficiente → debita y publica
  `ContributionApproved` (`contribution.approved`).
- Saldo insuficiente o billetera inexistente → publica
  `ContributionRejected` (`contribution.rejected`) con el motivo.
- Idempotencia por `eventId` (`processed_events` en la misma
  transacción): una entrega duplicada devuelve el mismo resultado
  sin volver a debitar.
- Fallo transitorio (`simulateTransientError` o error inesperado):
  republica con `x-retry-count` hasta 3 reintentos.
- Fallo permanente (mensaje inválido o `simulatePermanentError`):
  NACK sin requeue → `contributions.seat-reserved.dlq`.

Desactivar el consumidor (p. ej. en tests): `CONSUMER_ENABLED=false`.

## Docker

Desde la raíz del repo (servicio con perfil `app`):

```bash
docker compose --env-file .env.example --profile app up --build contributions-service
```
