# ADR-007 · Uso de React + TypeScript + Vite en el frontend `carbook-web`

- **Estado:** Aceptada
- **Fecha:** 2026-12-08
- **Alcance:** Ampliación voluntaria *(no sustituye el núcleo obligatorio ni las pruebas `P01`–`P10` de [INDICACIONES.md](../../INDICACIONES.md))*
- **Requisitos / Pruebas relacionadas:** `RF-A2`, `RF-C3`, `W01`–`W04`, `CBK-20` *(apoyo visual a `P01`, `P07`, `P10`)*

---

## 1. Contexto

Durante la fase inicial de diseño se validaron la experiencia de usuario y las cuatro vistas de **CARBOOK** (`W01` Cabina, `W02` Rutas en Mapa, `W03` Publicar Ruta y `W04` Sistema en Vivo) mediante el prototipo estático autocontenido [docs/prototype/index.html](../prototype/index.html) con estética cabina oscura y mapas `Leaflet` (`CartoDB Dark`).

Al evolucionar ese prototipo hacia la aplicación real `carbook-web` conectada al `api-gateway` (`:8080`), aparecen requisitos técnicos que superan un archivo HTML/JS vanilla monolítico:

1. **Sincronización de estado asíncrono de la Saga:** tras enviar `POST /api/v1/ride-requests` (`202 Accepted`), la interfaz debe hacer *polling* controlado sobre `GET /api/v1/ride-requests/{requestId}` y reflejar transiciones (`SEAT_RESERVED` → `CONFIRMED` o `CANCELLED_COMPENSATED`) junto al recálculo de cupos en rutas.
2. **Consumo en vivo por Server-Sent Events (SSE):** la vista `Sistema` se suscribe a `GET /api/v1/audit/stream` (expuesto por `audit-stream-service` vía `api-gateway`) para mostrar la línea de tiempo distribuida de RabbitMQ sin recargar la página, manejando reconexión y fallback al historial REST (`GET /api/v1/audit/sagas/{correlationId}`).
3. **Interoperabilidad tipada con contratos del backend:** cada vista consume DTOs estrictos definidos en [docs/SAD/03-datos-y-contratos.md](../SAD/03-datos-y-contratos.md) (incluyendo `waypoints` con `name`/`lat`/`lng`) y debe presentar de forma clara respuestas `422 Unprocessable Entity`, `409 Conflict` y `503 Service Unavailable` (fallo gRPC de Go en `P10`).
4. **Mantenibilidad sin acoplamiento CORS ni runtime Node en contenedor final:** el frontend debe ejecutarse reproduciblemente con Docker Compose en el puerto `:3000` resolviendo `api-gateway` por DNS interno de Compose.

---

## 2. Decisión

Implementar el frontend `carbook-web` (`CBK-20`, bajo `services/carbook-web/`) como una **Single Page Application (SPA)** con **React + TypeScript + Vite**, empaquetada mediante un `Dockerfile` multi-stage:

1. **Etapa de compilación (`node:20-alpine`):** instala dependencias y genera el bundle estático optimizado (`npm run build` → `dist/`).
2. **Etapa de ejecución (`nginx:alpine`, puerto `3000:80`):**
   - Sirve los artefactos estáticos de React con fallback SPA (`try_files $uri /index.html`).
   - Actúa como *reverse proxy* para `/api/` hacia `http://api-gateway:8080`, eliminando problemas de CORS en el navegador y ocultando la topología interna.
   - Configura `proxy_buffering off`, `proxy_read_timeout 3600s` y cabeceras HTTP/1.1 sin buffering en `/api/v1/audit/stream` para garantizar la entrega instantánea de eventos **SSE**.
3. **Ecosistema visual y estado:**
   - **TypeScript estricto** con interfaces alineadas a los contratos REST (`RouteResponse`, `RideRequestResponse`, `WalletResponse`, `AuditEvent`).
   - **Hooks dedicados** para *polling* de la Saga (con cancelación al llegar a estado terminal) y suscripción `EventSource` al stream SSE.
   - **Leaflet (`CartoDB Dark`)** integrado como componente React para selección y visualización de paraderos en `W02` y `W03`.
   - Se conserva [docs/prototype/index.html](../prototype/index.html) como referencia visual histórica y demostración offline sin backend.

