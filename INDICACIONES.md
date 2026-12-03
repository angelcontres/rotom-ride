# Aplicaciones Distribuidas · Reto Técnico Integrador

**Más allá de REST: sistemas distribuidos orientados a eventos**  
*Mensajería asíncrona, coordinación de procesos e interoperabilidad Java + Python + Go.*

`Java · Spring Boot` · `Python` · `RabbitMQ` · `Saga` · `Go` · `gRPC` · `Protocol Buffers` · `Docker Compose`

| Equipos | Plazo | Entrega | Evidencia |
| :--- | :--- | :--- | :--- |
| 3 integrantes | 7 días calendario | Un PDF por equipo | GitHub + YouTube |

---

## El desafío

Hasta ahora han construido servicios capaces de descubrirse, balancear solicitudes, persistir información y recuperarse de respuestas perdidas. Ahora deberán resolver un problema distinto: **¿cómo completar un proceso de negocio cuando varios servicios trabajan de forma asíncrona, algunos dejan de responder y utilizan tecnologías diferentes?**

---

## 01. Objetivo del reto

Diseñar, implementar y validar experimentalmente una arquitectura distribuida que combine:
- Comunicación síncrona mediante **REST** y **gRPC**.
- Comunicación asíncrona mediante **RabbitMQ**.
- Coordinación de un proceso empresarial con **compensaciones**, preservando los límites funcionales, la propiedad de los datos y la recuperación ante fallos.

> Este reto no consiste en repetir Eureka ni la actividad de idempotencia. Es la evolución de esos conocimientos hacia sistemas orientados a eventos. La idempotencia y el control de duplicados se aplicarán como conocimiento previo al consumo de mensajes.

---

## 02. El problema de negocio

Cada equipo deberá continuar con el dominio de su proyecto anterior. Si ese dominio no permite definir un proceso distribuido significativo, podrá adaptarlo o proponer otro, explicando la decisión en el `README.md`.

Elijan un proceso que involucre:
1. Al menos **tres responsabilidades de negocio**.
2. Una operación que pueda fallar después de haberse realizado un paso anterior.
3. Una **compensación real** que permita alcanzar un estado coherente.

| Ejemplo de dominio | Proceso distribuido | Compensación posible |
| :--- | :--- | :--- |
| Comercio electrónico | Pedido → reservar inventario → procesar pago. | Liberar inventario si el pago es rechazado. |
| Eventos / turismo | Reserva → confirmar disponibilidad → confirmar compra. | Cancelar la reserva temporal si no se completa la compra. |
| Servicios académicos (simulado) | Solicitud → asignar cupo → validar requisitos. | Liberar cupo si la validación definitiva falla. |
| Logística | Crear envío → asignar recurso → confirmar despacho. | Liberar la asignación si el despacho no puede confirmarse. |

### Libertad con responsabilidad
Los ejemplos son orientativos. El dominio es libre, pero las responsabilidades y el proceso deben ser reales dentro de su modelo. No se aceptan servicios vacíos ni compensaciones simuladas únicamente con mensajes en consola. Las operaciones financieras, si se utilizan, deben ser simuladas.

---

## 03. Arquitectura mínima

| Componente | Cantidad / condición | Responsabilidad |
| :--- | :--- | :--- |
| **Java · Spring Boot** | 1 servicio de negocio (A) | Reutilizar o evolucionar el proyecto Java anterior; capacidades y datos delimitados. |
| **Python · Flask o FastAPI** | 1 servicio de negocio (B) | Exponer una capacidad REST útil; publicar o consumir mensajes RabbitMQ. |
| **Go** | 1 servicio de negocio nuevo | Implementar una responsabilidad útil y exponer al menos una operación gRPC. |
| **RabbitMQ** | 1 broker | Exchange, colas por consumidor y cola de mensajes fallidos (DLQ). |
| **Spring Cloud Eureka + Gateway** | Conservar los existentes | Mantener el punto de entrada HTTP y el descubrimiento de Java mediante Eureka; enrutar hacia Python por nombre de servicio. |
| **Persistencia** | Estado propio por responsabilidad | Conservar el estado de negocio, control de mensajes procesados y outbox. Puede reutilizar PostgreSQL. |
| **Docker Compose** | 1 entorno integrado | Iniciar la solución de forma reproducible, incluyendo RabbitMQ, Python y Go. |

