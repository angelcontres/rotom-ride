# 02. Matriz de Trazabilidad (RTM) para Generación de Tickets

> **Referencias:** [INDICACIONES.md](../../INDICACIONES.md) · [SRS](../SRS/README.md) · [SAD](../SAD/README.md) · [ADR](../ADR/README.md) · [01-matriz-raci.md](./01-matriz-raci.md)

Esta matriz conecta cada ticket de implementación (`CBK-01`–`CBK-24`) con su requisito del SRS, su especificación arquitectónica en el SAD/ADR, las pruebas experimentales `P01`–`P10` y su **criterio de aceptación (Definition of Done)** para carga directa en Plane / GitHub Issues.

---

## 1. Matriz de Trazabilidad de Tickets (`CBK-01`–`CBK-24`)

| Ticket ID | Epic | Título del Ticket | Prioridad | Owner (`A`) | Requisitos SRS | SAD / ADR | Pruebas | Criterio de Aceptación (DoD) |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **`CBK-01`** | `EP-01` | Configurar `docker-compose.yml` (`carbook-net`) y `.env.example` | `P0 Obligatorio` | Dev 1 | `RNF-01`, `RNF-02`, `RNF-07` | [SAD-04](../SAD/04-despliegue-observabilidad-y-seguridad.md) | `P01`–`P10` | `docker compose up --build` levanta todos los servicios por DNS interno sin IPs fijas ni secretos reales. |
| **`CBK-02`** | `EP-01` | Inicializar PostgreSQL con 4 esquemas y roles aislados (`init.sql`) | `P0 Obligatorio` | Dev 1 | `RF-A4`, `RNF-06` | [SAD-03](../SAD/03-datos-y-contratos.md), [ADR-004](../ADR/ADR-004-aislamiento-esquemas-postgresql.md) | `P01`–`P10` | Existen `rides_schema`, `contributions_schema`, `geo_schema` y `audit_schema` con permisos aislados por usuario. |
| **`CBK-03`** | `EP-01` | Definir topología RabbitMQ (`carpool.events`, colas, retry y DLQ) | `P0 Obligatorio` | Dev 2 | `RF-B1`, `RF-B5` | [SAD-03](../SAD/03-datos-y-contratos.md), [ADR-003](../ADR/ADR-003-transactional-outbox-e-idempotencia.md) | `P02`–`P06`, `P08` | Exchange `topic` durable, colas durables y `*.dlq` creadas automáticamente y visibles en Management UI. |
| **`CBK-04`** | `EP-01` | Definir contrato `proto/route_matcher.proto` y generar stubs Go/Java | `P0 Obligatorio` | Dev 3 | `RF-D3`, `RF-D4` | [SAD-03](../SAD/03-datos-y-contratos.md), [ADR-002](../ADR/ADR-002-seleccion-protocolos-rest-grpc-rabbitmq-sse.md) | `P09`, `P10` | `EvaluateDropoffProximity` compila sin errores en Go y Java con todos los campos de solicitud/respuesta. |
| **`CBK-05`** | `EP-01` | Mantener `eureka-server` y configurar `api-gateway` | `P0 Obligatorio` | Dev 1 | `RNF-01`, `RNF-07` | [SAD-01](../SAD/01-vision-y-vistas-c4.md) | `P01`, `P10` | `rides-service` se registra en Eureka; Gateway enruta `/api/v1/routes`, `/ride-requests`, `/wallets` y `/audit`. |
| **`CBK-06`** | `EP-02` | Implementar CRUD de rutas/cupos y entidad `ride_requests` en Java | `P0 Obligatorio` | Dev 1 | `RF-A1`, `RF-C3` | [SAD-01](../SAD/01-vision-y-vistas-c4.md), [SAD-03](../SAD/03-datos-y-contratos.md) | `P01`, `P07` | `POST/GET /api/v1/routes` persisten rutas en `rides_schema.routes` con `waypoints` JSONB y `available_seats`. |
| **`CBK-07`** | `EP-02` | Integrar cliente gRPC (deadline `2000ms`) y cliente REST Python en Java | `P0 Obligatorio` | Dev 1 | `RF-D4`, `RF-D5`, `RF-D6` | [SAD-02](../SAD/02-flujos-saga-y-resiliencia.md), [ADR-002](../ADR/ADR-002-seleccion-protocolos-rest-grpc-rabbitmq-sse.md) | `P01`, `P09`, `P10` | `rides-service` valida cercanía por gRPC y cotiza por REST; ante caída/timeout de Go responde `503` sin descontar cupo. |
| **`CBK-08`** | `EP-02` | Implementar Orquestador Saga y consulta `GET /api/v1/ride-requests/{id}` | `P0 Obligatorio` | Dev 1 | `RF-A2`, `RF-C1`, `RF-C2`, `RF-C3` | [SAD-02](../SAD/02-flujos-saga-y-resiliencia.md), [ADR-001](../ADR/ADR-001-saga-orquestacion-rides-service.md) | `P01`, `P07`, `P10` | Máquina de estados persiste `PENDING_VALIDATION`, `FAILED_VALIDATION`, `SEAT_RESERVED`, `CONFIRMED` y `CANCELLED_COMPENSATED`. |
| **`CBK-09`** | `EP-02` | Implementar Transactional Outbox y Publisher Confirms en Java | `P0 Obligatorio` | Dev 1 | `RF-B4`, `RF-B5`, `RF-C6`, `RNF-03` | [SAD-02](../SAD/02-flujos-saga-y-resiliencia.md), [ADR-003](../ADR/ADR-003-transactional-outbox-e-idempotencia.md) | `P01`, `P08` | `available_seats - 1` y `outbox_events(PENDING)` ocurren en la misma tx ACID; tras caer RabbitMQ despacha y marca `SENT`. |
| **`CBK-10`** | `EP-02` | Consumidor Java (`rides.contribution-results.q`), compensación real y Resilience4j | `P0 Obligatorio` | Dev 1 | `RF-B3`, `RF-B6`, `RF-C4`, `RF-C5` | [SAD-02](../SAD/02-flujos-saga-y-resiliencia.md), [SAD-04](../SAD/04-despliegue-observabilidad-y-seguridad.md), [ADR-006](../ADR/ADR-006-observabilidad-jaeger-y-resilience4j.md) | `P01`, `P04`, `P07`, `P10` | Ante `ContributionRejected` ejecuta `available_seats + 1`, cambia a `CANCELLED_COMPENSATED`, publica `RideCancelled` y evita duplicados. |
| **`CBK-11`** | `EP-03` | Implementar API REST Python (`POST /quote`, `GET /wallets/{id}`) y seed | `P0 Obligatorio` | Dev 2 | `RF-A1`, `RF-A3`, `RF-D1` | [SAD-03](../SAD/03-datos-y-contratos.md) | `P01`, `P07` | FastAPI responde cotización válida y expone saldos iniciales (ej. `student-ana` `$5.00`, `student-luis` `$0.50`). |
| **`CBK-12`** | `EP-03` | Consumidor Python (`contributions.seat-reserved.q`) y débito/rechazo de billetera | `P0 Obligatorio` | Dev 2 | `RF-B2`, `RF-B3`, `RF-B4`, `RNF-03` | [SAD-02](../SAD/02-flujos-saga-y-resiliencia.md), [SAD-03](../SAD/03-datos-y-contratos.md) | `P01`, `P02`, `P03`, `P07` | Debita saldo suficiente y publica `ContributionApproved`; si es insuficiente publica `ContributionRejected`. |
| **`CBK-13`** | `EP-03` | Idempotencia (`processed_events`), ACK manual, reintentos x3 y DLQ en Python | `P0 Obligatorio` | Dev 2 | `RF-B6`, `RF-C5`, `RNF-08` | [SAD-02](../SAD/02-flujos-saga-y-resiliencia.md), [ADR-003](../ADR/ADR-003-transactional-outbox-e-idempotencia.md) | `P04`, `P05`, `P06` | Duplicados ignorados sin doble débito; errores transitorios reintentan 3 veces; permanentes pasan a `contributions.seat-reserved.dlq`. |
| **`CBK-14`** | `EP-04` | Implementar servidor gRPC Go (`EvaluateDropoffProximity` Haversine) | `P0 Obligatorio` | Dev 3 | `RF-A1`, `RF-D2`, `RF-D5` | [SAD-01](../SAD/01-vision-y-vistas-c4.md), [SAD-03](../SAD/03-datos-y-contratos.md) | `P01`, `P09` | Calcula distancia en metros, persiste en `geo_schema.proximity_evaluations` y retorna `is_within_range`. |
| **`CBK-15`** | `EP-04` | Consumidor RabbitMQ Go (`geo.ride-lifecycle.q`) para `confirmed_dropoffs` | `P0 Obligatorio` | Dev 3 | `RF-B2`, `RF-B3`, `RNF-03` | [SAD-02](../SAD/02-flujos-saga-y-resiliencia.md), [SAD-03](../SAD/03-datos-y-contratos.md) | `P01`, `P07` | Registra paradas `CONFIRMED` o `CANCELLED` en `geo_schema.confirmed_dropoffs` tras consumir `RideConfirmed`/`RideCancelled`. |
| **`CBK-16`** | `EP-04` | Idempotencia (`processed_events`), ACK manual y DLQ en Go | `P0 Obligatorio` | Dev 3 | `RF-B6`, `RF-C5`, `RNF-08` | [SAD-02](../SAD/02-flujos-saga-y-resiliencia.md), [ADR-003](../ADR/ADR-003-transactional-outbox-e-idempotencia.md) | `P04`, `P06` | ACK manual tras commit local; duplicados ignorados y mensajes inválidos enrutados a `geo.ride-lifecycle.dlq`. |
| **`CBK-17`** | `EP-05` | Implementar `audit-stream-service` en Rust (`tokio` + `lapin` + `sqlx` + `axum`) | `P1 Voluntario` | Dev 3 | `RNF-03`, `RNF-09` | [SAD-01](../SAD/01-vision-y-vistas-c4.md), [ADR-005](../ADR/ADR-005-rol-rust-auditoria-y-cli.md) | `P01`, `P07` (apoyo) | Consume `#` en `audit.all-events.q`, persiste en `audit_schema.saga_audit_events` y sirve SSE en `/api/v1/audit/stream`. |
| **`CBK-18`** | `EP-05` | Implementar `carbook-cli` en Rust para pruebas automatizadas y chaos testing | `P1 Voluntario` | Dev 3 | `RNF-04` | [SAD-04](../SAD/04-despliegue-observabilidad-y-seguridad.md), [ADR-005](../ADR/ADR-005-rol-rust-auditoria-y-cli.md) | `P01`–`P10` (apoyo) | Ejecuta flujos HTTP, llamadas gRPC directas, inyección de duplicados (`P04`) y mensajes DLQ (`P06`). |
| **`CBK-19`** | `EP-05` | Instrumentar OpenTelemetry (`traceparent`) + Jaeger en los servicios | `P1 Voluntario` | Dev 3 | `RNF-03` | [SAD-04](../SAD/04-despliegue-observabilidad-y-seguridad.md), [ADR-006](../ADR/ADR-006-observabilidad-jaeger-y-resilience4j.md) | `P01`, `P07`, `P10` (apoyo) | Traza unificada visible en Jaeger UI (`:16686`) conectando Gateway, Java, Go, Python, RabbitMQ y Rust. |
| **`CBK-20`** | `EP-05` | Conectar `carbook-web` (`W01`–`W04` en React + Vite) al `api-gateway` y stream SSE | `P1 Voluntario` | Dev 2 | `RF-A2`, `RF-C3` | [WIREFRAMES](../wireframes/WIREFRAMES.md), [SAD-01](../SAD/01-vision-y-vistas-c4.md), [ADR-007](../ADR/ADR-007-frontend-react-vite-carbook-web.md) | `P01`, `P07`, `P10` (apoyo) | Pantallas Cabina, Rutas, Publicar y Sistema en React operan contra el backend real vía `:3000` -> `:8080`. |
| **`CBK-21`** | `EP-06` | Ejecutar y documentar evidencias `P01`, `P07` y `P08` (Saga, compensación, Outbox) | `P0 Obligatorio` | Dev 1 | `RF-C1`–`RF-C6`, `RNF-04` | [Plan Pruebas](../SRS/05-plan-de-pruebas.md) | `P01`, `P07`, `P08` | Logs con `correlationId`/`eventId`, capturas SQL y scripts reproducibles guardados en el repo. |
| **`CBK-22`** | `EP-06` | Ejecutar y documentar evidencias `P02`–`P06` + colección Postman/Bruno | `P0 Obligatorio` | Dev 2 | `RF-B1`–`RF-B6`, `RF-C5`, `RNF-04` | [Plan Pruebas](../SRS/05-plan-de-pruebas.md) | `P02`–`P06` | Colección HTTP exportada y evidencias de cola `Ready`, recuperación, deduplicación, reintentos y DLQ. |
| **`CBK-23`** | `EP-06` | Ejecutar y documentar evidencias `P09` y `P10` + comandos `grpcurl` | `P0 Obligatorio` | Dev 3 | `RF-D2`–`RF-D7`, `RNF-04`, `RNF-08` | [Plan Pruebas](../SRS/05-plan-de-pruebas.md) | `P09`, `P10` | Comandos `grpcurl` documentados, prueba dentro/fuera de rango, error `503` al caer Go y recuperación. |
| **`CBK-24`** | `EP-06` | Redactar `README.md` final, análisis `RF-D7`, PDF Moodle y Video YouTube | `P0 Obligatorio` | Dev 1 | `RF-D7`, `RNF-05`, `RNF-09` | [Entregables](../SRS/06-entregables-y-rubrica.md) | `P01`–`P10` | PDF único con portada, enlaces GitHub/YouTube, tabla `P01`–`P10`, tabla participación y video 5–8 min (3 voces). |

