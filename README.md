# Rotom Ride · CARBOOK (Biblioteca de Carros Estudiantil)

> **Más allá de REST: sistemas distribuidos orientados a eventos**  
> Mensajería asíncrona, coordinación de procesos e interoperabilidad **Java + Python + Go**.

Plataforma de movilidad colaborativa universitaria entre pares (**sin despachador centralizado**): estudiantes conductores publican su trayecto y cupos disponibles, y otros estudiantes solicitan un cupo cerca de su casa a cambio de un aporte simbólico simulado.

---

## Arquitectura del sistema

| Servicio | Tecnología | Responsabilidad |
| :--- | :--- | :--- |
| **`rides-service`** | Java · Spring Boot | Rutas, cupos disponibles, coordinación de la Saga, Transactional Outbox y compensación real. |
| **`contributions-service`** | Python · FastAPI | Cotización REST del aporte simbólico y procesamiento asíncrono de billeteras estudiantiles vía RabbitMQ. |
| **`route-matcher-service`** | Go · gRPC | Validación geográfica de proximidad (gRPC unary) y registro asíncrono de paradas confirmadas/canceladas. |
| **`rabbitmq`** | RabbitMQ | Exchange `carpool.events` (`topic`), colas durables, ACK manual, reintentos limitados y DLQ. |
| **`eureka-server` + `api-gateway`** | Spring Cloud | Descubrimiento para Java y punto de entrada HTTP único. |

---

## Documentación y prototipo

| Recurso | Descripción |
| :--- | :--- |
| [INDICACIONES.md](./INDICACIONES.md) | Enunciado completo del reto técnico integrador, pruebas `P01`–`P10` y rúbrica. |
| [docs/SRS/README.md](./docs/SRS/README.md) | Especificación de Requisitos de Software (SRS) dividida por módulos. |
| [docs/wireframes/WIREFRAMES.md](./docs/wireframes/WIREFRAMES.md) | Wireframes y flujos de usuario de CARBOOK (`Cabina`, `Rutas en Mapa`, `Publicar`, `Sistema`). |
| [docs/prototype/index.html](./docs/prototype/index.html) | Prototipo web interactivo (Cabina, mapas oscuros con cálculo de proximidad y simulador Saga/Outbox). |