### Arquitectura conceptual de referencia

```text
                    Cliente HTTP
                         │
                         ▼
               Spring Cloud Gateway
  Eureka · descubrimiento de Java | DNS de Compose · Python y Go
                         │
                         ▼
   ┌───────────────────────────────────────────┐
   │        Servicio A · Spring Boot           │ ⇄ REST ⇄ ┌─────────────────────────────┐
   │         Proceso / coordinación            │          │ Servicio B · Python         │
   └───────────────────────────────────────────┘          │ Flask / FastAPI             │
          │                       │                       │ Capacidad de negocio        │
   Java → Go: gRPC (.proto)       │                       └─────────────────────────────┘
          │                       ▼                                      ▲
          │         ┌───────────────────────────┐                        │
          │         │ RabbitMQ ⇄ eventos/cmd    │ ───────────────────────┘
          │         │ Exchange · colas durables │
          │         │ reintentos · DLQ          │
          │         └───────────────────────────┘
          ▼                       ▲
   ┌───────────────────────────────────────────┐
   │             Servicio C · Go               │
   │  Servidor gRPC / productor o consumidor   │
   └───────────────────────────────────────────┘
```

> Cada servicio protege sus datos. El diagrama es conceptual; el equipo debe etiquetar las comunicaciones reales de su solución.

Debe existir una comunicación **REST real entre Java y Python** con una finalidad de negocio distinta de la nueva operación **gRPC**. No deben convertir todas las comunicaciones en eventos ni duplicar una operación sin justificación.

### Alcance de infraestructura
- No se exige volver a implementar el balanceo ni la topología de réplicas PostgreSQL del taller anterior. Si se reutilizan, deben conservarse operativas.
- Eureka y Gateway se mantienen para Java.
- Python y Go pueden localizarse mediante los nombres de servicio de Docker Compose, sin exigir que se registren en Eureka; **no utilicen direcciones IP fijas**.
- Compartir una instancia de base de datos no autoriza a escribir tablas privadas de otro servicio.

---

## 04. Requisitos de implementación

### A. Diseño del dominio, límites y contratos
- Definir las tres capacidades, sus reglas principales, cambios de estado y los datos de los que son autoridad.
- Representar un proceso empresarial con sus pasos, resultado exitoso, resultado fallido y compensación.
- Documentar los contratos REST, de eventos y gRPC; señalar qué comunicación es síncrona y cuál es asíncrona, y justificar su elección.
- Identificar quién coordina el proceso y quién ejecuta cada transición. Evitar accesos directos a bases de datos de otros servicios.

### B. Comunicación asíncrona con RabbitMQ
- Configurar un exchange (`direct` o `topic`) y al menos dos colas de negocio asociadas a consumidores con finalidades diferentes. Documentar routing keys y bindings.
- Publicar al menos dos tipos de eventos de negocio relacionados con el proceso (por ejemplo, `ReservaCreada` y `PagoRechazado`). No se exige utilizar esos nombres.
- Implementar al menos dos consumidores en responsabilidades distintas. Los tres servicios (Java, Python y Go) deben participar como productores o consumidores de mensajes de negocio; al menos uno de los consumidores debe estar implementado en Python.
- Persistir el identificador del evento, tipo, fecha, identificador del proceso (`correlationId`) y los datos mínimos requeridos por el contrato.
- Usar colas durables y mensajes persistentes para el flujo de negocio; confirmar las publicaciones y manejar los fallos de publicación de forma explícita.
- Utilizar ACK después de confirmar el efecto persistente. Ante un fallo transitorio, aplicar un número limitado de reintentos; ante un fallo no recuperable o agotamiento, enviar el mensaje a una DLQ. Evitar bucles infinitos de reencolado.

