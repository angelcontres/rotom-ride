# ADR-002 · Selección de protocolos: REST vs. gRPC vs. RabbitMQ vs. SSE

- **Estado:** Aceptada
- **Fecha:** 2026-12-07
- **Alcance:** Núcleo obligatorio (`REST`, `gRPC`, `RabbitMQ`) + Ampliación voluntaria (`SSE`)
- **Requisitos / Pruebas relacionadas:** `RF-A3`, `RF-D1`–`RF-D7`, `P01`, `P09`, `P10`

---

## 1. Contexto

[INDICACIONES.md](../../INDICACIONES.md) exige combinar comunicación síncrona (**REST** y **gRPC**) y comunicación asíncrona (**RabbitMQ**) con finalidades de negocio distintas y justificadas, prohibiendo convertir todas las comunicaciones en eventos o duplicar operaciones sin motivo.

## 2. Decisión

Asignar cada protocolo estrictamente según la necesidad de respuesta inmediata, contrato tipado, desacoplamiento temporal y dirección del flujo:

| Protocolo | Flujo en CARBOOK | Justificación técnica y de negocio | Limitación / Riesgo |
| :--- | :--- | :--- | :--- |
| **gRPC (Protobuf / HTTP2)** | `rides-service` → `route-matcher-service` (`EvaluateDropoffProximity`) | Validación geográfica previa obligatoria antes de reservar cupo; contrato `.proto` estricto, menor overhead binario y **deadline nativo** (`2000 ms`). | Acopla temporalmente la petición a la disponibilidad de Go (`P10` devuelve `503`). |
| **REST (HTTP / JSON)** | Cliente → Gateway → Java, y Java → Python (`POST /api/v1/contributions/quote`) | Interoperabilidad directa con navegador/colecciones HTTP y cotización síncrona rápida previa al bloqueo del cupo. | Sin esquema binario estricto como `.proto`; exige validación explícita de payloads JSON. |
| **RabbitMQ (AMQP 0-9-1)** | `SeatReserved`, `ContributionApproved`, `ContributionRejected`, `RideConfirmed`, `RideCancelled` | Desacopla el cobro en billetera y el registro final de paradas; tolera caídas temporales (`P02`/`P03`), soporta reintentos y DLQ (`P05`/`P06`). | Introduce **consistencia eventual** y semántica *at-least-once* (exige idempotencia). |
| **SSE (`text/event-stream`)** *(voluntario)* | `audit-stream-service` (Rust) → `carbook-web` | Streaming unidireccional ligero sobre HTTP estándar para reflejar eventos de la Saga en vivo en la pestaña `Sistema`. | Solo lectura; ante reconexión el cliente consulta `GET /api/v1/audit/sagas/{correlationId}`. |

## 3. Alternativas evaluadas

- **Todo REST:** descartado porque incumple el uso real de gRPC y RabbitMQ, y bloquearía reservas ante caídas del servicio de billetera.
- **Todo eventos RabbitMQ (incluyendo proximidad):** descartado porque ocultaría al usuario si su bajada está fuera de radio o si `route-matcher-service` está caído (`P10`), además de violar la regla de no convertir todo en eventos.

## 4. Consecuencias y compromisos

- **(+) Positivas:** Cada protocolo cumple una función diferenciada y verificable para el criterio `RF-D7`.
- **(-) Compromisos:** Mayor superficie de contratos a mantener (`OpenAPI/JSON`, `route_matcher.proto`, envolvente AMQP).

## 5. Verificación y evidencia

- `P01`: demuestra la cadena completa gRPC + REST + RabbitMQ en una sola solicitud.
- `P09` y `P10`: validan contrato `.proto`, cálculo de distancia en Go y manejo del `deadline` gRPC sin devolver éxito falso.
