---
name: data-validation
description: Reglas universales de doble validación (entrada y servicio) gobernadas por el contrato de datos del SAD, independientes del lenguaje o framework (Java, Python, Go).
---

# Skill: Doble Validación Gobernada por el Contrato de Datos

> Adaptado para CARBOOK/rotom-ride. La fuente de verdad de tipos, longitudes, rangos y nulabilidad es el contrato del SAD: `docs/SAD/03-datos-y-contratos.md` (esquemas PostgreSQL, contratos REST, `.proto` gRPC y envolvente de eventos) y los requisitos de `docs/SRS/03-requisitos-funcionales.md`. Para decisiones de arquitectura que condicionan ese contrato (p. ej. `ADR-004` aislamiento de esquemas, `ADR-003` idempotencia/Outbox) consulta `docs/ADR/`.

## 1. Principio Rector: Doble Validación y Fuente de Verdad Única

- **Fuente de verdad:** Todo contrato de validación nace exclusivamente de los tipos, longitudes, rangos y nulabilidad del contrato de datos (esquemas PostgreSQL, mensajes `.proto`, payloads REST/eventos). Ningún endpoint, formulario ni consumidor inventa reglas distintas.
- **Doble validación obligatoria:**
  1. **Capa de entrada/cliente (Preventiva / UX):** en `carbook-web`/prototipo, bloquea caracteres prohibidos, restringe rangos en controles y muestra mensajes claros antes de la petición HTTP.
  2. **Capa de servicio (Autoritativa / Seguridad):** el servicio dueño del dato (Java, Python o Go) re-valida el 100 % de los campos en su borde de entrada *antes* de tocar su base de datos. Asume que el cliente puede omitirse. Si falla, rechaza con error estructurado por campo (REST `422`; gRPC `INVALID_ARGUMENT`) y no aplica efectos persistentes.
- **Consumidores de mensajes:** un consumidor (p. ej. Go `geo.ride-lifecycle.q` o Python `contributions.seat-reserved.q`) valida el envolvente y el payload del evento antes de procesar; un mensaje inválido va a DLQ (ver `P06`), no a reintento infinito.

## 2. Catálogo de Reglas por Tipo de Dato Semántico

Todo campo debe clasificarse en un tipo semántico y aplicar **exactamente** su patrón en ambas capas.

### A. Texto Alfabético Estricto (nombres de personas)
- Solo letras Unicode (tildes, `ñ`/`Ñ`), espacios simples entre palabras y apóstrofes/guiones opcionales. Sin espacios al inicio/final (`trim`).
- Regex: `^[\p{L}]+(?:[ '\-][\p{L}]+)*$` (o equivalente Unicode en el lenguaje destino).
- Longitud mínima `2`, máximo según el contrato.

### B. Texto Alfanumérico Descriptivo (nombres de rutas, puntos de referencia, motivos)
- Letras Unicode, dígitos, espacios y puntuación básica (`. , - # ( )`).
- Regex: `^[\p{L}0-9\s.,\-#()]+$`

### C. Identificadores y Códigos (IDs de proceso `correlationId`, `eventId`, placas, matrículas)
- Alfanumérico de longitud fija o acotada según contrato. Para IDs técnicos usa UUID v4 (`^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-4[0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$`).
- Trata códigos con ceros a la izquierda siempre como `string`, nunca como entero.

### D. Teléfonos
- Dígitos (`0-9`), opcional `+` inicial y separadores simples. Regex de entrada: `^\+?[0-9\s\-]{7,20}$` (normaliza antes de persistir).

### E. Cantidades y Montos (aportes simbólicos, saldos de billetera, distancias)
- Decimal no negativo (`>= 0`) o estrictamente positivo (`> 0`) según regla de negocio, con la escala de la columna (`DECIMAL(p, s)`). Regex de entrada: `^[0-9]+(\.[0-9]{1,2})?$`.
- Respeta cotas de dominio del contrato (p. ej. aporte dentro de la banda definida). No reemplaces la comprobación de rangos numéricos por solo un regex.

### F. Coordenadas Geográficas (latitud, longitud) — crítico para `route-matcher-service`
- Solo signo (`+`/`-`), dígitos y punto decimal; prohibido cualquier carácter alfabético.
- **Latitud** `[-90.0, 90.0]`: `^[+-]?(?:90(?:\.0+)?|(?:[1-8]?[0-9])(?:\.[0-9]+)?)$`
- **Longitud** `[-180.0, 180.0]`: `^[+-]?(?:180(?:\.0+)?|(?:1[0-7][0-9]|[1-9]?[0-9])(?:\.[0-9]+)?)$`
- Valida también que el par de puntos (ruta vs. bajada) sea coherente antes de calcular proximidad (Haversine en Go, `EvaluateDropoffProximity`).

### G. Enumeraciones de Estado de la Saga
- Los estados (`PENDING_VALIDATION`, `FAILED_VALIDATION`, `SEAT_RESERVED`, `CONFIRMED`, `CANCELLED_COMPENSATED`, etc.) se validan contra el conjunto permitido del contrato; rechaza cualquier valor fuera del enum, no lo coerciones silenciosamente.

## 3. Reglas de Implementación por Capa

### Servicios Java / Python / Go
1. **Esquema de entrada declarativo** alineado 1:1 con las restricciones de la base (`NOT NULL`, `UNIQUE`, `CHECK`, `FK`): `@Valid`/Bean Validation (Java), modelo Pydantic (FastAPI), validación de request (Go gRPC/REST).
2. **Respuesta estandarizada:** REST `422` con `{ "message": "...", "errors": { "campo": ["motivo"] } }`; gRPC `InvalidArgument` con detalle por campo.
3. **Integridad y propiedad de datos:** toda referencia a un recurso de otro servicio se valida contra su contrato; nunca escribas en el esquema de otro servicio.

### Frontend / prototipo (`carbook-web` / `docs/prototype/index.html`)
1. Bloqueo en entrada (`onChange`/`onInput`, `inputMode="decimal"`/`"numeric"`) y `trim()` antes del envío.
2. Validación previa al envío y mapeo de errores `422` del backend a cada campo.

## 4. Checklist antes de cerrar una tarea
- [ ] ¿Tipos, longitudes, obligatoriedad y rangos coinciden con `docs/SAD/03-datos-y-contratos.md`?
- [ ] ¿Las coordenadas rechazan letras y valores fuera de `[-90,90]` / `[-180,180]` en UI y en el servicio?
- [ ] ¿Montos/distancias validan límites numéricos además del formato?
- [ ] ¿Estados de la Saga se validan contra el enum del contrato?
- [ ] ¿Los consumidores validan el evento y enrutan inválidos a DLQ?
- [ ] ¿Existe prueba automatizada que verifica rechazo (`422`/`InvalidArgument`) de entradas inválidas?
