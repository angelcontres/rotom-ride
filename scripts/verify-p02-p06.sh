#!/usr/bin/env bash
# CBK-22 · Verificación reproducible de P02-P06 (RabbitMQ, recuperación, idempotencia, reintentos y DLQ)
set -euo pipefail

GATEWAY_URL="${GATEWAY_URL:-http://localhost:8080}"
RMQ_API="${RMQ_API:-http://localhost:15672/api}"
RMQ_USER="${RABBITMQ_USER:-carbook_mq}"
RMQ_PASS="${RABBITMQ_PASSWORD:-CHANGE_ME_MQ}"
COMPOSE_CMD=(docker compose --env-file .env.example)

psql_exec() {
  "${COMPOSE_CMD[@]}" exec -T postgres psql -U postgres -d carbook -c "$1"
}

rmq_queue_stats() {
  local queue="$1"
  curl -sf -u "${RMQ_USER}:${RMQ_PASS}" "${RMQ_API}/queues/%2F/${queue}" | python3 -c "import sys,json; q=json.load(sys.stdin); print(json.dumps({'name':q['name'],'messages':q.get('messages',0),'messages_ready':q.get('messages_ready',0),'consumers':q.get('consumers',0)}))"
}

wait_for_status() {
  local request_id="$1"
  local expected="$2"
  for _ in $(seq 1 60); do
    local body status
    body=$(curl -sf "${GATEWAY_URL}/api/v1/ride-requests/${request_id}")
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

echo "=== 0. Esperando api-gateway y restableciendo saldo student-ana=500 ==="
for _ in $(seq 1 45); do
  if curl -sf "${GATEWAY_URL}/api/v1/routes" >/dev/null; then
    break
  fi
  sleep 2
done
psql_exec "UPDATE contributions_schema.student_wallets SET balance_cents = 500 WHERE student_id = 'student-ana';" >/dev/null

ROUTE_JSON=$(curl -sf -X POST "${GATEWAY_URL}/api/v1/routes" -H "Content-Type: application/json" -d '{
  "driverId":"driver-paulo","driverName":"Paulo","vehicleLabel":"Hyundai i10 Gris",
  "originName":"Campus Central","destinationName":"Parque La Carolina",
  "waypoints":[{"name":"Campus Central","lat":-0.198,"lng":-78.498},{"name":"Parque La Carolina","lat":-0.180653,"lng":-78.484863}],
  "endLat":-0.180653,"endLng":-78.484863,"maxDetourMeters":500,
  "contributionCents":100,"totalSeats":5,"departureTime":"19:00"
}')
ROUTE_ID=$(printf '%s' "$ROUTE_JSON" | python3 -c "import sys,json; print(json.load(sys.stdin)['id'])")
echo "ROUTE_ID=${ROUTE_ID}"

echo ""
echo "=== P02 · Consumidor fuera de servicio (contributions-service detenido) ==="
"${COMPOSE_CMD[@]}" --profile app stop contributions-service
# Nota: POST /ride-requests llama /quote sincrono; si contributions-service está detenido,
# publicamos o probamos P02 deteniendo SOLO el consumidor o verificando cola Ready tras encolado:
# Para demostrar P02 sin bloquear /quote, primero verificamos que el endpoint /quote no responde,
# o bien reiniciamos, cotizamos y detenemos antes del consumo — mejor aún: publicamos un evento SeatReserved
# válido a carpool.events con routing_key=ride.seat.reserved mientras contributions-service está detenido.
P02_EVENT_ID=$(cat /proc/sys/kernel/random/uuid)
P02_CORR_ID=$(cat /proc/sys/kernel/random/uuid)
P02_REQ_ID=$(cat /proc/sys/kernel/random/uuid)
curl -sf -u "${RMQ_USER}:${RMQ_PASS}" -H "Content-Type: application/json" -X POST "${RMQ_API}/exchanges/%2F/carpool.events/publish" -d "{
  \"properties\":{\"delivery_mode\":2,\"content_type\":\"application/json\"},
  \"routing_key\":\"ride.seat.reserved\",
  \"payload\":\"{\\\"eventId\\\":\\\"${P02_EVENT_ID}\\\",\\\"eventType\\\":\\\"SeatReserved\\\",\\\"occurredAt\\\":\\\"2026-12-08T15:50:00Z\\\",\\\"correlationId\\\":\\\"${P02_CORR_ID}\\\",\\\"payload\\\":{\\\"requestId\\\":\\\"${P02_REQ_ID}\\\",\\\"routeId\\\":\\\"${ROUTE_ID}\\\",\\\"passengerId\\\":\\\"student-ana\\\",\\\"dropoffLat\\\":-0.1815,\\\"dropoffLng\\\":-78.484863,\\\"amountCents\\\":100,\\\"simulateTransientError\\\":false,\\\"simulatePermanentError\\\":false}}\",
  \"payload_encoding\":\"string\"
}"
echo ""
sleep 2
echo "Estado cola contributions.seat-reserved.q con consumidor detenido (esperado messages_ready >= 1, consumers=0):"
rmq_queue_stats "contributions.seat-reserved.q"

