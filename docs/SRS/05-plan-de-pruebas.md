# 05. Plan de Pruebas Experimentales Obligatorias

> **Fuente:** [INDICACIONES.md](../../INDICACIONES.md)

Cada equipo deberá ejecutar y documentar todos los escenarios (`P01`–`P10`) sobre el sistema **CARBOOK — Biblioteca de Carros Estudiantil** en funcionamiento. Se aceptan evidencias de terminal, logs con `correlationId`/`eventId`, RabbitMQ Management, consultas de estado (`GET /api/v1/ride-requests/{requestId}`), registros de PostgreSQL y pruebas automatizadas. **Las capturas de configuración aisladas no sustituyen pruebas funcionales.**

---

## 5.1 Matriz de pruebas aplicadas al dominio (P01–P10)

| Prueba | Escenario | Qué se debe ejecutar y demostrar en el sistema | Requisitos relacionados |
| :--- | :--- | :--- | :--- |
| **P01** | **Flujo distribuido exitoso** | Crear ruta en `rides-service` (`availableSeats = 3`) y enviar `POST /api/v1/ride-requests` vía Gateway. Demostrar gRPC Java → Go (`is_within_range = true`), llamada REST Java → Python (`/quote`), reserva de cupo (`availableSeats = 2`), publicación de `SeatReserved`, débito en Python, `ContributionApproved`, estado final `CONFIRMED` y parada registrada en Go (`RideConfirmed`). | `RF-A2`, `RF-B2`, `RF-C2`, `RF-C3`, `RF-D1` |
| **P02** | **Consumidor fuera de servicio** | Detener `contributions-service` (Python) antes de enviar `POST /api/v1/ride-requests`. Verificar que `rides-service` reserva cupo y publica `SeatReserved`, quedando el mensaje en estado `Ready` dentro de `contributions.seat-reserved.q`. | `RF-B1`, `RF-B5`, `RNF-08` |
| **P03** | **Recuperación y consistencia eventual** | Reiniciar `contributions-service`. Verificar consumo de `contributions.seat-reserved.q`, débito único en billetera, publicación de `ContributionApproved` y convergencia de `ride_requests.status` a `CONFIRMED`. | `RF-B6`, `RF-C3`, `RNF-08` |
| **P04** | **Entrega duplicada** | Reenviar manualmente el mismo evento `SeatReserved` (mismo `eventId`) a `contributions.seat-reserved.q` (o `ContributionApproved` a `rides.contribution-results.q`). Comprobar en logs y PostgreSQL (`processed_events`) que no hay doble débito ni doble cambio de cupos. | `RF-B4`, `RF-C5` |
| **P05** | **Error transitorio durante el consumo** | Activar fallo transitorio controlado en `contributions-service` (ej. flag/header de prueba para fallo temporal en los primeros 2 intentos). Verificar reintentos limitados, recuperación al desaparecer el fallo y ACK final. | `RF-B6`, `RNF-08` |
| **P06** | **Mensaje no procesable** | Publicar un mensaje malformado o con error permanente no recuperable en `contributions.seat-reserved.q`. Verificar que tras agotar intentos (o rechazo directo) llega a `contributions.seat-reserved.dlq` y no bloquea nuevas solicitudes válidas. | `RF-B1`, `RF-B6` |
| **P07** | **Saga y compensación** | Enviar solicitud de un estudiante pasajero con saldo simulado insuficiente en `contributions-service`. Verificar reserva inicial (`availableSeats - 1`), emisión de `ContributionRejected`, ejecución de compensación en Java (`availableSeats + 1`), estado final `CANCELLED_COMPENSATED` y evento `RideCancelled`. | `RF-C1`–`RF-C4` |
| **P08** | **Caída del broker / Outbox** | Detener `rabbitmq` antes de enviar `POST /api/v1/ride-requests`. Mostrar que `routes` descuenta el cupo, `ride_requests` queda en `SEAT_RESERVED` y `outbox_events` guarda `SeatReserved` en estado `PENDING`. Reiniciar `rabbitmq` y verificar despacho automático (`SENT`) y convergencia a `CONFIRMED` sin duplicados. | `RF-B5`, `RF-C5`, `RF-C6` |
| **P09** | **Java → Go mediante gRPC** | Ejecutar `POST /api/v1/ride-requests` con punto de bajada dentro y fuera del radio (`max_detour_meters`). Demostrar contrato `route_matcher.proto`, cálculo de distancia en Go, registro en `proximity_evaluations` y decisión real en Java. | `RF-D2`–`RF-D5` |
| **P10** | **Fallo del servicio Go** | Detener `route-matcher-service` (Go) y enviar `POST /api/v1/ride-requests`. Verificar que Java respeta el `deadline` gRPC, devuelve error controlado (HTTP `503`), no descuenta cupo (`availableSeats` intacto), persiste `FAILED_VALIDATION` y tras reiniciar Go el flujo vuelve a operar. | `RF-D6`, `RNF-08` |

