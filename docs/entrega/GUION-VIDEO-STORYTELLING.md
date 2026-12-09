# Guion de Video · CARBOOK ("De las 6 PM en el campus a una Saga indestructible")

**Duración objetivo:** `7:30` minutos *(rango permitido: 5:00–8:00 min)*  
**Formato:** Demostración técnica en vivo con enfoque **storytelling** y participación obligatoria de los **3 integrantes con voz propia**.  
**Regla de oro:** Mostrar terminales reales, respuestas HTTP, consultas SQL, RabbitMQ Management y contenedores en ejecución; evitar leer diapositivas estáticas.

---

## Reparto y tiempos

| Tramo | Tiempo | Integrante | Rol | Escenarios mostrados |
| :--- | :---: | :--- | :--- | :--- |
| **Acto 1** | `0:00–1:00` | **Carlos Fernando Patiño García** (`@carlosfernandev`) | Dev 1 | Contexto, problema real y arquitectura políglota |
| **Acto 2** | `1:00–3:00` | **Carlos Fernando Patiño García** (`@carlosfernandev`) | Dev 1 | `P01` (flujo exitoso) + `P08` (caída de RabbitMQ / Outbox) |
| **Acto 3** | `3:00–5:00` | **Paulo** (`@Soulsilver-awsd`) | Dev 2 | `P07` (compensación real) + `P04`/`P05`/`P06` (idempotencia, retry, DLQ) + Portal `carbook-web` (`P11`) y concurrencia `P13` |
| **Acto 4** | `5:00–7:30` | **Ángel Alejandro Villón Panimboza** (`@angelcontres`) | Dev 3 | `P09`/`P10` (Go gRPC, deadline 2s, `503` y recuperación) + Rust/Jaeger + Panel de monitoreo y fallo en paralelo (`P15`) + cierre |

---

## Acto 1 · El problema de las 6:00 PM (`0:00–1:00`)
**Voz:** Carlos (`@carlosfernandev`)  
**En pantalla:** `docker compose --env-file .env.example --profile app ps` mostrando los 8 contenedores arriba + diagrama de arquitectura del `README.md`.

> **Guion:**  
> *"Son las seis de la tarde saliendo de la universidad. Mateo publica su carro en CARBOOK con tres cupos libres rumbo al Parque La Carolina. Ana y Luis necesitan volver a casa. Si construyéramos esto como un monolito o encadenando peticiones REST síncronas, bastaría con que falle el cobro o se caiga el broker a mitad del camino para terminar con cupos fantasma o cobros sin asiento.*  
> *Hola, soy Carlos Fernando Patiño, Dev 1 del equipo junto a Paulo y Ángel. Para resolver esto diseñamos CARBOOK más allá de REST: una arquitectura políglota con Java 21 como orquestador Saga, Python FastAPI para billeteras, Go con gRPC para proximidad geográfica, RabbitMQ como bus de eventos, cuatro esquemas PostgreSQL completamente aislados y trazabilidad distribuida en Rust y Jaeger."*

---

## Acto 2 · La reserva perfecta y la promesa que sobrevive al apagón (`1:00–3:00`)
**Voz:** Carlos (`@carlosfernandev`)  
**En pantalla:** Terminal ejecutando `POST /api/v1/routes` y `POST /api/v1/ride-requests` para `student-ana`, consulta `GET /api/v1/ride-requests/{id}`, luego `docker compose stop rabbitmq`, nuevo `POST`, consulta SQL a `rides_schema.outbox_events` (`PENDING`), y `docker compose start rabbitmq` hasta `SENT` / `CONFIRMED`.

> **Guion:**  
> *"Veamos primero a Ana pidiendo un cupo (`P01`). Su solicitud entra por el `api-gateway` en el puerto 8080 hacia `rides-service` en Java. En menos de cien milisegundos, Java valida por gRPC con Go que la parada de Ana esté a 94 metros del destino —dentro de los 500 metros permitidos— y cotiza 100 centavos con Python por REST. En una sola transacción ACID, Java descuenta el cupo y guarda el evento `SeatReserved` en `outbox_events`. Segundos después, `GET /api/v1/ride-requests` ya muestra estado `CONFIRMED` y el saldo de Ana bajó de 500 a 400 centavos.*  
> *Pero ¿qué pasa si justo en ese momento se apaga RabbitMQ (`P08`)? Detenemos el contenedor del broker y volvemos a pedir un cupo. La API no se cae: responde `202 SEAT_RESERVED` porque el cupo y el evento quedaron sellados en la misma transacción de PostgreSQL. Al consultar `rides_schema.outbox_events`, vemos el registro en estado `PENDING`. En cuanto reiniciamos RabbitMQ, el `OutboxDispatcher` detecta la conexión, publica con `delivery_mode = 2` y espera el Publisher Confirm del broker antes de marcarlo `SENT`, cerrando la Saga en `CONFIRMED` sin perder ni duplicar mensajes."*

