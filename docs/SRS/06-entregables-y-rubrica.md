# 06. Organización, Entregables y Rúbrica

> **Fuente:** [INDICACIONES.md](../../INDICACIONES.md)

---

## 6.1 Organización sugerida del trabajo

| Hito sugerido | Trabajo |
| :--- | :--- |
| **Días 1–2 · Diseño** | Dominios, límites, contratos, revisión del código anterior y preparación del entorno. |
| **Días 3–5 · Mensajería** | Java y Python, comunicación REST, RabbitMQ, consumidores, persistencia, ACK, reintentos y DLQ. |
| **Días 6–8 · Integración** | Saga, compensación, outbox y servicio Go con gRPC. |
| **Días 9–10 · Validación** | P01–P10, correcciones, documentación, video y publicación de la entrega. |

> La organización interna del equipo es libre. Como orientación, pueden distribuir responsabilidades principales entre servicio Java y coordinación, servicio Python y mensajería, y servicio Go con gRPC. Todos deben contribuir al código, las pruebas, la documentación o integración de forma verificable y comprender el sistema completo.

---

## 6.2 Entregables obligatorios y envío en Moodle

**Entrega obligatoria:** **UN PDF por equipo** enviado en Moodle por un integrante en nombre del equipo.

### 1. Documento PDF
- Portada con asignatura, nombre del reto, grupo y nombres completos de los integrantes.
- Enlace accesible al repositorio GitHub con el código completo y el `README.md`.
- Enlace al video en YouTube, **público o no listado** (no privado), accesible para el docente.
- Diagrama de arquitectura con responsabilidades, protocolos, RabbitMQ y propiedad de datos.
- Tabla resumida `P01`–`P10`: resultado esperado, resultado obtenido, evidencia o enlace a la evidencia en el repositorio, y breve conclusión.
- Tabla de participación: integrante, usuario GitHub, responsabilidades, enlaces a commits o pull requests relevantes, y tramo del video donde presenta su contribución.
- Conclusión técnica: qué problemas nuevos observaron y cómo los resolvieron o qué limitaciones quedaron.

### 2. Repositorio GitHub
- Código fuente completo de los tres servicios (Java, Python y Go) y configuración del entorno Docker Compose.
- `README.md` con arquitectura, requisitos, pasos de ejecución, configuración de ejemplo, contratos, procedimiento de pruebas y recuperación.
- Archivos `.proto`, definición de los eventos, configuración RabbitMQ y mecanismos de mensajería.
- Scripts y evidencias de las pruebas `P01`–`P10`; colección de solicitudes HTTP y comandos o cliente de pruebas gRPC.
- Historial de trabajo verificable de todos los integrantes (ramas, commits, pull requests y revisiones; no basta añadir los nombres al README).
- Enlace al video de YouTube y tabla de contribuciones. El repositorio debe ser accesible al docente al momento de la revisión.

### 3. Video de YouTube (5 a 8 minutos)
El video será una demostración técnica sobre el sistema en ejecución. Todos los integrantes deben participar con su voz, identificarse y explicar una contribución propia. No se acepta que una sola persona presente todo el proyecto.

| Parte sugerida | Contenido |
| :--- | :--- |
| **0:00–1:00** | Presentación del equipo, dominio y arquitectura. |
| **1:00–3:00** | Demostración del proceso exitoso, REST Java → Python, eventos RabbitMQ y comunicación Java → Go mediante gRPC. |
| **3:00–6:30** | Demostración de recuperación de consumidor, mensaje fallido/DLQ, compensación Saga y outbox o fallo de Go. Seleccionar evidencias representativas sin reemplazar `P01`–`P10` del repositorio. |
| **6:30–8:00** | Conclusiones, limitaciones y contribuciones individuales pendientes de explicar. |

> Los tiempos son orientativos; pueden condensar la demostración sin exceder **8 minutos**. Deben utilizar narración propia, logs y resultados legibles, y mostrar los servicios en ejecución. Las pruebas no incluidas en el video deben conservar evidencia reproducible en el repositorio.

### Verificación de participación
La evaluación es grupal, pero la participación será verificada de forma individual mediante las contribuciones de GitHub, la tabla del PDF y la intervención en el video. El docente podrá solicitar una explicación individual de cualquier parte de la arquitectura. No se exige una entrega adicional por persona.

---

## 6.3 Rúbrica de evaluación · 100 puntos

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
