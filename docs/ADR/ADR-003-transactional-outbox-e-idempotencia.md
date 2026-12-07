# ADR-003 · Transactional Outbox y Consumidores Idempotentes (`processed_events`)

- **Estado:** Aceptada
- **Fecha:** 2026-12-07
- **Alcance:** Núcleo obligatorio
- **Requisitos / Pruebas relacionadas:** `RF-B5`, `RF-B6`, `RF-C5`, `RF-C6`, `P02`–`P08`

---

## 1. Contexto

En una arquitectura orientada a eventos no existe una transacción distribuida 2PC entre PostgreSQL y RabbitMQ. Si `rides-service` descuenta `available_seats - 1` en PostgreSQL y luego intenta publicar `SeatReserved` en RabbitMQ por separado, una caída del broker (`P08`) o del proceso dejaría el cupo descontado sin evento emitido. Adicionalmente, los reintentos del despachador o de RabbitMQ producen entregas **at-least-once**, por lo que un mismo `eventId` puede llegar más de una vez (`P04`).

## 2. Decisión

1. **Transactional Outbox en `rides-service`:** Guardar el cambio de negocio (`routes`, `ride_requests`) y el registro `PENDING` en `rides_schema.outbox_events` dentro de la **misma transacción ACID**. Un scheduler despacha hacia `carpool.events` con `delivery_mode = 2` y marca `SENT` únicamente tras recibir **Publisher Confirm**.
2. **Consumidores Idempotentes en Java, Python, Go y Rust:** Cada consumidor mantiene una tabla `processed_events(event_id PRIMARY KEY)` en su propio esquema y verifica/inserta el `eventId` dentro de la misma transacción local antes de aplicar el efecto de negocio, ejecutando **ACK manual** después del commit.
3. **Reintentos limitados y DLQ:** Máximo 3 reintentos para fallos transitorios (`P05`); al agotar intentos o ante error permanente (`P06`), enrutar a `*.dlq` y confirmar en la cola principal.

## 3. Alternativas evaluadas

| Alternativa | Ventajas | Desventajas | Motivo de descarte / elección |
| :--- | :--- | :--- | :--- |
| **Outbox + `processed_events` (elegida)** | Atomicidad local sin 2PC; recuperación automática tras caída de RabbitMQ; cero efectos duplicados. | Latencia mínima de polling (500–1000 ms) y limpieza periódica de tablas. | **Elegida:** requisito explícito (`RF-C5`, `RF-C6`) y patrón estándar de consistencia eventual. |
| **Publicación directa post-commit** | Menor código inicial. | Pierde eventos si RabbitMQ está caído o si falla la red justo tras el commit. | **Descartada:** falla en el escenario obligatorio `P08`. |

## 4. Consecuencias y compromisos

- **(+) Positivas:** Sobrevive caídas del broker (`P08`), caídas de consumidores (`P02`/`P03`), entregas duplicadas (`P04`) y mensajes venenosos (`P06`).
- **(-) Compromisos / Riesgos:** Si el despachador publica en RabbitMQ y el contenedor Java cae antes de marcar `SENT`, al reiniciar reenviará el mismo `eventId`. La tabla `processed_events` en los consumidores neutraliza este reenvío duplicado.

## 5. Verificación y evidencia

- `P04`: reenvío manual de `SeatReserved` con mismo `eventId` verificando un único débito en Python.
- `P05` y `P06`: reintentos limitados y enrutamiento hacia `contributions.seat-reserved.dlq`.
- `P08`: RabbitMQ detenido durante reserva (`outbox_events.status = PENDING`) y despacho automático (`SENT`) al reiniciar el broker.
