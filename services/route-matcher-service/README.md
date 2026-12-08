# route-matcher-service (Go · gRPC · RabbitMQ)

Servicio **C** del núcleo obligatorio de **CARBOOK** (`EP-04`: tickets `CBK-14`, `CBK-15`, `CBK-16`).

## Responsabilidades
1. **gRPC Unary (`EvaluateDropoffProximity`, `:9090`):** valida coordenadas (`[-90, 90]`, `[-180, 180]`), UUIDs y `max_detour_meters > 0`, calcula distancia Haversine en metros y persiste la evaluación en `geo_schema.proximity_evaluations`.
2. **Consumidor RabbitMQ (`geo.ride-lifecycle.q`):** consume `RideConfirmed` (`ride.confirmed`) y `RideCancelled` (`ride.cancelled`), garantiza idempotencia con `geo_schema.processed_events`, actualiza `geo_schema.confirmed_dropoffs` (`CONFIRMED` / `CANCELLED`), confirma con ACK manual tras el commit y enruta fallos permanentes o reintentos agotados (`x-retry-count >= 3`) hacia `geo.ride-lifecycle.dlq` (reintentos vía `geo.ride-lifecycle.retry.q` con TTL `2000 ms`).

## Comandos locales

```bash
# Pruebas unitarias
go test -v ./...

# Compilación
go build ./...
```

## Verificación gRPC directa (`P09`)

Con el servicio corriendo en `:9090` (incluye gRPC Server Reflection):

```bash
grpcurl -plaintext -d '{
  "correlation_id": "11111111-1111-4111-8111-111111111111",
  "route_id": "22222222-2222-4222-8222-222222222222",
  "route_end_lat": -0.180653,
  "route_end_lng": -78.484863,
  "dropoff_lat": -0.181500,
  "dropoff_lng": -78.484863,
  "max_detour_meters": 500
}' localhost:9090 routematcher.v1.RouteMatcherService/EvaluateDropoffProximity
```
