# Planificación, Matriz RACI y Trazabilidad · CARBOOK

**Proyecto:** Más allá de REST: sistemas distribuidos orientados a eventos  
**Plataforma:** **CARBOOK** — Biblioteca de Carros Estudiantil  
**Referencias:** [INDICACIONES.md](../../INDICACIONES.md) · [SRS](../SRS/README.md) · [SAD](../SAD/README.md) · [ADR](../ADR/README.md)

---

## Documentos de planificación

| Archivo                                                  | Contenido principal                                                                                                                                     |
| :------------------------------------------------------- | :------------------------------------------------------------------------------------------------------------------------------------------------------ |
| [01-matriz-raci.md](./01-matriz-raci.md)                 | Matriz **RACI** por épicas (`EP-01`–`EP-06`) para los 3 integrantes del equipo y balance de carga verificable en GitHub/Video.                          |
| [02-matriz-trazabilidad.md](./02-matriz-trazabilidad.md) | **Matriz de Trazabilidad (RTM)** lista para generar tickets (`CBK-01`–`CBK-24`), cobertura inversa `P01`–`P10` y mapeo contra la rúbrica de 100 puntos. |

---

## Estructura del equipo (3 integrantes)

> [!IMPORTANT]
> Según [INDICACIONES.md](../../INDICACIONES.md), todos los integrantes deben contar con historial verificable en GitHub (ramas, commits, pull requests y revisiones) y presentar su contribución con voz propia en el video de YouTube (5 a 8 minutos).

| Rol en planificación                        | Nombre completo                 | Usuario GitHub     | Rama / Área principal                                                                        | Tramo sugerido en video                                          |
| :------------------------------------------ | :------------------------------ | :----------------- | :------------------------------------------------------------------------------------------- | :--------------------------------------------------------------- |
| **Dev 1 · Java / Saga / Gateway**           | _Carlos Fernando Patiño García_ | `@carlosfernandev` | `feat/rides-service`, `api-gateway`, `eureka-server`, Outbox, Saga y compensación            | `0:00–1:00` y `1:00–3:00` (Arquitectura + Java/Outbox/Saga)      |
| **Dev 2 · Python / RabbitMQ / Web**         | Paulo                            | `@Soulsilver-awsd`  | `feat/contributions-service`, topología RabbitMQ, DLQ/reintentos y `carbook-web`             | `3:00–5:00` (Python REST + RabbitMQ + Recuperación/DLQ)          |
| **Dev 3 · Go gRPC / Rust / Observabilidad** | _Ángel Alejandro Villón Panimboza_ | `@angelcontres`    | `feat/route-matcher-service`, `.proto`, `audit-stream-service` (Rust), `carbook-cli`, Jaeger | `5:00–8:00` (Go gRPC + Fallo `P10` + Rust/Jaeger + Conclusiones) |

---

## Hoja de ruta de ejecución (7 días calendario)

| Fase                                       | Ventana  | Foco de trabajo                                                                                                                                                                        | Tickets clave                            |
| :----------------------------------------- | :------- | :------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | :--------------------------------------- |
| **Fase 1 · Infraestructura y Contratos**   | Días 1–2 | `docker-compose.yml`, `.env.example`, PostgreSQL 4 esquemas, topología RabbitMQ, `route_matcher.proto`, Eureka + Gateway.                                                              | `CBK-01` a `CBK-05`                      |
| **Fase 2 · Servicios Core y Mensajería**   | Días 3–4 | `rides-service` (rutas/cupos), `contributions-service` (`POST /quote` + consumidor `SeatReserved` + DLQ), `route-matcher-service` (servidor gRPC + consumidor `geo.ride-lifecycle.q`). | `CBK-06`, `CBK-11` a `CBK-16`            |
| **Fase 3 · Saga, Outbox y Ampliaciones**   | Días 5–6 | Orquestador Saga + Outbox + Publisher Confirms + compensación real en Java (`CBK-07`–`CBK-10`), `audit-stream-service` + `carbook-cli` en Rust, Jaeger y `carbook-web`.                | `CBK-07` a `CBK-10`, `CBK-17` a `CBK-20` |
| **Fase 4 · Pruebas `P01`–`P10` y Entrega** | Día 7    | Ejecución y evidencias de `P01`–`P10`, colección HTTP/`grpcurl`, `README.md` final, PDF para Moodle y video de YouTube (5–8 min).                                                      | `CBK-21` a `CBK-24`                      |
