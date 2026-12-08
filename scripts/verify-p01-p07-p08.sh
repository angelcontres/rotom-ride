#!/usr/bin/env bash
# CBK-21 · Verificación reproducible de P01 (Saga exitosa), P07 (Compensación real) y P08 (Outbox con RabbitMQ caído)
set -euo pipefail

GATEWAY_URL="${GATEWAY_URL:-http://localhost:8080}"
COMPOSE_CMD=(docker compose --env-file .env.example)

psql_exec() {
  "${COMPOSE_CMD[@]}" exec -T postgres psql -U postgres -d carbook -c "$1"
}

wait_for_gateway() {
  echo "=== 0. Esperando api-gateway (${GATEWAY_URL}) ==="
  for _ in $(seq 1 60); do
    if curl -sf "${GATEWAY_URL}/api/v1/routes" >/dev/null; then
      return 0
    fi
    sleep 2
  done
  echo "ERROR: api-gateway no respondió a tiempo" >&2
  exit 1
}

wait_for_status() {
  local request_id="$1"
  local expected="$2"
  for _ in $(seq 1 60); do
    local body
    body=$(curl -sf "${GATEWAY_URL}/api/v1/ride-requests/${request_id}")
    local status
    status=$(printf '%s' "$body" | python3 -c "import sys,json; print(json.load(sys.stdin)['status'])")
    if [ "$status" = "$expected" ]; then
      echo "$body"
      return 0
    fi
    sleep 1
  done
  echo "ERROR: requestId=${request_id} no alcanzó estado ${expected}" >&2
  curl -s "${GATEWAY_URL}/api/v1/ride-requests/${request_id}" || true
  exit 1
}

wait_for_gateway

echo "=== Creando ruta base (availableSeats=3, contributionCents=100) ==="
ROUTE_JSON=$(curl -sf -X POST "${GATEWAY_URL}/api/v1/routes" -H "Content-Type: application/json" -d '{
  "driverId":"driver-carlos","driverName":"Carlos","vehicleLabel":"Chevrolet Spark Blanco",
  "originName":"Campus Central","destinationName":"Parque La Carolina",
  "waypoints":[{"name":"Campus Central","lat":-0.198,"lng":-78.498},{"name":"Parque La Carolina","lat":-0.180653,"lng":-78.484863}],
  "endLat":-0.180653,"endLng":-78.484863,"maxDetourMeters":500,
  "contributionCents":100,"totalSeats":3,"departureTime":"18:00"
}')
ROUTE_ID=$(printf '%s' "$ROUTE_JSON" | python3 -c "import sys,json; print(json.load(sys.stdin)['id'])")
echo "ROUTE_ID=${ROUTE_ID}"

echo ""
echo "=== P01 · Flujo distribuido exitoso (student-ana) ==="
P01_POST=$(curl -sf -X POST "${GATEWAY_URL}/api/v1/ride-requests" -H "Content-Type: application/json" \
  -d "{\"routeId\":\"${ROUTE_ID}\",\"passengerId\":\"student-ana\",\"dropoffLat\":-0.1815,\"dropoffLng\":-78.484863}")
echo "P01 POST 202: ${P01_POST}"
P01_REQ_ID=$(printf '%s' "$P01_POST" | python3 -c "import sys,json; print(json.load(sys.stdin)['requestId'])")
P01_CORR_ID=$(printf '%s' "$P01_POST" | python3 -c "import sys,json; print(json.load(sys.stdin)['correlationId'])")
P01_FINAL=$(wait_for_status "$P01_REQ_ID" "CONFIRMED")
echo "P01 GET final: ${P01_FINAL}"
echo "P01 wallet student-ana:"
curl -sf "${GATEWAY_URL}/api/v1/wallets/student-ana"
echo ""

echo ""
echo "=== P07 · Saga y compensación real (student-luis, saldo insuficiente) ==="
P07_POST=$(curl -sf -X POST "${GATEWAY_URL}/api/v1/ride-requests" -H "Content-Type: application/json" \
  -d "{\"routeId\":\"${ROUTE_ID}\",\"passengerId\":\"student-luis\",\"dropoffLat\":-0.1815,\"dropoffLng\":-78.484863}")
echo "P07 POST 202: ${P07_POST}"
P07_REQ_ID=$(printf '%s' "$P07_POST" | python3 -c "import sys,json; print(json.load(sys.stdin)['requestId'])")
P07_CORR_ID=$(printf '%s' "$P07_POST" | python3 -c "import sys,json; print(json.load(sys.stdin)['correlationId'])")
P07_FINAL=$(wait_for_status "$P07_REQ_ID" "CANCELLED_COMPENSATED")
echo "P07 GET final: ${P07_FINAL}"

echo ""
echo "=== P08 · Caída de RabbitMQ y recuperación por Transactional Outbox ==="
"${COMPOSE_CMD[@]}" stop rabbitmq
P08_POST=$(curl -sf -X POST "${GATEWAY_URL}/api/v1/ride-requests" -H "Content-Type: application/json" \
  -d "{\"routeId\":\"${ROUTE_ID}\",\"passengerId\":\"student-ana\",\"dropoffLat\":-0.1815,\"dropoffLng\":-78.484863}")
echo "P08 POST 202 (RabbitMQ detenido): ${P08_POST}"
P08_REQ_ID=$(printf '%s' "$P08_POST" | python3 -c "import sys,json; print(json.load(sys.stdin)['requestId'])")
P08_CORR_ID=$(printf '%s' "$P08_POST" | python3 -c "import sys,json; print(json.load(sys.stdin)['correlationId'])")

echo "P08 outbox_events mientras RabbitMQ está detenido (esperado PENDING):"
psql_exec "SELECT event_id, correlation_id, event_type, status, retry_count, sent_at FROM rides_schema.outbox_events WHERE correlation_id = '${P08_CORR_ID}';"

echo "Reiniciando RabbitMQ..."
"${COMPOSE_CMD[@]}" start rabbitmq
for _ in $(seq 1 45); do
  if "${COMPOSE_CMD[@]}" exec -T rabbitmq rabbitmq-diagnostics -q ping >/dev/null 2>&1; then
    break
  fi
  sleep 2
done
P08_FINAL=$(wait_for_status "$P08_REQ_ID" "CONFIRMED")
echo "P08 GET final tras recuperación: ${P08_FINAL}"

echo ""
echo "=== Verificación SQL consolidada (routes, ride_requests, outbox_events, wallets, confirmed_dropoffs) ==="
psql_exec "SELECT id, available_seats, total_seats FROM rides_schema.routes WHERE id = '${ROUTE_ID}';"
psql_exec "SELECT id, correlation_id, passenger_id, status, failure_reason FROM rides_schema.ride_requests WHERE route_id = '${ROUTE_ID}' ORDER BY created_at;"
psql_exec "SELECT event_id, correlation_id, event_type, status, retry_count, sent_at FROM rides_schema.outbox_events WHERE correlation_id IN ('${P01_CORR_ID}','${P07_CORR_ID}','${P08_CORR_ID}') ORDER BY created_at;"
psql_exec "SELECT student_id, balance_cents FROM contributions_schema.student_wallets WHERE student_id IN ('student-ana','student-luis') ORDER BY student_id;"
psql_exec "SELECT request_id, correlation_id, passenger_id, status FROM geo_schema.confirmed_dropoffs WHERE route_id = '${ROUTE_ID}' ORDER BY updated_at;"
