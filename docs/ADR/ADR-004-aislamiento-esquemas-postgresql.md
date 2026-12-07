# ADR-004 · Aislamiento lógico por esquemas en PostgreSQL

- **Estado:** Aceptada
- **Fecha:** 2026-12-07
- **Alcance:** Núcleo obligatorio
- **Requisitos / Pruebas relacionadas:** `RF-A1`, `RF-A4`, `RNF-06`, `P01`–`P10`

---

## 1. Contexto

[INDICACIONES.md](../../INDICACIONES.md) establece que cada servicio debe ser autoridad exclusiva de sus datos y prohíbe leer o modificar tablas privadas de otro servicio, aunque permite compartir una misma instancia física de base de datos para simplificar el entorno Docker Compose.

## 2. Decisión

Utilizar una sola instancia `postgres` (`postgres:16-alpine`) dividida en **4 esquemas independientes** y **4 usuarios de base de datos dedicados** con permisos restringidos exclusivamente a su esquema:
- `rides_schema` (`rides_user`) → `rides-service` (Java)
- `contributions_schema` (`contributions_user`) → `contributions-service` (Python)
- `geo_schema` (`geo_user`) → `route-matcher-service` (Go)
- `audit_schema` (`audit_user`) → `audit-stream-service` (Rust · voluntario)

## 3. Alternativas evaluadas

| Alternativa | Ventajas | Desventajas | Motivo de descarte / elección |
| :--- | :--- | :--- | :--- |
| **1 instancia PostgreSQL con 4 esquemas y roles (elegida)** | Bajo consumo de RAM/CPU en Compose; aislamiento de permisos real en el motor; fácil inspección para pruebas. | Punto único de fallo de infraestructura si se cae el contenedor `postgres`. | **Elegida:** cumple `RNF-06` y equilibra reproducibilidad en equipos locales. |
| **4 contenedores PostgreSQL separados** | Aislamiento físico total e independiente ante reinicios. | Cuadruplica consumo de memoria y puertos en desarrollo local. | **Descartada:** innecesario para el alcance del reto. |
| **Un solo esquema compartido (`public`)** | Configuración mínima. | Riesgo alto de consultas cruzadas accidentales que violan la propiedad de datos. | **Descartada:** debilita el límite arquitectónico entre servicios. |

## 4. Consecuencias y compromisos

- **(+) Positivas:** Garantía técnica de cero accesos cruzados entre microservicios mediante roles PostgreSQL.
- **(-) Compromisos:** Requiere un script de inicialización (`init.sql`) que cree los esquemas, roles y `GRANT` mínimos al levantar `postgres`.

## 5. Verificación y evidencia

- Inspección del script de inicialización y prueba de permisos (`psql` por usuario) confirmando que cada servicio solo accede a su propio esquema.
