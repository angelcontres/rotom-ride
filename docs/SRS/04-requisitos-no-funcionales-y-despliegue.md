# 04. Requisitos No Funcionales y Despliegue

> **Fuente:** [INDICACIONES.md](../../INDICACIONES.md)

---

## 4.1 Requisitos de despliegue, contratos y trazabilidad (Bloque E)

| ID | Categoría | Requisito | Criterio de cumplimiento |
| :--- | :--- | :--- | :--- |
| **RNF-01** | **Despliegue reproducible** | Entorno Docker Compose unificado | Entregar un `docker-compose.yml` que incluya las dependencias y los tres servicios (`rides-service`, `contributions-service`, `route-matcher-service`), `eureka-server`, `api-gateway`, `rabbitmq`, `postgres` (y opcionalmente la interfaz web ligera conectada al Gateway), con instrucciones claras de inicio y verificación. |
| **RNF-02** | **Gestión de configuración** | Variables de entorno seguras | Incluir un archivo de ejemplo (`.env.example`) con todas las variables requeridas, **sin contraseñas reales, tokens ni secretos**. |
| **RNF-03** | **Trazabilidad** | Correlación en logs | Registrar identificadores del proceso (`correlationId`) y de los eventos (`eventId`) en los logs de los servicios para poder observar el recorrido completo de una operación de extremo a extremo. |
| **RNF-04** | **Verificabilidad** | Scripts y colecciones de prueba | Incluir scripts de pruebas, colección Postman/Bruno o solicitudes equivalentes, además de comandos para verificar gRPC y consultar el estado de colas/exchanges en RabbitMQ. |
| **RNF-05** | **Documentación técnica** | Límites y garantías | Documentar explícitamente los límites y garantías de la implementación (consistencia eventual, entregas al-menos-una-vez, comportamiento ante fallos). |

---

## 4.2 Requisitos de calidad arquitectónica y operativa

| ID | Atributo | Descripción |
| :--- | :--- | :--- |
| **RNF-06** | **Propiedad y aislamiento de datos** | Cada servicio es propietario exclusivo de sus tablas/esquemas. Compartir instancia de PostgreSQL no autoriza consultas o escrituras cruzadas sobre tablas privadas de otro servicio. |
| **RNF-07** | **Descubrimiento sin IPs fijas** | Java mantiene registro en Eureka y exposición vía Spring Cloud Gateway; el Gateway enruta hacia Python por nombre de servicio. Python y Go se resuelven por DNS de Docker Compose sin direcciones IP fijas. |
| **RNF-08** | **Tolerancia a fallos y consistencia** | Ante caídas temporales de un consumidor, del broker RabbitMQ o del servicio Go, el sistema debe evitar estados corruptos o silenciosos, proteger la consistencia y permitir convergencia o compensación tras el reinicio. |
| **RNF-09** | **Honestidad técnica** | Si alguna característica no funciona completamente, debe documentarse con claridad la limitación junto con las pruebas realizadas. |

---

## 4.3 Exclusiones explícitas de alcance

Para mantener el foco en los objetivos del reto, **no se exige**:
- Kubernetes, Nginx, Redis, Keycloak, Kafka ni Rust.
- Circuit Breaker completo ni stacks de observabilidad avanzada.
- Benchmarks comparativos de rendimiento entre protocolos.
- Reimplementar balanceo de carga o topología de réplicas PostgreSQL del taller anterior (si se reutilizan, solo deben conservarse operativas).

> Pueden incorporarse ampliaciones de forma voluntaria, siempre que **no sustituyan** los requisitos obligatorios.