---

## Acto 3 · Cuando no alcanza el saldo y cuando la cola recibe ruido (`3:00–5:00`)
**Voz:** Paulo (`@Soulsilver-awsd`)  
**En pantalla:** Terminal ejecutando `POST /api/v1/ride-requests` para `student-luis` (`P07`), `GET /api/v1/ride-requests/{id}` (`CANCELLED_COMPENSATED`), consulta SQL `available_seats` recuperado; luego `simulateTransientError=true` (`P05`) con logs de reintentos y `simulatePermanentError=true` (`P06`) mostrando `contributions.seat-reserved.dlq` en RabbitMQ Management (`:15672`).

> **Guion:**  
> *"Hola, soy Paulo, Dev 2, encargado de `contributions-service` en Python y la topología de RabbitMQ. Ahora es el turno de Luis (`P07`), que solo tiene 50 centavos en su billetera. Como la validación inicial de ruta es correcta, Java reserva temporalmente el cupo (`SEAT_RESERVED`) y emite `SeatReserved`. Cuando mi consumidor en Python lee `contributions.seat-reserved.q`, verifica en PostgreSQL que Luis no tiene saldo suficiente y publica `ContributionRejected`. Inmediatamente, el consumidor de Java ejecuta la compensación real: devuelve el cupo con `available_seats + 1`, cambia la solicitud a `CANCELLED_COMPENSATED` y emite `RideCancelled`.*  
> *Además, protegimos el consumidor contra fallos reales (`P04`–`P06`): si enviamos un fallo transitorio (`simulateTransientError=true`), Python lo redirige a `contributions.seat-reserved.retry.q` con TTL de 2 segundos y lo recupera al tercer intento. Si llega un mensaje corrupto o permanente (`simulatePermanentError=true`), hace `NACK` sin requeue hacia `contributions.seat-reserved.dlq` sin frenar los viajes válidos. Y si llega un evento duplicado con el mismo `eventId`, nuestra tabla `processed_events` garantiza cero cobros dobles."*
>
> *(En la pantalla del Portal `carbook-web`:)* *"Y todo esto se puede seguir desde el navegador (`P11`): la Cabina muestra el historial persistido de Ana —pendientes, completadas, fallidas y compensadas— recuperado desde el backend aunque recarguemos la página; y si lanzamos seis solicitudes a la vez sobre dos cupos (`P13`), entran exactamente dos y el resto recibe `409`, sin sobreventa."*

---

## Acto 4 · Cuando el GPS cae, la observabilidad habla y cierre (`5:00–7:30`)
**Voz:** Ángel (`@angelcontres`)  
**En pantalla:** `grpcurl` directo (`P09`), `docker compose stop route-matcher-service` + `POST /api/v1/ride-requests` devolviendo `503` (`P10`) + `available_seats` intacto + `start route-matcher-service` recuperando `202`/`CONFIRMED`; luego Jaeger UI (`:16686`) o `audit-stream-service` mostrando la traza completa.

> **Guion:**  
> *"Hola, soy Ángel Villón, Dev 3, responsable de `route-matcher-service` en Go, los contratos `.proto` y la observabilidad. Aquí vemos el contrato gRPC `EvaluateDropoffProximity` respondiendo con `grpcurl` mediante server reflection (`P09`): 94 metros dentro de rango, 5.5 kilómetros fuera de rango con `422`.*  
> *Ahora probamos el escenario crítico `P10`: detenemos el contenedor de Go. Al enviar una solicitud de viaje, Java respeta el deadline gRPC de 2000 milisegundos y el Circuit Breaker de Resilience4j, responde `503 Service Unavailable`, registra `FAILED_VALIDATION` y deja los cupos intactos. Al reiniciar Go, el sistema vuelve a confirmar viajes de inmediato.*  
> *Por último, cada salto HTTP, gRPC y RabbitMQ propaga `correlationId` y `traceparent`, capturados por nuestro servicio en Rust (`audit-stream-service`) y visualizados de punta a punta en Jaeger. En el Panel de monitoreo vemos la disponibilidad real de los cinco servicios con sus latencias: si detenemos `contributions-service` en pleno vuelo (`P15`), el panel lo muestra en `DOWN`, las solicitudes responden `503` sin ningún éxito falso y, al reiniciarlo, el sistema converge de nuevo a `CONFIRMED` de forma automática.*  
> *En conclusión, separar fronteras de datos por esquema, combinar gRPC/REST en el borde síncrono y blindar la consistencia eventual con Outbox, compensación real y DLQ nos permitió construir un sistema resiliente incluso cuando sus piezas caen. Todo el código, scripts reproducibles y evidencias `P01`–`P15` están en el repositorio. Muchas gracias."*