---

## 3. Alternativas evaluadas

| Alternativa | Ventajas | Desventajas | Motivo de descarte / elección |
| :--- | :--- | :--- | :--- |
| **React + TypeScript + Vite + Nginx (Elegida)** | Modularidad por vistas (`W01`–`W04`), tipado estático de contratos JSON, hooks limpios para Saga/SSE, builds rápidos con Vite y contenedor final liviano solo con Nginx. | Introduce paso de compilación Node/Vite en el build de Docker y `package.json`. | **Elegida:** mejor equilibrio entre calidad de ingeniería, manejo de estado en tiempo real y cero runtime Node en ejecución. |
| **HTML/JS Vanilla sobre `docs/prototype/index.html`** | Sin paso de compilación ni dependencias npm adicionales. | Manipulación manual del DOM propensa a inconsistencias entre *polling*, mapa Leaflet y stream SSE; sin verificación de tipos frente al backend Java/Python/Rust. | **Descartada:** difícil de escalar y depurar al conectar los 4 flujos reales contra `api-gateway`. |
| **Next.js / SSR con servidor Node en runtime** | Renderizado en servidor y enrutamiento integrado. | Exige mantener un proceso Node corriendo en Compose, mayor consumo de memoria y complejidad innecesaria cuando toda la autoridad de negocio está en Java/Python/Go/Rust. | **Descartada:** sobreingeniería para una interfaz administrativa/demostrativa voluntaria. |

---

## 4. Consecuencias y compromisos

- **(+) Positivas:**
  - Separación clara de componentes por vista (`Cabina`, `RutasMapa`, `PublicarRuta`, `SistemaSSE`) alineada con [WIREFRAMES.md](../wireframes/WIREFRAMES.md).
  - Contratos DTO validados en tiempo de compilación (`tsc`), reduciendo errores de integración como campos faltantes en `waypoints` o códigos de error HTTP.
  - Reverse proxy en Nginx mantiene el **punto único HTTP** en `api-gateway` (`http://api-gateway:8080`) por DNS interno de Compose (`RNF-07`).
  - El contenedor de producción (`nginx:alpine`) no arrastra `node_modules` ni herramientas de build.
- **(-) Compromisos / Riesgos:**
  - `carbook-web` depende del perfil `--profile voluntary` (además del `api-gateway` y opcionalmente `audit-stream-service` para la pestaña `Sistema`), y su build inicial requiere descarga de paquetes npm.
  - Es una ampliación voluntaria: **no aporta puntaje directo** frente a los requisitos obligatorios de [INDICACIONES.md](../../INDICACIONES.md).
- **Mitigación:**
  - Mantener `carbook-web` aislado en `--profile voluntary` dentro de `docker-compose.yml` para que el núcleo obligatorio (`--profile app`) arranque sin depender de Node/Nginx.
  - Conservar cobertura funcional completa de todas las operaciones y pruebas `P01`–`P10` mediante `curl`, scripts automatizados (`scripts/`), colección HTTP y `carbook-cli`. Si `CBK-20` no se completa antes de la entrega final, se documenta honestamente como pendiente manteniendo [docs/prototype/index.html](../prototype/index.html) como prototipo de referencia.

---

## 5. Verificación y evidencia

Cuando se implemente `CBK-20` en `services/carbook-web/`, la decisión se verifica mediante:

1. **Build reproducible:** `docker compose --env-file .env.example --profile app --profile voluntary build carbook-web` (compilación `vite build` sin errores de TypeScript ni warnings críticos).
2. **Proxy Nginx → Gateway y SSE:** comprobar que `http://localhost:3000/api/v1/routes` responde `200 OK` vía `api-gateway` y que `/api/v1/audit/stream` mantiene flujo continuo `text/event-stream`.
3. **Flujo end-to-end en `W01`–`W04`:** publicar una ruta con paraderos en mapa (`W03`), solicitar un cupo (`W02`), observar la transición `SEAT_RESERVED` → `CONFIRMED` o `CANCELLED_COMPENSATED` (`W01`) y verificar los eventos propagados en vivo en la consola SSE (`W04`).
