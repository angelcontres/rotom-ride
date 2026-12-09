# carbook-web · CARBOOK (CBK-20)

SPA **React + TypeScript + Vite** (`ADR-007`), servida por **Nginx en `:3000`**.
Consume las APIs reales vía `api-gateway` (`:8080`): Nginx hace de reverse proxy
`/api/` → `api-gateway:8080` para evitar CORS y entregar el stream SSE sin buffering.

| Vista | Pantalla | Contratos que consume |
| :--- | :--- | :--- |
| W01 | Cabina (pasajero) | `GET /api/v1/routes`, `POST /api/v1/ride-requests`, polling `GET /api/v1/ride-requests/{id}` |
| W02 | Rutas en mapa | `GET /api/v1/routes` + clic en mapa (Leaflet/OpenStreetMap, sin API key; CARTO `dark_all` exige API key — ver `CarbookMap.tsx`) |
| W03 | Publicar (conductor) | `POST /api/v1/routes` con `waypoints` |
| W04 | Sistema | SSE `GET /api/v1/audit/stream`, `GET /api/v1/ride-requests/{id}`, `GET /api/v1/audit/sagas/{correlationId}` |

Estructura feature-based según `.agents/skills/react-frontend/`:
`src/app` (router/proveedores), `src/shared` (API, componentes, estilos, utils)
y `src/features/{cabin,routes,publish,system}`. Estilos: tokens del prototipo +
CSS Modules (`.agents/skills/css-architecture/`), sin CSS monolítico.

## Comandos

```bash
# Desarrollo local (Vite en :5173 con proxy /api -> localhost:8080)
npm install
npm run dev

# Build de producción (typecheck + bundle a dist/)
npm run build

# Con Docker (recomendado para probar contra el stack completo)
docker compose --env-file .env.example --profile app --profile voluntary up -d --build carbook-web
# -> http://localhost:3000
```

Requiere el stack levantado (`--profile app --profile voluntary`): `api-gateway`
y `audit-stream-service` deben resolver por DNS de Compose. Sin el perfil
`voluntary` la pestaña Sistema no recibirá eventos SSE.
