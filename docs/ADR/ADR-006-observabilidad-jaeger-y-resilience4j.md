# ADR-006 · OpenTelemetry + Jaeger y Resilience4j como ampliaciones de diagnóstico y resiliencia

- **Estado:** Aceptada
- **Fecha:** 2026-12-07
- **Alcance:** Ampliación voluntaria
- **Requisitos / Pruebas relacionadas:** `RF-D6`, `RNF-03`, `RNF-08`, `P01`, `P05`, `P07`, `P08`, `P10`

---

## 1. Contexto

En una arquitectura políglota (Gateway, Java, Python, Go, Rust) combinada con mensajería asíncrona en RabbitMQ, reconstruir la latencia y causalidad de cada salto únicamente leyendo logs separados consume tiempo de depuración y dificulta explicar visualmente los fallos en el video demostrativo. Asimismo, ante caídas sostenidas de `route-matcher-service` (Go), las llamadas síncronas desde Java necesitan aislar fallos repetidos además del `deadline` gRPC.

## 2. Decisión

1. **Observabilidad distribuida (OpenTelemetry + Jaeger):** Propagar W3C `traceparent` junto con `correlationId` a través de HTTP, metadata gRPC y headers AMQP de RabbitMQ, exportando trazas vía OTLP a un contenedor `jaegertracing/all-in-one` (`:4317` / UI `:16686`).
2. **Resiliencia en `rides-service` (Resilience4j):** Aplicar `CircuitBreaker` y `TimeLimiter` (`routeMatcherGrpc` y `contributionsQuoteRest`) sobre las invocaciones síncronas hacia Go y Python.

## 3. Alternativas evaluadas

- **Solo logs en consola (`stdout`):** viable y obligatorio, pero obliga a correlacionar manualmente marcas de tiempo entre 5 contenedores. Se conservan los logs JSON estructurados y se complementan con Jaeger.
- **Stack completo Prometheus + Grafana + Loki + Tempo:** descartado por consumir demasiada RAM y tiempo de configuración para un reto de 7 días.

## 4. Consecuencias y compromisos

- **(+) Positivas:** Grafo visual completo de cada Saga en Jaeger UI y protección ante fallos en cascada cuando Go o Python están indisponibles.
- **(-) Compromisos:** Requiere configurar dependencias OTLP en cada lenguaje y mantener el tratamiento explícito de `503 Service Unavailable` + `FAILED_VALIDATION` sin ocultar errores en `P10`.

## 5. Verificación y evidencia

- Captura de una traza end-to-end en Jaeger UI (`http://localhost:16686`) para `P01` y verificación de apertura/recuperación del Circuit Breaker en `P10`.