### C. Consistencia eventual y coordinación (Saga)
- Implementar una Saga por **coreografía** u **orquestación**. Solo una modalidad es obligatoria; explicar por qué se eligió.
- Coordinar al menos tres pasos de negocio realizados por responsabilidades diferenciadas, utilizando mensajería en al menos dos transiciones del proceso.
- Persistir el estado y permitir consultarlo mediante un endpoint o mecanismo equivalente. Deben existir estados intermedios, éxito y fallo/compensación.
- Implementar una compensación de negocio real y persistente. Por ejemplo, liberar un recurso previamente reservado si falla una operación posterior.
- Reutilizar la idempotencia aprendida anteriormente para que la entrega repetida de un mensaje no duplique efectos. No se evaluará como un tema nuevo, sino como una condición de robustez.
- Aplicar **Transactional Outbox** en al menos una publicación crítica: guardar el cambio local y el evento pendiente en la misma transacción; publicar desde un proceso de despacho y marcar el evento como enviado después de recibir confirmación. Documentar qué pasa si se publica pero el proceso cae antes de marcarlo.

> **Precisión conceptual:** Una Saga no es una transacción global de base de datos ni deshace automáticamente todo. Coordina transacciones locales y compensaciones. RabbitMQ y el outbox tampoco garantizan por sí solos procesamiento exactamente una vez: pueden producirse entregas repetidas. Los consumidores deben proteger sus efectos.

### D. Arquitectura políglota e interoperabilidad REST / gRPC
- Implementar el Servicio B en Python (Flask o FastAPI), con una responsabilidad de negocio diferenciada, persistencia cuando corresponda y una operación REST que Java utilice en un flujo real.
- Implementar el nuevo servicio en Go con una responsabilidad de negocio y persistencia cuando corresponda. No basta un servicio que devuelva «hola mundo».
- Definir un contrato `.proto` con al menos una operación unary gRPC, mensajes de solicitud/respuesta y tipos pertinentes.
- Generar clientes/servidores a partir del contrato; implementar el servidor gRPC en Go y un cliente Java real en el servicio Spring Boot.
- Ejecutar una llamada gRPC desde un flujo real del sistema. Debe tener una finalidad distinta de publicar eventos, por ejemplo validar una operación, calcular una condición o consultar un dato requerido.
- Definir un deadline/timeout y gestionar la respuesta cuando Go esté indisponible. No devolver éxito falso.
- Explicar las diferencias observadas entre REST, gRPC y la mensajería asíncrona. No se exige un benchmark de rendimiento ni un cuarto lenguaje: Java, Python y Go son obligatorios.

### E. Despliegue, contratos y trazabilidad
- Entregar un Docker Compose que incluya las dependencias y los servicios necesarios, con instrucciones de inicio y verificación.
- Incluir un archivo de ejemplo de variables de entorno, sin contraseñas reales, tokens ni secretos.
- Registrar identificadores del proceso y de los eventos en los logs de servicios para observar el recorrido de una operación.
- Incluir scripts de pruebas, colección Postman/Bruno o solicitudes equivalentes, y comandos para verificar gRPC y consultar RabbitMQ.
- Documentar los límites y las garantías de la implementación. No se necesita Kubernetes, Redis, Keycloak, Kafka, Rust ni observabilidad avanzada.

---

## 05. Pruebas experimentales obligatorias

Cada equipo deberá ejecutar y documentar todos los siguientes escenarios sobre el sistema en funcionamiento. Se aceptan evidencias de terminal, logs, RabbitMQ Management, consultas de estado, registros de base de datos y pruebas automatizadas. Las capturas de configuración aisladas no sustituyen pruebas funcionales.

