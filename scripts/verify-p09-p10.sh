#!/usr/bin/env bash
# CBK-23 · Verificación reproducible de P09 (Java -> Go gRPC) y P10 (Fallo Go y recuperación)
set -euo pipefail

GATEWAY_URL="${GATEWAY_URL:-http://localhost:8080}"
GRPC_TARGET="${GRPC_TARGET:-localhost:9090}"

echo "=== 0. Esperando api-gateway ==="
for _ in $(seq 1 45); do
  if curl -sf "${GATEWAY_URL}/api/v1/routes" >/dev/null; then
    break
  fi
  sleep 2
done

run_grpcurl() {
  local payload="$1"
  if command -v grpcurl >/dev/null 2>&1; then
    grpcurl -plaintext -d "${payload}" "${GRPC_TARGET}" routematcher.v1.RouteMatcherService/EvaluateDropoffProximity
  else
    docker run --rm --network carbook_carbook-net fullstorydev/grpcurl:latest \
      -plaintext -d "${payload}" route-matcher-service:9090 \
      routematcher.v1.RouteMatcherService/EvaluateDropoffProximity
  fi
}

echo "=== P09-A · Llamadas directas gRPC ==="
CORR_ID="$(cat /proc/sys/kernel/random/uuid 2>/dev/null || uuidgen)"
ROUTE_ID="$(cat /proc/sys/kernel/random/uuid 2>/dev/null || uuidgen)"
run_grpcurl "{\"correlation_id\":\"${CORR_ID}\",\"route_id\":\"${ROUTE_ID}\",\"route_end_lat\":-0.180653,\"route_end_lng\":-78.484863,\"dropoff_lat\":-0.1815,\"dropoff_lng\":-78.484863,\"max_detour_meters\":500}"
run_grpcurl "{\"correlation_id\":\"${CORR_ID}\",\"route_id\":\"${ROUTE_ID}\",\"route_end_lat\":-0.180653,\"route_end_lng\":-78.484863,\"dropoff_lat\":-0.230653,\"dropoff_lng\":-78.484863,\"max_detour_meters\":500}"

echo "=== P09-B · Flujo Java -> Go vía Gateway ==="
ROUTE_JSON=$(curl -sf -X POST "${GATEWAY_URL}/api/v1/routes" -H "Content-Type: application/json" -d '{
  "driverId":"driver-mateo","driverName":"Mateo","vehicleLabel":"Kia Picanto Gris",
  "originName":"Campus Central","destinationName":"Parque La Carolina",
  "waypoints":[{"name":"Campus Central","lat":-0.198,"lng":-78.498},{"name":"Parque La Carolina","lat":-0.180653,"lng":-78.484863}],
  "endLat":-0.180653,"endLng":-78.484863,"maxDetourMeters":500,
  "contributionCents":100,"totalSeats":3,"departureTime":"17:30"
}')
CREATED_ROUTE_ID=$(printf '%s' "$ROUTE_JSON" | python3 -c "import sys,json; print(json.load(sys.stdin)['id'])")
echo "Ruta creada: ${CREATED_ROUTE_ID}"

REQ_OK=$(curl -s -w "\n%{http_code}" -X POST "${GATEWAY_URL}/api/v1/ride-requests" -H "Content-Type: application/json" \
  -d "{\"routeId\":\"${CREATED_ROUTE_ID}\",\"passengerId\":\"student-ana\",\"dropoffLat\":-0.1815,\"dropoffLng\":-78.484863}")
echo "Dentro de rango: ${REQ_OK}"

REQ_FAR=$(curl -s -w "\n%{http_code}" -X POST "${GATEWAY_URL}/api/v1/ride-requests" -H "Content-Type: application/json" \
  -d "{\"routeId\":\"${CREATED_ROUTE_ID}\",\"passengerId\":\"student-ana\",\"dropoffLat\":-0.230653,\"dropoffLng\":-78.484863}")
echo "Fuera de rango (esperado 422): ${REQ_FAR}"

echo "=== P10 · Detener Go, verificar 503 y recuperar ==="
docker compose --env-file .env.example --profile app stop route-matcher-service
REQ_DOWN=$(curl -s -w "\n%{http_code}" -X POST "${GATEWAY_URL}/api/v1/ride-requests" -H "Content-Type: application/json" \
  -d "{\"routeId\":\"${CREATED_ROUTE_ID}\",\"passengerId\":\"student-ana\",\"dropoffLat\":-0.1815,\"dropoffLng\":-78.484863}")
echo "Con Go caído (esperado 503): ${REQ_DOWN}"

docker compose --env-file .env.example --profile app start route-matcher-service
sleep 5
REQ_REC=$(curl -s -w "\n%{http_code}" -X POST "${GATEWAY_URL}/api/v1/ride-requests" -H "Content-Type: application/json" \
  -d "{\"routeId\":\"${CREATED_ROUTE_ID}\",\"passengerId\":\"student-ana\",\"dropoffLat\":-0.1815,\"dropoffLng\":-78.484863}")
echo "Recuperación (esperado 202): ${REQ_REC}"