---

## 2. Matriz de Cobertura Inversa: Pruebas `P01`–`P10` → Tickets

| Prueba | Escenario obligatorio | Tickets que la implementan | Ticket de evidencia | Responsable (`A`) |
| :--- | :--- | :--- | :--- | :--- |
| **`P01`** | Flujo distribuido exitoso | `CBK-01`–`CBK-09`, `CBK-11`, `CBK-12`, `CBK-14`, `CBK-15` | `CBK-21` | Dev 1 |
| **`P02`** | Consumidor fuera de servicio (`contributions-service` detenido) | `CBK-03`, `CBK-09`, `CBK-12` | `CBK-22` | Dev 2 |
| **`P03`** | Recuperación y consistencia eventual tras reiniciar consumidor | `CBK-03`, `CBK-12`, `CBK-10` | `CBK-22` | Dev 2 |
| **`P04`** | Entrega duplicada (mismo `eventId` sin doble efecto) | `CBK-10`, `CBK-13`, `CBK-16`, `CBK-18` | `CBK-22` | Dev 2 |
| **`P05`** | Error transitorio durante el consumo (reintentos limitados y recuperación) | `CBK-03`, `CBK-13` | `CBK-22` | Dev 2 |
| **`P06`** | Mensaje no procesable enrutado a DLQ sin bloquear el flujo | `CBK-03`, `CBK-13`, `CBK-16`, `CBK-18` | `CBK-22` | Dev 2 |
| **`P07`** | Saga y compensación real (`available_seats + 1`, `CANCELLED_COMPENSATED`) | `CBK-08`, `CBK-10`, `CBK-12`, `CBK-15` | `CBK-21` | Dev 1 |
| **`P08`** | Caída de RabbitMQ y recuperación por Transactional Outbox | `CBK-03`, `CBK-09`, `CBK-10`, `CBK-13` | `CBK-21` | Dev 1 |
| **`P09`** | Invocación real Java → Go mediante gRPC (`.proto`) | `CBK-04`, `CBK-07`, `CBK-14` | `CBK-23` | Dev 3 |
| **`P10`** | Fallo de Go gRPC (`deadline`, HTTP `503`, cero pérdida de cupo, recuperación) | `CBK-04`, `CBK-07`, `CBK-10`, `CBK-14` | `CBK-23` | Dev 3 |

