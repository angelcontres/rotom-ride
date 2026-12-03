# 01. Introducción y Alcance

> **Fuente:** [INDICACIONES.md](../../INDICACIONES.md)

---

## 1.1 El desafío

Hasta ahora han construido servicios capaces de descubrirse, balancear solicitudes, persistir información y recuperarse de respuestas perdidas. El nuevo desafío consiste en resolver:

> **¿Cómo completar un proceso de negocio cuando varios servicios trabajan de forma asíncrona, algunos dejan de responder y utilizan tecnologías diferentes?**

---

## 1.2 Objetivo del reto

Diseñar, implementar y validar experimentalmente una arquitectura distribuida que combine:
1. Comunicación síncrona mediante **REST** y **gRPC**.
2. Comunicación asíncrona mediante **RabbitMQ**.
3. Coordinación de un proceso empresarial con **compensaciones**, preservando los límites funcionales, la propiedad de los datos y la recuperación ante fallos.

> **Nota de evolución:** Este reto no consiste en repetir Eureka ni la actividad de idempotencia. Es la evolución de esos conocimientos hacia sistemas orientados a eventos. La idempotencia y el control de duplicados se aplicarán como conocimiento previo al consumo de mensajes.

---

## 1.3 El problema de negocio: CARBOOK — Biblioteca de Carros Estudiantil

El sistema resuelve la movilidad colaborativa entre estudiantes universitarios mediante un modelo peer-to-peer **sin despachador centralizado**:
- **Estudiantes conductores** con vehículo propio publican su ruta hacia/desde la universidad (origen, destino, vehículo, hora de salida, desvío máximo permitido y cupos disponibles `available_seats`). No existe un despachador que asigne viajes; son los propios estudiantes quienes ofertan su recorrido en la biblioteca.
- **Estudiantes pasajeros** exploran las rutas publicadas y solicitan un cupo indicando su punto de bajada (cerca de su casa) a cambio de un **aporte simbólico** simulado (por ejemplo, entre `$0.75` y `$1.25` USD).

### Proceso distribuido seleccionado y compensación real

El proceso de solicitud de cupo involucra **tres responsabilidades de negocio** diferenciadas, un punto de fallo posterior a una reserva ya persistida y una compensación real sobre la base de datos:

1. **Validación geográfica de cercanía (`route-matcher-service`, Go · gRPC):** Evalúa si el punto de bajada del estudiante pasajero está dentro del radio permitido respecto a la ruta del conductor.
2. **Cotización y débito del aporte simbólico (`contributions-service`, Python · REST + RabbitMQ):** Cotiza el aporte simbólico del tramo (síncrono vía REST) y posteriormente procesa el débito en la billetera estudiantil simulada (asíncrono vía RabbitMQ).
3. **Reserva de cupo y coordinación de Saga (`rides-service`, Java · Spring Boot):** Reserva el cupo descontando `available_seats - 1` en su base de datos y registra de forma atómica el evento `SeatReserved` en su `outbox_events`.
4. **Fallo posterior y compensación real:** Si luego de haberse descontado el cupo (`SEAT_RESERVED`) el servicio en Python rechaza el aporte simbólico simulado (saldo insuficiente o regla de aporte) y publica `ContributionRejected`, `rides-service` consume el evento y ejecuta una **compensación real persistente**: incrementa nuevamente los cupos (`available_seats + 1`) y transiciona la solicitud al estado `CANCELLED_COMPENSATED`.

| Aspecto del reto | Aplicación en el dominio |
| :--- | :--- |
| **Proceso distribuido** | Solicitar cupo → validar cercanía de bajada (gRPC) → cotizar aporte (REST) → reservar cupo (`available_seats - 1`) → procesar aporte simbólico (RabbitMQ) → confirmar viaje y registrar parada. |
| **Fallo tras paso previo** | El aporte simbólico simulado es rechazado (`ContributionRejected`) después de que el cupo ya fue reservado en `rides-service`. |
| **Compensación real** | Devolver el cupo en base de datos (`available_seats + 1`) y marcar la solicitud como `CANCELLED_COMPENSATED` (sin simulaciones en consola). |

### Libertad con responsabilidad
- Las responsabilidades y el proceso son reales dentro del modelo de carpooling estudiantil.
- **No se aceptan** servicios vacíos ni compensaciones simuladas únicamente con mensajes en consola.
- Los aportes simbólicos y billeteras estudiantiles son **operaciones financieras simuladas**.

---

## 1.4 Condiciones y restricciones generales

- Se permite utilizar herramientas de inteligencia artificial como apoyo para aprender, investigar, depurar y desarrollar. El equipo es responsable de comprender, verificar y defender la solución.
- **No se acepta** copiar proyectos completos sin adaptación ni utilizar exclusivamente capturas o videos de terceros como evidencia.
- Es obligatorio integrar **Java, Python y Go** como servicios de negocio funcionales:
  - No se aceptan colas sin consumidores funcionales.
  - No se aceptan servicios ficticios creados para cumplir cantidades.
  - No se aceptan métodos de compensación que no cambien el estado de negocio.
- No es obligatorio utilizar una base de datos física distinta por microservicio; sí es obligatorio **respetar la propiedad de los datos**.
- No se exige incorporar Nginx, Kubernetes, Redis, Keycloak, Kafka, Rust, ni implementar Circuit Breaker completo u observabilidad avanzada. Pueden ampliarse de manera voluntaria, sin sustituir los requisitos obligatorios.
- Si una característica no funciona, debe documentarse honestamente, explicar la limitación y mostrar las pruebas realizadas.

---

## 1.5 Resultado esperado

Al finalizar, el equipo deberá demostrar un sistema distribuido que integra lenguajes y protocolos diferentes, conserva estados, procesa eventos, coordina operaciones y puede recuperarse de fallos parciales sin generar efectos duplicados.

> *El reto no es conectar tres aplicaciones. El reto es demostrar que un proceso de negocio distribuido puede continuar, recuperarse o concluir coherentemente cuando alguna de sus partes falla.*
