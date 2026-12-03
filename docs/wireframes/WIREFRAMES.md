# Wireframes y Lenguaje Visual · CARBOOK

**Identidad de la plataforma:** **CARBOOK — Biblioteca de Carros Estudiantil** (carpooling universitario entre pares, **sin despachador centralizado**).  
**Dirección estética:** Cabina automotriz oscura (4 tarjetas KPI mate superiores, render de estudio del vehículo al centro, barra dock inferior integrada) + minimalismo editorial estilo `ryoku.dev` + mapas interactivos oscuros (`Leaflet` + `CartoDB Dark`).  
**Referencia técnica:** [SRS - Requisitos Funcionales](../SRS/03-requisitos-funcionales.md) · **Prototipo interactivo:** [prototype/index.html](../prototype/index.html)

---

## 1. Mapa de navegación y flujos principales

```text
┌────────────────────────────────────────────────────────────────────────┐
│  MICROBAR: CARBOOK | BIBLIOTECA ESTUDIANTIL      [Ana·$5] [Luis·$0.50] │
└────────────────────────────────────────────────────────────────────────┘
       │                    │                      │                 │
       ▼                    ▼                      ▼                 ▼
 ┌───────────┐        ┌───────────┐          ┌───────────┐     ┌───────────┐
 │    W01    │        │    W02    │          │    W03    │     │    W04    │
 │  Cabina   │◄──────►│ Rutas en  │          │ Publicar  │     │  Sistema  │
 │ Principal │        │   Mapa    │          │  en Mapa  │     │ Diagnóst. │
 └───────────┘        └───────────┘          └───────────┘     └───────────┘
       │              Busca dirección /      Traza waypoints         ▲
       │              fija pin de bajada     de ruta en mapa         │
       └────────────── POST /api/v1/ride-requests ───────────────────┘
                      (gRPC Go -> REST Python -> Outbox -> RabbitMQ)
```

---

## 2. Wireframes de baja fidelidad

### W01 — Cabina Principal (Estudiante Pasajero)

Vista limpia de producto sin ruido técnico: 4 tarjetas KPI mate, render del vehículo al centro con navegación lateral `‹` / `›`, franja de trayecto con la distancia real al punto de bajada fijado en el mapa y botón tono hueso `Pedir cupo`.

```text
+------------------------------------------------------------------------------+
| CARBOOK | BIBLIOTECA ESTUDIANTIL         [Ana · $5.00][Luis · $0.50] ● 12:15 |
+------------------------------------------------------------------------------+
| +---------------+  +---------------+  +---------------+  +---------------+   |
| | Salida        |  | Desvío máx.   |  | Aporte        |  | Cupos   [|||] |   |
| | 17:30 hrs     |  | 500 m         |  | $1.00 USD     |  | 3 / 3   [|||] |   |
| +---------------+  +---------------+  +---------------+  +---------------+   |
|                                                                              |
|  (<)                 [ Render de estudio del vehículo ]                 (>)  |
|                                  --- -- --                                   |
|                                                                              |
| Campus Central ──●── Parque La Carolina   [Bajada a 180m][Elegir en mapa][PEDIR]|
+------------------------------------------------------------------------------+
|     [ Cabina ]          [ Rutas ]          [ Publicar ]        [ Sistema ]   |
+------------------------------------------------------------------------------+
```

---

### W02 — Rutas en Mapa (Buscar auto por dirección o referencia)

El estudiante pasajero escribe una dirección/referencia o hace clic directo sobre el mapa oscuro para fijar su punto de bajada. El sistema calcula la distancia en metros hacia cada polilínea publicada, resalta las rutas dentro del radio de desvío y las ordena por cercanía.

```text
+------------------------------------------------------------------------------+
| BÚSQUEDA POR CERCANÍA · Encuentra quién pasa cerca de tu casa                |
+------------------------------------------------------------------------------+
| +--------------------------------------+  +--------------------------------+ |
| | [ Escribe dirección o ref. ] [Buscar]|  | 2 ruta(s) cerca · 3 total [Solo]| |
| |                                      |  +--------------------------------+ |
| |        ═══════ (Ruta 1 - verde)      |  | Campus -> La Carolina  [ 180m ]| |
| |            ● Tu bajada               |  | Mateo · 17:30 · 3/3 cupos      | |
| |     --- -- -- (Ruta 2 - gris)        |  |                   [Ver en cabina]| |
| |                                      |  +--------------------------------+ |
| | [Clic en mapa para fijar bajada]     |  | Campus -> El Inca      [ 390m ]| |
| +--------------------------------------+  | Sofía · 18:00 · 2/3 cupos      | |
+------------------------------------------------------------------------------+
|     [ Cabina ]          [ Rutas* ]         [ Publicar ]        [ Sistema ]   |
+------------------------------------------------------------------------------+
```

**Contratos asociados:**
- `GET /api/v1/routes` (`rides-service`).
- Evaluación geográfica equivalente al cálculo gRPC `EvaluateDropoffProximity` (`route-matcher-service`).

---

### W03 — Publicar en Mapa (Estudiante Conductor traza su ruta)

El estudiante con vehículo centra el mapa en su sector, hace clic para marcar `Origen → Puntos intermedios → Destino`, ve el trazado en vivo y completa cupos, desvío máximo permitido (`max_detour_meters`) y aporte simbólico.

```text
+------------------------------------------------------------------------------+
| ESTUDIANTE CONDUCTOR · Traza tu ruta en el mapa               Sin despachador|
+------------------------------------------------------------------------------+
| +--------------------------------------+  +--------------------------------+ |
| | [ Centrar en sector o calle... ] [Ir]|  | 3 punto(s) trazados [Desh][Limp]| |
| |                                      |  +--------------------------------+ |
| |   ● Origen ──── ● ──── ● Destino     |  | Conductor      | Vehículo      | |
| |                                      |  | Origen         | Destino       | |
| |                                      |  | Hora salida    | Cupos libres  | |
| | [Clic para marcar Origen -> Destino] |  | Desvío máx (m) | Aporte (USD)  | |
| +--------------------------------------+  | [   PUBLICAR EN BIBLIOTECA   ] | |
+------------------------------------------------------------------------------+
|     [ Cabina ]          [ Rutas ]         [ Publicar* ]        [ Sistema ]   |
+------------------------------------------------------------------------------+
```

**Contratos asociados:**
- `POST /api/v1/routes` (`api-gateway` → `rides-service`) con arreglo de `waypoints`.

---

### W04 — Sistema / Diagnóstico (Saga, Outbox y Simulador de Fallos)

Vista técnica aislada de las pantallas de usuario para demostrar las pruebas `P01`, `P07`, `P08`, `P09` y `P10` (`requestId`, `correlationId`, estado de `Go gRPC`, `RabbitMQ` y `outbox_events`).

---

## 3. Mapeo Wireframes ↔ Requisitos SRS y Pruebas

| Wireframe | Requisitos cubiertos | Pruebas demostrables desde el flujo |
| :--- | :--- | :--- |
| **W01 (Cabina)** | `RF-A2`, `RF-D1`, `RF-D5`, `RF-D6` | `P01`, `P07`, `P09`, `P10` |
| **W02 (Rutas en Mapa)** | `RF-A1`, `RF-D2`, `RF-D5` | `P09` (cercano vs. fuera de radio) |
| **W03 (Publicar en Mapa)** | `RF-A1`, `RF-A4` | `P01` (registro de ruta con trazado y cupos) |
| **W04 (Sistema)** | `RF-B2`, `RF-B4`, `RF-C1`–`RF-C6`, `RNF-03` | `P01`, `P07`, `P08`, `P09`, `P10` |
