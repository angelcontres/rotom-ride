# ADR-001 · Saga por Orquestación en `rides-service` frente a Coreografía

- **Estado:** Aceptada
- **Fecha:** 2026-12-07
- **Alcance:** Núcleo obligatorio
- **Requisitos / Pruebas relacionadas:** `RF-A4`, `RF-C1`, `RF-C2`, `RF-C3`, `RF-C4`, `P01`, `P07`

---

## 1. Contexto

El proceso de solicitud de cupo en **CARBOOK** involucra tres servicios autónomos en lenguajes distintos:
1. `route-matcher-service` (Go · gRPC) para validar proximidad del punto de bajada.
2. `contributions-service` (Python · REST + RabbitMQ) para cotizar y debitar el aporte simbólico estudiantil.
3. `rides-service` (Java · Spring Boot) para descontar/devolver cupos (`available_seats`).

Además, el sistema debe exponer un punto de consulta de estado persistido (`GET /api/v1/ride-requests/{requestId}`) y ejecutar una compensación transaccional real (`available_seats + 1`) cuando el aporte simbólico sea rechazado tras reservar el cupo (`P07`).

## 2. Decisión

Adoptar **Saga por Orquestación** centralizada en **`rides-service` (Java)**, persistiendo la máquina de estados (`PENDING_VALIDATION`, `FAILED_VALIDATION`, `SEAT_RESERVED`, `CONFIRMED`, `CANCELLED_COMPENSATED`) en `rides_schema.ride_requests`.

## 3. Alternativas evaluadas

| Alternativa | Ventajas | Desventajas | Motivo de descarte / elección |
| :--- | :--- | :--- | :--- |
| **Saga por Orquestación (elegida)** | Estado centralizado y auditable; fácil de exponer en `/ride-requests/{id}`; compensación determinista en un único punto. | Mayor responsabilidad de coordinación en `rides-service`. | **Elegida:** cumple `RF-C1` y simplifica la trazabilidad de `P01` y `P07`. |
| **Saga por Coreografía pura** | Menor acoplamiento lógico entre pasos iniciales. | Estado distribuido difícil de consultar en un endpoint único; mayor complejidad para depurar compensaciones en 7 días. | **Descartada:** aumenta el riesgo operativo y dificulta la demostración de estado intermedio. |

## 4. Consecuencias y compromisos

- **(+) Positivas:** Flujo claro en [02-flujos-saga-y-resiliencia.md](../SAD/02-flujos-saga-y-resiliencia.md); la compensación real (`available_seats + 1`) y la emisión de `RideCancelled` quedan garantizadas en la misma transacción ACID.
- **(-) Compromisos / Riesgos:** `rides-service` concentra el conocimiento del ciclo de vida completo de la solicitud.
- **Mitigación:** Mantener las reglas internas de billetera en Python y de distancia Haversine en Go estrictamente encapsuladas en sus servicios.

## 5. Verificación y evidencia

- `P01`: consulta de transición `SEAT_RESERVED` → `CONFIRMED` en `GET /api/v1/ride-requests/{requestId}`.
- `P07`: provocación de `ContributionRejected` y verificación en PostgreSQL de `available_seats + 1` y estado `CANCELLED_COMPENSATED`.