echo ""
echo "=== P03 · Recuperación y consistencia eventual al reiniciar contributions-service ==="
"${COMPOSE_CMD[@]}" --profile app start contributions-service
for _ in $(seq 1 30); do
  if curl -sf "${GATEWAY_URL}/api/v1/wallets/student-ana" >/dev/null 2>&1; then
    break
  fi
  sleep 2
done
sleep 6
echo "Estado cola contributions.seat-reserved.q tras reiniciar (esperado messages_ready=0, consumers>=1):"
rmq_queue_stats "contributions.seat-reserved.q"
psql_exec "SELECT event_id, event_type, processed_at FROM contributions_schema.processed_events WHERE event_id = '${P02_EVENT_ID}';"
psql_exec "SELECT student_id, balance_cents FROM contributions_schema.student_wallets WHERE student_id = 'student-ana';"

echo ""
echo "=== P04 · Entrega duplicada (mismo eventId=${P02_EVENT_ID}, sin doble débito) ==="
curl -sf -u "${RMQ_USER}:${RMQ_PASS}" -H "Content-Type: application/json" -X POST "${RMQ_API}/exchanges/%2F/carpool.events/publish" -d "{
  \"properties\":{\"delivery_mode\":2,\"content_type\":\"application/json\"},
  \"routing_key\":\"ride.seat.reserved\",
  \"payload\":\"{\\\"eventId\\\":\\\"${P02_EVENT_ID}\\\",\\\"eventType\\\":\\\"SeatReserved\\\",\\\"occurredAt\\\":\\\"2026-12-08T15:50:00Z\\\",\\\"correlationId\\\":\\\"${P02_CORR_ID}\\\",\\\"payload\\\":{\\\"requestId\\\":\\\"${P02_REQ_ID}\\\",\\\"routeId\\\":\\\"${ROUTE_ID}\\\",\\\"passengerId\\\":\\\"student-ana\\\",\\\"dropoffLat\\\":-0.1815,\\\"dropoffLng\\\":-78.484863,\\\"amountCents\\\":100,\\\"simulateTransientError\\\":false,\\\"simulatePermanentError\\\":false}}\",
  \"payload_encoding\":\"string\"
}"
echo ""
sleep 2
echo "Saldo student-ana tras duplicado (debe mantenerse igual):"
psql_exec "SELECT student_id, balance_cents FROM contributions_schema.student_wallets WHERE student_id = 'student-ana';"
psql_exec "SELECT count(*) AS contributions_count FROM contributions_schema.contributions WHERE correlation_id = '${P02_CORR_ID}';"

echo ""
echo "=== P05 · Error transitorio durante el consumo (simulateTransientError=true) ==="
P05_POST=$(curl -sf -X POST "${GATEWAY_URL}/api/v1/ride-requests" -H "Content-Type: application/json" \
  -d "{\"routeId\":\"${ROUTE_ID}\",\"passengerId\":\"student-ana\",\"dropoffLat\":-0.1815,\"dropoffLng\":-78.484863,\"simulateTransientError\":true}")
echo "P05 POST 202: ${P05_POST}"
P05_REQ_ID=$(printf '%s' "$P05_POST" | python3 -c "import sys,json; print(json.load(sys.stdin)['requestId'])")
P05_FINAL=$(wait_for_status "$P05_REQ_ID" "CONFIRMED")
echo "P05 GET final tras reintentos (esperado CONFIRMED): ${P05_FINAL}"
psql_exec "SELECT student_id, balance_cents FROM contributions_schema.student_wallets WHERE student_id = 'student-ana';"

echo ""
echo "=== P06 · Mensaje no procesable en DLQ (simulatePermanentError=true + flujo sano posterior) ==="
P06_BAD=$(curl -sf -X POST "${GATEWAY_URL}/api/v1/ride-requests" -H "Content-Type: application/json" \
  -d "{\"routeId\":\"${ROUTE_ID}\",\"passengerId\":\"student-ana\",\"dropoffLat\":-0.1815,\"dropoffLng\":-78.484863,\"simulatePermanentError\":true}")
echo "P06 BAD POST 202: ${P06_BAD}"
sleep 6
echo "Estado DLQ contributions.seat-reserved.dlq (esperado messages >= 1):"
rmq_queue_stats "contributions.seat-reserved.dlq"

P06_GOOD=$(curl -sf -X POST "${GATEWAY_URL}/api/v1/ride-requests" -H "Content-Type: application/json" \
  -d "{\"routeId\":\"${ROUTE_ID}\",\"passengerId\":\"student-ana\",\"dropoffLat\":-0.1815,\"dropoffLng\":-78.484863}")
P06_GOOD_ID=$(printf '%s' "$P06_GOOD" | python3 -c "import sys,json; print(json.load(sys.stdin)['requestId'])")
P06_GOOD_FINAL=$(wait_for_status "$P06_GOOD_ID" "CONFIRMED")
echo "P06 solicitud sana posterior (esperado CONFIRMED): ${P06_GOOD_FINAL}"
