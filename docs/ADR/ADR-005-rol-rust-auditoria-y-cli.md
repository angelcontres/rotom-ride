# ADR-005 · Incorporación de Rust (`audit-stream-service` y `carbook-cli`)

- **Estado:** Aceptada
- **Fecha:** 2026-12-07
- **Alcance:** Ampliación voluntaria
- **Requisitos / Pruebas relacionadas:** `RNF-03`, `RNF-04`, `RNF-09` (no sustituye `P01`–`P10`)

---

## 1. Contexto

El equipo busca desafiarse incorporando **Rust** al ecosistema del proyecto. Sin embargo, [INDICACIONES.md](../../INDICACIONES.md) especifica que Java, Python y Go son obligatorios, que el plazo es de 7 días calendario y que cualquier tecnología voluntaria debe cumplir una función real sin ser un contenedor decorativo ni sustituir requisitos obligatorios.

## 2. Decisión

Integrar Rust en **dos componentes desacoplados del camino crítico de la Saga**:
1. **`audit-stream-service` (`tokio` + `lapin` + `sqlx` + `axum`):** Consumidor pasivo universal sobre `carpool.events` (cola `audit.all-events.q`, binding `#`) que persiste una línea de tiempo inmutable por `correlationId` en `audit_schema.saga_audit_events` y expone un stream SSE (`GET /api/v1/audit/stream`) para la vista `Sistema` de CARBOOK.
2. **`carbook-cli` (`clap` + `reqwest` + `tonic` + `lapin`):** Herramienta CLI local para automatizar las pruebas `P01`–`P10`, invocar gRPC directo, inyectar duplicados (`P04`) o mensajes malformados hacia DLQ (`P06`) y generar reportes de evidencia.

## 3. Alternativas evaluadas

| Alternativa | Ventajas | Desventajas | Motivo de descarte / elección |
| :--- | :--- | :--- | :--- |
| **Consumidor pasivo SSE + CLI de pruebas (elegida)** | Función real y demostrable; huella mínima (~15–20 MB); cero riesgo de romper el flujo Java ↔ Python ↔ Go. | Añade un servicio adicional y un esquema `audit_schema`. | **Elegida:** aporta valor directo a la demo y a `RNF-04` sin arriesgar las pruebas obligatorias. |
| **Reemplazar Go o Python por Rust** | Reduce un lenguaje extra. | Incumple la obligatoriedad explícita de Java + Python + Go. | **Descartada:** prohibido por la rúbrica. |
| **Poner Rust como paso síncrono bloqueante en la Saga** | Participación directa en la máquina de estados. | Aumenta complejidad de compensaciones e integración en 7 días. | **Descartada:** riesgo innecesario frente al plazo. |

## 4. Consecuencias y compromisos

- **(+) Positivas:** Evidencia clara en vivo del recorrido de cada `correlationId` en la UI web y automatización reproducible de `P01`–`P10`.
- **(-) Compromisos:** Si `audit-stream-service` se detiene, el negocio principal no se ve afectado y RabbitMQ retiene los eventos en `audit.all-events.q` hasta su reinicio.

## 5. Verificación y evidencia

- Ejecución de `carbook-cli` para reproducir `P01`–`P10` y consulta de `GET /api/v1/audit/sagas/{correlationId}` tras completar una Saga exitosa (`P01`) y una compensación (`P07`).
