---
name: react-frontend
description: Convenciones de arquitectura, consumo de API, mapas y sistema de diseño para el frontend React SPA de CARBOOK (`carbook-web`).
---

# Skill: Desarrollo Frontend React SPA (`carbook-web`)

> Adaptado a **CARBOOK**. La fuente de verdad visual es
> `docs/wireframes/WIREFRAMES.md` (`W01`–`W04`) y el prototipo autocontenido
> `docs/prototype/index.html` (de donde salen las tokens reales). Los contratos
> vienen de `docs/SAD/03-datos-y-contratos.md`. **No redefinas la estética ni
> inventes endpoints**: si algo no está en docs, señálalo.

1. **Sistema de diseño (`docs/wireframes/WIREFRAMES.md` + `docs/prototype/`):**
   - **Estética obligatoria:** cabina automotriz oscura (tarjetas KPI mate, render
     de estudio del vehículo, dock inferior) + minimalismo editorial. Prohibido
     degradados complejos, sombras difusas pesadas o plantillas genéricas.
   - **Paleta (tokens reales del prototipo; viven en `tokens.css`):**
     `--paper: #0b0c0e`, `--outer: #17191e`, `--card: #131417`,
     `--ink: #f4f1ea`, `--ink-dim: #b5bac4`, `--ink-faint: #9298a4`,
     `--bone: #ece8df` (botón hueso), `--ink-on-bone: #0b0c0e`,
     `--line / --line-ctrl` (bordes), `--accent-red: #f26b5b`,
     `--accent-green: #4ade80`, `--accent-amber: #facc15`.
   - **Tipografía:** `--f-sans: "Inter"`; `--f-mono: "IBM Plex Mono"` para
     `requestId`, `correlationId`, estados de máquina, distancias y cifras.
   - **Iconos:** usar exclusivamente `lucide-react` con trazos limpios
     (`strokeWidth={1.75}`).
   - **Cifras:** aplicar `tabular-nums` en distancias (`m`), cupos (`x / y`),
     aportes (`$`) y contadores de la máquina de estados.
   - **Contraste:** respetar los ratios del prototipo (texto dim ~4.5:1, control
     >= 3:1); no bajar `--ink-dim`/`--line-ctrl` por estética.

2. **Mapas (Leaflet + OpenStreetMap sin API key):**
   - **No usar CARTO** (`basemaps.cartocdn.com/dark_all`): desde 2026 responde
     `HTTP 200` con una imagen placeholder con la marca de agua
     «API KEY REQUIRED» — el mapa se ve gris aunque la red parezca sana
     (verificado 2026-12-08; una tesela real pesa ~33 KB, el placeholder ~2,5 KB).
   - Base: `https://tile.openstreetmap.org/{z}/{x}/{y}.png` (sin API key,
     atribución «© OpenStreetMap contributors» obligatoria); `maxZoom: 19`.
     La estética oscura se conserva con un filtro CSS solo sobre el tile
     pane (`.leaflet-tile-pane { filter: invert(90%) hue-rotate(180deg) … }`
     en `CarbookMap.module.css`); marcadores/polilíneas/popups no se afectan.
   - `docs/prototype/index.html`, `docs/wireframes/WIREFRAMES.md` y
     `ADR-007` aún dicen «CartoDB Dark»: contradicción conocida y aceptada a
     favor de este apartado por el problema de la API key; no reintroducirla.
   - `W02`: clic en el mapa fija el punto de bajada; colorear polilíneas dentro del
     radio de desvío y ordenar por cercanía.
   - `W03`: `Origen → waypoints → Destino`, trazado en vivo, cupos,
     `max_detour_meters` y aporte simbólico.
   - Encapsular Leaflet en un componente (`shared/components/CarbookMap`) para no
     mezclar lógica de mapa con las páginas.

3. **Comunicación con API y contratos:**
   - Todas las peticiones salen por el **`api-gateway` (`:8080`)**, no directo a
     los servicios. Rutas base `/api/v1/...` según `docs/SAD/03`.
   - Centralizar HTTP en `shared/api/httpClient.ts` (wrapper de `fetch`/Axios),
     inyectando `Accept: application/json`.
   - Propagar `correlationId` en cabecera cuando el endpoint lo soporte; mostrarlo
     en la pantalla `W04` (Sistema).
   - Interceptar `422` (errores de validación de formulario: pintar por campo,
     gobernado por `.agents/skills/data-validation/SKILL.md`), `409`
     (sin cupos / conflicto), `503` (dependencia caída vía gRPC/REST) y errores
     de red.
   - La pantalla `W04` consume **SSE** (`text/event-stream`) del
     `audit-stream-service` a través del Gateway; al reconectar, reconciliar con
     `GET /api/v1/audit/sagas/{correlationId}` (ver `ADR-002`).
   - La máquina de estados de la Saga (`PENDING_VALIDATION` → `SEAT_RESERVED` →
     `CONFIRMED` / `CANCELLED_COMPENSATED` / `FAILED_VALIDATION`) se pinta tal cual
     `docs/SAD/02`; no inventes estados.

4. **Wireframes a implementar (fielmente):**
   - `W01` Cabina (pasajero) · `W02` Rutas en mapa · `W03` Publicar (conductor) ·
     `W04` Sistema/Diagnóstico (`requestId`, `correlationId`, estado Go gRPC,
     RabbitMQ y `outbox_events`).

## Arquitectura de Carpetas (Feature-Based · Obligatorio)

- **Prohibido** componentes gigantes (> 200 líneas) o lógica HTTP dentro de
  archivos `.tsx`.
- Estructura estricta en `frontend/src/`:
  - `app/`: `router.tsx`, `providers/` (estado global mínimo; sin librería de
    estado salvo justificación en un ADR nuevo).
  - `shared/api/httpClient.ts`: única instancia con interceptores de errores
    (`422`/`409`/`503`/red) y propagación de `correlationId`.
  - `shared/components/`: transversales del sistema de diseño (`AppShell`,
    `KpiCard`, `StatusStepper`, `CapacityBar`, `CarbookMap`).
  - `shared/utils/formatters.ts`: funciones puras para moneda (`$`), distancia
    (`m`), cupos y fechas/horas.
  - `features/<modulo>/`: `cabin`, `routes`, `publish`, `system` — cada uno con
    `pages/`, `components/`, `services/` y `types/`.
- **Regla de importación:** las features pueden importar desde `shared/`, pero
  **nunca** entre sí.

## Verificación antes de finalizar

- Ejecutar el formateo y lint del proyecto (no inventar comandos si no existen
  todavía; verificar en `package.json`).
- Toda pantalla debe ser navegable por teclado y tener `aria-label` en los mapas
  (el prototipo ya los usa) y en los controles de KPI.