| Prueba | Escenario | Qué deben demostrar |
| :--- | :--- | :--- |
| **P01** | Flujo distribuido exitoso | Ejecutar un proceso completo; demostrar la llamada REST Java → Python, las transiciones, eventos, efecto persistido y estado final. |
| **P02** | Consumidor fuera de servicio | Detener un consumidor antes de publicar; observar mensajes pendientes en su cola. |
| **P03** | Recuperación y consistencia eventual | Reiniciar el consumidor y verificar que los mensajes pendientes se procesan y que los estados convergen al resultado esperado. |
| **P04** | Entrega duplicada | Reenviar el mismo evento con el mismo `eventId`; comprobar que un efecto de negocio no se ejecuta dos veces. |
| **P05** | Error transitorio durante el consumo | Provocar un fallo controlado; mostrar reintentos limitados y recuperación cuando desaparezca el fallo. |
| **P06** | Mensaje no procesable | Provocar un fallo permanente; verificar que el mensaje llega a DLQ y no bloquea el resto del flujo. |
| **P07** | Saga y compensación | Forzar el fallo de un paso después de confirmar otro. Comprobar la compensación persistida y el estado final coherente. |
| **P08** | Caída del broker / Outbox | Detener RabbitMQ antes de realizar la transición que genera el evento. Mostrar el cambio local y outbox pendiente; reiniciar broker y comprobar el despacho y procesamiento sin efectos duplicados. |
| **P09** | Java → Go mediante gRPC | Ejecutar una operación real desde Java, demostrar contrato `.proto`, respuesta del servidor Go y uso del resultado. |
| **P10** | Fallo del servicio Go | Detener Go y provocar la llamada gRPC. Verificar deadline/error tratado, estado coherente y recuperación tras reiniciar. |

> **Fallos provocados, resultados medidos:** No se exige que el sistema sobreviva sin ningún error a todas las interrupciones. Se exige que identifiquen los errores, documenten el comportamiento real, protejan la consistencia y demuestren sus medidas de recuperación. Restablezcan el entorno entre escenarios cuando sea necesario.

---

## 06. Organización del trabajo

| Hito sugerido | Trabajo |
| :--- | :--- |
| **Días 1–2 · Diseño** | Dominios, límites, contratos, revisión del código anterior y preparación del entorno. |
| **Días 3–5 · Mensajería** | Java y Python, comunicación REST, RabbitMQ, consumidores, persistencia, ACK, reintentos y DLQ. |
| **Días 6–8 · Integración** | Saga, compensación, outbox y servicio Go con gRPC. |
| **Días 9–10 · Validación** | P01–P10, correcciones, documentación, video y publicación de la entrega. |

La organización interna del equipo es libre. Como orientación, pueden distribuir responsabilidades principales entre servicio Java y coordinación, servicio Python y mensajería, y servicio Go con gRPC. Todos deben contribuir al código, las pruebas, la documentación o integración de forma verificable y comprender el sistema completo.

---

## 07. Entregables y envío en Moodle

**Entrega obligatoria: UN PDF por equipo.**  
Un integrante realizará el envío en Moodle en nombre del equipo. El PDF debe contener los enlaces al repositorio de GitHub y al video de YouTube, además de las evidencias y datos indicados a continuación.

### 1. Documento PDF
- Portada con asignatura, nombre del reto, grupo y nombres completos de los integrantes.
- Enlace accesible al repositorio GitHub con el código completo y el `README.md`.
- Enlace al video en YouTube, público o no listado (no privado), accesible para el docente.
- Diagrama de arquitectura con responsabilidades, protocolos, RabbitMQ y propiedad de datos.
- Tabla resumida P01–P10: resultado esperado, resultado obtenido, evidencia o enlace a la evidencia en el repositorio, y breve conclusión.
- Tabla de participación: integrante, usuario GitHub, responsabilidades, enlaces a commits o pull requests relevantes, y tramo del video donde presenta su contribución.
- Conclusión técnica: qué problemas nuevos observaron y cómo los resolvieron o qué limitaciones quedaron.

### 2. Repositorio GitHub
- Código fuente completo de los tres servicios (Java, Python y Go) y configuración del entorno Docker Compose.
- `README.md` con arquitectura, requisitos, pasos de ejecución, configuración de ejemplo, contratos, procedimiento de pruebas y recuperación.
- Archivos `.proto`, definición de los eventos, configuración RabbitMQ y mecanismos de mensajería.
- Scripts y evidencias de las pruebas P01–P10; colección de solicitudes HTTP y comandos o cliente de pruebas gRPC.
- Historial de trabajo verificable de todos los integrantes (ramas, commits, pull requests y revisiones; no basta añadir los nombres al README).
- Enlace al video de YouTube y tabla de contribuciones. El repositorio debe ser accesible al docente al momento de la revisión.

