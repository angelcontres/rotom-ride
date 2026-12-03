# Especificación de Requisitos de Software (SRS)

**Proyecto:** Más allá de REST: sistemas distribuidos orientados a eventos  
**Plataforma y dominio:** **CARBOOK** · Carpooling Universitario (*Biblioteca de Carros Estudiantil*, sin despachador centralizado)  
**Asignatura:** Aplicaciones Distribuidas — Reto Técnico Integrador  
**Documento fuente:** [INDICACIONES.md](../../INDICACIONES.md)

---

## Servicios del dominio

| Servicio | Tecnología | Responsabilidad principal |
| :--- | :--- | :--- |
| **`rides-service`** | Java · Spring Boot | Publicación de rutas y cupos de estudiantes conductores, gestión de solicitudes de cupo, coordinación de la Saga, Transactional Outbox y compensación de cupos. |
| **`contributions-service`** | Python · FastAPI | Cotización REST del aporte simbólico estudiantil y procesamiento asíncrono de débito/validación sobre billeteras estudiantiles simuladas vía RabbitMQ. |
| **`route-matcher-service`** | Go · gRPC | Evaluación geográfica de proximidad entre la ruta publicada y el punto de bajada del pasajero (gRPC unary), además de registro asíncrono de paradas confirmadas/canceladas. |

---

## Estructura del SRS

| Archivo | Contenido principal |
| :--- | :--- |
| [01-introduccion-y-alcance.md](./01-introduccion-y-alcance.md) | Desafío, objetivo del reto, problema de negocio (carpooling universitario), condiciones/restricciones y resultado esperado. |
| [02-arquitectura-y-componentes.md](./02-arquitectura-y-componentes.md) | Arquitectura del sistema, diagrama etiquetado de servicios y protocolos, matriz de autoridad/propiedad de datos y alcance de infraestructura. |
| [03-requisitos-funcionales.md](./03-requisitos-funcionales.md) | Requisitos funcionales trazables (`RF-A*`, `RF-B*`, `RF-C*`, `RF-D*`) y contratos concretos (REST, RabbitMQ, Saga/Outbox y `.proto` gRPC). |
| [04-requisitos-no-funcionales-y-despliegue.md](./04-requisitos-no-funcionales-y-despliegue.md) | Requisitos no funcionales (`RNF-*`), despliegue con Docker Compose, trazabilidad, propiedad de datos, límites y exclusiones. |
| [05-plan-de-pruebas.md](./05-plan-de-pruebas.md) | Matriz y detalle de las 10 pruebas experimentales obligatorias (`P01`–`P10`) aterrizadas al flujo de carpooling universitario. |
| [06-entregables-y-rubrica.md](./06-entregables-y-rubrica.md) | Organización del trabajo por hitos, entregables (PDF, GitHub, YouTube), verificación de participación y rúbrica de 100 puntos. |

---

## Diseño visual y prototipo

| Recurso | Descripción |
| :--- | :--- |
| [WIREFRAMES.md](../wireframes/WIREFRAMES.md) | Wireframes ASCII de baja fidelidad (`W01`–`W04`), mapa de navegación y mapeo con contratos del SRS. |
| [prototype/index.html](../prototype/index.html) | Prototipo web interactivo autocontenido (publicar rutas, solicitar cupo, compensación Saga, simulación de caída Go gRPC `P10` y caída RabbitMQ/Outbox `P08`). |

---

## Ficha rápida del reto

| Parámetro | Valor |
| :--- | :--- |
| **Stack obligatorio** | Java (Spring Boot), Python (FastAPI), Go, RabbitMQ, gRPC (Protocol Buffers), Docker Compose |
| **Equipos** | 3 integrantes |
| **Plazo** | 7 días calendario |
| **Entrega** | Un PDF por equipo (en Moodle) con enlaces a GitHub y YouTube |
