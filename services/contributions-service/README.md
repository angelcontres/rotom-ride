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

## Docker

Desde la raíz del repo (servicio con perfil `app`):

```bash
docker compose --env-file .env.example --profile app up --build contributions-service
```