---

## 3. Cobertura de la Rúbrica de Evaluación (100 puntos)

| Criterio de la rúbrica | Puntos | Requisitos SRS | Tickets relacionados | Evidencia principal en entrega |
| :--- | :---: | :--- | :--- | :--- |
| **Diseño y arquitectura** | `10` | `RF-A1`–`RF-A4`, `RNF-06`, `RNF-07` | `CBK-02`, `CBK-04`, `CBK-05` + SRS/SAD/ADR | Diagrama C4, matriz de autoridad de datos y justificación de protocolos (`ADR-002`). |
| **RabbitMQ y mensajería** | `20` | `RF-B1`–`RF-B5` | `CBK-03`, `CBK-10`, `CBK-12`, `CBK-15`, `CBK-22` | `carpool.events`, colas durables, publisher confirms, ACK manual y contratos JSON. |
| **Gestión de fallos en mensajes** | `15` | `RF-B6`, `RF-C5`, `RNF-08` | `CBK-10`, `CBK-13`, `CBK-16`, `CBK-22` | Evidencias `P02`–`P06` (`processed_events`, reintentos x3 y mensajes en `*.dlq`). |
| **Saga y consistencia eventual** | `20` | `RF-C1`–`RF-C4` | `CBK-06`, `CBK-08`, `CBK-10`, `CBK-21` | Evidencias `P01` y `P07` con estados en `ride_requests` y `available_seats + 1` en DB. |
| **Transactional Outbox** | `10` | `RF-C6` | `CBK-09`, `CBK-21` | Evidencia `P08`: cambio local + `outbox_events(PENDING)` con broker caído y despacho `SENT`. |
| **Arquitectura políglota y gRPC** | `15` | `RF-D1`–`RF-D7` | `CBK-04`, `CBK-07`, `CBK-11`, `CBK-14`, `CBK-23` | REST Java→Python, `.proto`, servidor Go funcional, `P09`, `P10` (`503`) y análisis `RF-D7`. |
| **Reproducibilidad y participación** | `10` | `RNF-01`–`RNF-05`, `RNF-09` | `CBK-01`, `CBK-21`–`CBK-24` | Compose funcional, `.env.example`, `P01`–`P10`, commits/PRs de los 3 integrantes, PDF y video. |
| **TOTAL** | **`100`** | — | **`CBK-01`–`CBK-24`** | — |
