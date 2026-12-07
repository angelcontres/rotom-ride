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

### Ampliaciones técnicas voluntarias

> No sustituyen los requisitos obligatorios ni las pruebas `P01`–`P10` definidas en [INDICACIONES.md](./INDICACIONES.md).

| Componente / Herramienta | Tecnología | Función en CARBOOK |
| :--- | :--- | :--- |
| **`audit-stream-service`** | Rust (`tokio` · `lapin` · `sqlx` · `axum`) | Consumidor pasivo (`#`) de `carpool.events`; persiste timeline por `correlationId` y emite stream SSE hacia la vista `Sistema`. |
| **`carbook-cli`** *(local)* | Rust (`clap` · `reqwest` · `tonic` · `lapin`) | CLI de verificación y chaos testing para automatizar `P01`–`P10`, duplicados y DLQ. |
| **OpenTelemetry + Jaeger** | OTLP (`jaegertracing/all-in-one`) | Trazabilidad distribuida end-to-end (`traceparent`) entre Gateway, Java, Go, Python y Rust. |
| **Resilience4j** | Java (`resilience4j-spring-boot3`) | Circuit Breaker y TimeLimiter sobre llamadas síncronas gRPC (Go) y REST (Python). |
| **`carbook-web`** | Nginx + HTML/JS (`Leaflet` + SSE) | Interfaz web conectada al `api-gateway` evolucionada desde el prototipo. |

---

## Documentación y prototipo

| Recurso | Descripción |
| :--- | :--- |
| [INDICACIONES.md](./INDICACIONES.md) | Enunciado completo del reto técnico integrador, pruebas `P01`–`P10` y rúbrica. |
| [docs/SRS/README.md](./docs/SRS/README.md) | Especificación de Requisitos de Software (SRS) dividida por módulos. |
| [docs/SAD/README.md](./docs/SAD/README.md) | Documento de Arquitectura de Software (SAD): vistas C4, flujos Saga, contratos, despliegue y observabilidad. |
| [docs/ADR/README.md](./docs/ADR/README.md) | Registro modular de Decisiones Arquitectónicas (`ADR-001`–`ADR-006` y plantilla). |
| [docs/planificacion/README.md](./docs/planificacion/README.md) | Matriz RACI por épicas y Matriz de Trazabilidad (`CBK-01`–`CBK-24`) para generación de tickets. |
| [docs/wireframes/WIREFRAMES.md](./docs/wireframes/WIREFRAMES.md) | Wireframes y flujos de usuario de CARBOOK (`Cabina`, `Rutas en Mapa`, `Publicar`, `Sistema`). |
| [docs/prototype/index.html](./docs/prototype/index.html) | Prototipo web interactivo (Cabina, mapas oscuros con cálculo de proximidad y simulador Saga/Outbox). |