### 3. Video de YouTube (5 a 8 minutos)
El video será una demostración técnica sobre el sistema en ejecución. Todos los integrantes deben participar con su voz, identificarse y explicar una contribución propia. No se acepta que una sola persona presente todo el proyecto.

| Parte sugerida | Contenido |
| :--- | :--- |
| **0:00–1:00** | Presentación del equipo, dominio y arquitectura. |
| **1:00–3:00** | Demostración del proceso exitoso, REST Java → Python, eventos RabbitMQ y comunicación Java → Go mediante gRPC. |
| **3:00–6:30** | Demostración de recuperación de consumidor, mensaje fallido/DLQ, compensación Saga y outbox o fallo de Go. Seleccionar evidencias representativas sin reemplazar P01–P10 del repositorio. |
| **6:30–8:00** | Conclusiones, limitaciones y contribuciones individuales pendientes de explicar. |

> Los tiempos son orientativos; pueden condensar la demostración sin exceder ocho minutos. Deben utilizar narración propia, logs y resultados legibles, y mostrar los servicios en ejecución. Las pruebas no incluidas en el video deben conservar evidencia reproducible en el repositorio.

**Verificación de participación:** La evaluación es grupal, pero la participación será verificada de forma individual mediante las contribuciones de GitHub, la tabla del PDF y la intervención en el video. El docente podrá solicitar una explicación individual de cualquier parte de la arquitectura. No se exige una entrega adicional por persona.

---

## 08. Rúbrica de evaluación · 100 puntos

| Criterio | Evidencia esperada | Pts |
| :--- | :--- | :---: |
| Diseño y arquitectura | Límites, reglas, autoridad de datos, contratos y justificación de protocolos. | 10 |
| RabbitMQ y mensajería | Publicación, enrutamiento, consumidores reales, ACK y contratos de eventos. | 20 |
| Gestión de fallos en mensajes | Recuperación, reintentos limitados, DLQ y protección de efectos duplicados. | 15 |
| Saga y consistencia eventual | Tres pasos, estados persistidos, convergencia y compensación real. | 20 |
| Transactional Outbox | Cambio local y evento atómicos, despacho confirmado y recuperación tras caída. | 10 |
| Arquitectura políglota y gRPC | Servicio Python integrado mediante REST y RabbitMQ; Go funcional, `.proto`, invocación Java → Go y manejo de indisponibilidad. | 15 |
| Reproducibilidad y participación | P01–P10 documentadas, Compose, PDF, GitHub y video con todos los integrantes. | 10 |
| **TOTAL** | | **100** |

> **Criterio de valoración:** cumplimiento verificable mediante ejecución y evidencia. Una tecnología presente únicamente en una captura, dependencia o contenedor, pero no utilizada en una operación real, no se considera implementada.

---

## 09. Condiciones y restricciones

- Se permite utilizar herramientas de inteligencia artificial como apoyo para aprender, investigar, depurar y desarrollar. El equipo es responsable de comprender, verificar y defender la solución.
- No se acepta copiar proyectos completos sin adaptación ni utilizar exclusivamente capturas o videos de terceros como evidencia.
- Es obligatorio integrar **Java, Python y Go** como servicios de negocio funcionales. No se aceptan colas sin consumidores funcionales, servicios ficticios creados para cumplir cantidades ni métodos de compensación que no cambien el estado de negocio.
- No es obligatorio utilizar una base de datos física distinta por microservicio; sí respetar la propiedad de los datos.
- No se exige incorporar Nginx, Kubernetes, Redis, Keycloak, Kafka, Rust, ni implementar Circuit Breaker completo u observabilidad avanzada. Pueden ampliarse de manera voluntaria, sin sustituir los requisitos obligatorios.
- Si una característica no funciona, debe documentarse honestamente, explicar la limitación y mostrar las pruebas realizadas.

---

## Resultado esperado

Al finalizar, deberán demostrar un sistema distribuido que integra lenguajes y protocolos diferentes, conserva estados, procesa eventos, coordina operaciones y puede recuperarse de fallos parciales sin generar efectos duplicados.

> *El reto no es conectar tres aplicaciones. El reto es demostrar que un proceso de negocio distribuido puede continuar, recuperarse o concluir coherentemente cuando alguna de sus partes falla.*
