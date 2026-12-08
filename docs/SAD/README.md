# Documento de Arquitectura de Software (SAD)

**Proyecto:** Más allá de REST: sistemas distribuidos orientados a eventos  
**Plataforma y dominio:** **CARBOOK** · Biblioteca de Carros Estudiantil (carpooling universitario entre pares, **sin despachador centralizado**)  
**Asignatura:** Aplicaciones Distribuidas — Reto Técnico Integrador  
**Referencias base:** [INDICACIONES.md](../../INDICACIONES.md) · [SRS](../SRS/README.md) · [ADR](../ADR/README.md) · [WIREFRAMES.md](../wireframes/WIREFRAMES.md)

---

## Propósito del SAD

Este Documento de Arquitectura de Software (SAD) traduce la especificación funcional y no funcional del [SRS](../SRS/README.md) en vistas arquitectónicas concretas (modelo C4), diagramas de flujo de la Saga y compensaciones, esquemas de datos aislados, contratos de interoperabilidad (REST, gRPC, RabbitMQ, SSE), topología de despliegue, observabilidad y decisiones arquitectónicas (ADRs).

---

## Núcleo obligatorio vs. Ampliaciones voluntarias

> [!IMPORTANT]
> De acuerdo con [INDICACIONES.md](../../INDICACIONES.md), únicamente **Java (Spring Boot)**, **Python (FastAPI)**, **Go (gRPC)**, **RabbitMQ**, **Spring Cloud Eureka + Gateway**, **PostgreSQL** y **Docker Compose** son obligatorios. Las ampliaciones voluntarias detalladas en este SAD complementan el diagnóstico, la resiliencia y la demostración sin sustituir ni alterar el flujo crítico ni las pruebas `P01`–`P10`.

| Clasificación | Componente / Herramienta | Tecnología | Responsabilidad arquitectónica |
| :--- | :--- | :--- | :--- |
| **Núcleo obligatorio** | **`rides-service`** | Java · Spring Boot | Rutas, cupos disponibles (`available_seats`), coordinador de la Saga, Transactional Outbox y compensación real. |
| **Núcleo obligatorio** | **`contributions-service`** | Python · FastAPI | Cotización REST síncrona (`POST /api/v1/contributions/quote`) y débito/rechazo asíncrono de billeteras estudiantiles vía RabbitMQ. |
| **Núcleo obligatorio** | **`route-matcher-service`** | Go · gRPC | Validación geográfica de cercanía (`EvaluateDropoffProximity`) por gRPC unary y registro asíncrono de paradas confirmadas/canceladas. |
| **Núcleo obligatorio** | **`rabbitmq`** | RabbitMQ | Broker AMQP 0-9-1 con exchange `carpool.events` (`topic`), colas durables, ACK manual, reintentos limitados y colas DLQ. |
| **Núcleo obligatorio** | **`eureka-server` + `api-gateway`** | Spring Cloud | Descubrimiento para `rides-service` y punto de entrada HTTP único hacia Java, Python y extensiones. |
| **Núcleo obligatorio** | **`postgres`** | PostgreSQL | Persistencia con aislamiento lógico estricto por servicio (esquemas y roles separados, cero accesos cruzados). |
| **Núcleo obligatorio** | **`docker-compose.yml`** | Docker Compose | Orquestación reproducible de dependencias y microservicios mediante DNS interno de Compose (sin IPs fijas). |
| **Ampliación voluntaria** | **`audit-stream-service`** | Rust (`tokio` + `lapin` + `sqlx` + `axum`) | Consumidor pasivo universal (`#`) sobre `carpool.events`; persiste línea de tiempo inmutable por `correlationId` y emite stream SSE en vivo hacia la vista `Sistema`. |
| **Ampliación voluntaria** | **`carbook-cli`** *(herramienta local)* | Rust (`clap` + `reqwest` + `tonic` + `lapin`) | CLI de verificación y chaos testing para automatizar `P01`–`P10`, inyectar duplicados (`P04`), forzar DLQ (`P06`) y generar evidencias reproducibles. |
| **Ampliación voluntaria** | **OpenTelemetry + Jaeger** | OTLP (`jaegertracing/all-in-one`) | Trazabilidad distribuida end-to-end (`traceparent`) desde Gateway hasta Java, Go gRPC, Python REST, RabbitMQ y Rust. |
| **Ampliación voluntaria** | **Resilience4j** | Java (`resilience4j-spring-boot3`) | Circuit Breaker y TimeLimiter sobre las llamadas síncronas de `rides-service` hacia Go (gRPC) y Python (REST). |
| **Ampliación voluntaria** | **`carbook-web`** | React + TypeScript + Vite + Nginx (`Leaflet` + SSE) | SPA conectada al `api-gateway` vía reverse proxy Nginx ([ADR-007](../ADR/ADR-007-frontend-react-vite-carbook-web.md)), evolucionada desde el [prototipo web](../prototype/index.html) para demostrar `W01`–`W04` en vivo. |

---

## Estructura del SAD

| Módulo | Contenido principal |
| :--- | :--- |
| [01-vision-y-vistas-c4.md](./01-vision-y-vistas-c4.md) | Drivers arquitectónicos, atributos de calidad, vistas C4 Nivel 1 (Contexto), Nivel 2 (Contenedores) y Nivel 3 (Componentes de `rides-service` y `audit-stream-service`). |
| [02-flujos-saga-y-resiliencia.md](./02-flujos-saga-y-resiliencia.md) | Máquina de estados de la Saga, secuencias completas (`P01` exitoso y `P07` compensación real), Outbox, idempotencia, reintentos, DLQ y resiliencia (`P02`–`P10`). |
| [03-datos-y-contratos.md](./03-datos-y-contratos.md) | Aislamiento por esquemas PostgreSQL, diagrama ERD, contratos REST, contrato `.proto` gRPC, topología RabbitMQ y envolvente JSON de eventos. |
| [04-despliegue-observabilidad-y-seguridad.md](./04-despliegue-observabilidad-y-seguridad.md) | Topología Docker Compose, `.env.example`, propagación de contexto OpenTelemetry + Jaeger, parámetros Resilience4j y estrategia de pruebas con `carbook-cli`. |
| [05-decisiones-arquitectonicas-adr.md](./05-decisiones-arquitectonicas-adr.md) | Resumen e índice hacia el catálogo modular [docs/ADR/README.md](../ADR/README.md) (`ADR-001` a `ADR-007`). |