---

## 5.1.bis Matriz de la Adenda Técnica Obligatoria (P11–P15, EP-07)

Definida por la Adenda Técnica (`INDICACIONES.md` §10) y los tickets `CBK-25`–`CBK-30`. Se ejecuta sobre `carbook-web` conectado al stack real vía `api-gateway`.

| Prueba | Escenario | Qué se debe ejecutar y demostrar en el sistema | Requisitos relacionados |
| :--- | :--- | :--- | :--- |
| **P11** | **Portal de usuario persistido** | Iniciar una operación desde el Portal (`POST /api/v1/routes` / `POST /api/v1/ride-requests` en `carbook-web`), verificar efectos reales en PostgreSQL (`rides_schema`, `contributions_schema`, `geo_schema`), visualizar `requestId`/`correlationId` con estados diferenciados (pendientes, completadas, fallidas, compensadas) y recuperar el estado persistido tras recargar/reabrir el navegador. Nunca éxito prematuro antes de `CONFIRMED`. | `RF-E1`, `RF-E2`, `RNF-10` |
| **P12** | **SSE en vivo** | Observar por SSE (`GET /api/v1/audit/stream` vía gateway) las transiciones automáticas `SEAT_RESERVED → CONFIRMED` y `CANCELLED_COMPENSATED` sin recargar la página. | `RF-E3`, `RNF-10` |
| **P13** | **Concurrencia sobre recurso limitado** | Lanzar ≥3 solicitudes simultáneas sobre una ruta con `available_seats = 1` o `2`. Verificar `available_seats >= 0`, cero sobreventa, cero débitos duplicados y respuestas coherentes (`202` en la cantidad de cupos, `409 Conflict` en el resto). | `RF-E4`, `RNF-08` |
| **P14** | **Desconexión y reconexión SSE** | Interrumpir la conexión del frontend (corte de red/stream), avanzar el estado en backend, restablecer y comprobar reconexión con backoff + resincronización del estado persistido real (replay por `Last-Event-ID` e historial REST). | `RF-E3`, `RNF-11` |
| **P15** | **Fallo de servicio en paralelo** | Detener `contributions-service` (y/o `route-matcher-service`) mientras corren operaciones simultáneas: el Panel de monitoreo muestra el servicio en `DOWN`, hay mensajes pendientes/`503` sin éxito prematuro y, tras el reinicio, el sistema converge (`CONFIRMED` o `CANCELLED_COMPENSATED`). | `RF-E2`, `RF-E5`, `RNF-04` |

---

## 5.2 Criterios de ejecución y documentación

> **Fallos provocados, resultados medidos:** No se exige que el sistema sobreviva sin ningún error a todas las interrupciones. Se exige que identifiquen los errores, documenten el comportamiento real, protejan la consistencia y demuestren sus medidas de recuperación.

1. **Restablecimiento de entorno:** Limpiar o restablecer el entorno entre escenarios cuando sea necesario para evitar contaminación entre pruebas.
2. **Trazabilidad:** En cada prueba se debe poder rastrear el `correlationId` y los `eventId` involucrados en logs de Java, Python y Go, tablas de PostgreSQL y RabbitMQ Management.
3. **Evidencia reproducible:** Guardar en el repositorio los scripts, colecciones HTTP (Postman/Bruno o equivalente), comandos `grpcurl` (o cliente gRPC) y comandos de consulta a RabbitMQ utilizados.
