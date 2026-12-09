#!/usr/bin/env bash
# CBK-28 · Verificación reproducible de P13 (concurrencia >=3) y P15 (fallo en paralelo)
# Requisitos: stack arriba con --profile app, curl, python3 (parseo JSON), docker compose.
# Opcional: playwright+firefox para capturas del Panel (se omiten si no están).
set -uo pipefail

GATEWAY_URL="${GATEWAY_URL:-http://localhost:8080}"
WEB_URL="${WEB_URL:-http://localhost:3000}"
PASS=0; FAIL=0
check() { # check <test> <descripcion> <ok:0|1> [detalle]
  if [ "$3" = "1" ]; then PASS=$((PASS+1)); echo "[PASS] $1 · $2 ${4:-}";
  else FAIL=$((FAIL+1)); echo "[FAIL] $1 · $2 ${4:-}"; fi
}
psql_at() {
  docker compose --env-file .env.example --profile app exec -T postgres \
    psql -U postgres -d carbook -At -F "|" -c "$1"
}
cleanup() { docker compose --env-file .env.example --profile app up -d contributions-service >/dev/null 2>&1 || true; }
trap cleanup EXIT

echo "=== 0. Precondiciones ==="
for _ in $(seq 1 30); do
  curl -sf "${GATEWAY_URL}/api/v1/routes" >/dev/null && break || sleep 2
done
curl -sf "${GATEWAY_URL}/api/v1/routes" >/dev/null
check "P13" "gateway responde" $([ $? -eq 0 ] && echo 1 || echo 0)
# Precondición de entorno local: saldo semilla (las corridas previas agotan la billetera persistida).
psql_at "UPDATE contributions_schema.student_wallets SET balance_cents=500 WHERE student_id='student-ana';" >/dev/null
balance_before=$(psql_at "SELECT balance_cents FROM contributions_schema.student_wallets WHERE student_id='student-ana';")
echo "saldo student-ana antes: $balance_before"

SUFFIX=$(date +%s | tail -c 7)
DRIVER_NAME="Paulo $(echo "$SUFFIX" | tr '0-9' 'a-j')"
create_route() { # create_route <seats>
  curl -s -X POST "${GATEWAY_URL}/api/v1/routes" -H 'Content-Type: application/json' -d "{
    \"driverId\": \"driver-cbk28-$SUFFIX-$1\", \"driverName\": \"$DRIVER_NAME\",
    \"vehicleLabel\": \"Kia Rio CBK28\", \"originName\": \"Campus Central\",
    \"destinationName\": \"Parque La Carolina\",
    \"waypoints\": [{\"name\": \"Puerta principal\", \"lat\": -0.1845, \"lng\": -78.484}],
    \"endLat\": -0.1845, \"endLng\": -78.484, \"maxDetourMeters\": 500,
    \"contributionCents\": 100, \"totalSeats\": $1, \"departureTime\": \"17:30\"}"
}
post_ride() { # post_ride <routeId> <outfile> -> http code
  curl -s -o "$2" -w "%{http_code}" -X POST "${GATEWAY_URL}/api/v1/ride-requests" \
    -H 'Content-Type: application/json' -d "{
      \"routeId\": \"$1\", \"passengerId\": \"student-ana\",
      \"dropoffLat\": -0.1845, \"dropoffLng\": -78.484,
      \"simulateTransientError\": false, \"simulatePermanentError\": false}"
}
overview_field() { # overview_field <python-expr-sobre-d>
  curl -s "${GATEWAY_URL}/api/v1/monitoring/overview" | python3 -c "import sys,json; d=json.load(sys.stdin); print($1)"
}

echo; echo "=== P13 · Concurrencia >=3 sobre recurso limitado ==="
ROUTE13=$(create_route 2 | python3 -c "import sys,json; print(json.load(sys.stdin)['id'])")
echo "ruta P13: $ROUTE13 (available_seats=2)"
TMP=$(mktemp -d)
for i in 1 2 3 4 5 6; do post_ride "$ROUTE13" "$TMP/p13-$i.json" > "$TMP/p13-$i.code" & done; wait
C202=$(grep -l '^202$' "$TMP"/*.code | wc -l); C409=$(grep -l '^409$' "$TMP"/*.code | wc -l)
echo "respuestas: 202=$C202 409=$C409 ($(cat "$TMP"/*.code | sort | tr '\n' ' '))"
check "P13" "exactamente 2x202 y 4x409" $([ "$C202" = 2 ] && [ "$C409" = 4 ] && echo 1 || echo 0) "202=$C202 409=$C409"
sleep 5
SEATS=$(psql_at "SELECT available_seats FROM rides_schema.routes WHERE id='$ROUTE13';")
check "P13" "available_seats >= 0 (queda en 0)" $([ "${SEATS:-x}" -ge 0 ] 2>/dev/null && [ "$SEATS" = "0" ] && echo 1 || echo 0) "seats=$SEATS"
CONF=$(psql_at "SELECT count(*) FROM rides_schema.ride_requests WHERE route_id='$ROUTE13' AND status IN ('SEAT_RESERVED','CONFIRMED');")
check "P13" "reservas exitosas <= cupos (sin sobreventa)" "$([ "$CONF" = "2" ] && echo 1 || echo 0)" "exitosas=$CONF"
BALNow=$(psql_at "SELECT balance_cents FROM contributions_schema.student_wallets WHERE student_id='student-ana';")
check "P13" "cero debitos duplicados (delta = 2 x \$1.00)" "$([ "$BALNow" = "$((balance_before-200))" ] && echo 1 || echo 0)" "$balance_before -> $BALNow"
for i in 1 2 3 4 5 6; do grep -q '^202$' "$TMP/p13-$i.code" && echo "  202: $(cat "$TMP/p13-$i.json")"; done

echo; echo "=== P15 · Fallo en paralelo (contributions caido) ==="
ROUTE15=$(create_route 3 | python3 -c "import sys,json; print(json.load(sys.stdin)['id'])")
echo "ruta P15: $ROUTE15 (available_seats=3)"
docker compose --env-file .env.example --profile app stop contributions-service >/dev/null
sleep 3
DOWN=$(overview_field "[s['status'] for s in d['services'] if s['name']=='contributions-service'][0]")
check "P15" "Panel/overview: contributions-service DOWN" "$([ "$DOWN" = "DOWN" ] && echo 1 || echo 0)" "status=$DOWN queuesReady=$(overview_field "d['queuesReady']") dlq=$(overview_field "d['dlqMessages']")"

if python3 -c "import playwright" >/dev/null 2>&1 && [ "${SKIP_SCREENSHOT:-0}" != "1" ]; then
  python3 - <<'PY' || true
from playwright.sync_api import sync_playwright
with sync_playwright() as p:
    b = p.firefox.launch(); page = b.new_page()
    page.goto("http://localhost:3000/#/sistema", wait_until="networkidle", timeout=30000)
    page.wait_for_selector("text=Monitoreo real", timeout=15000)
    page.wait_for_timeout(2500)
    page.screenshot(path="/tmp/opencode/cbk28-p15-panel-down.png")
    print("captura panel DOWN guardada en /tmp/opencode/cbk28-p15-panel-down.png")
    b.close()
PY
fi

for i in 1 2 3; do post_ride "$ROUTE15" "$TMP/p15-$i.json" > "$TMP/p15-$i.code" & done; wait
P15CODES=$(cat "$TMP"/p15-*.code | sort | tr '\n' ' ')
echo "respuestas durante el corte: $P15CODES"
check "P15" "sin exito prematuro ni 202 durante el corte" "$(grep -q '^202$' "$TMP"/p15-*.code && echo 0 || echo 1)" "$P15CODES"
check "P15" "al menos un 503 (quote REST caida)" "$(grep -q '^503$' "$TMP"/p15-*.code && echo 1 || echo 0)"
FAILED3=$(psql_at "SELECT count(*) FROM rides_schema.ride_requests WHERE route_id='$ROUTE15' AND status='FAILED_VALIDATION';")
echo "solicitudes del corte en FAILED_VALIDATION: $FAILED3"

docker compose --env-file .env.example --profile app up -d contributions-service >/dev/null
UP=""
for _ in $(seq 1 30); do
  sleep 3
  UP=$(overview_field "[s['status'] for s in d['services'] if s['name']=='contributions-service'][0]" 2>/dev/null || true)
  [ "$UP" = "UP" ] && break
done
check "P15" "Panel/overview: contributions-service UP tras reinicio" "$([ "$UP" = "UP" ] && echo 1 || echo 0)" "status=$UP"

# El circuit breaker de rides (Resilience4j) sigue abierto unos segundos tras la caída:
# se reintenta el POST hasta obtener 202 (sin éxito prematuro: son 503 registrados).
CODE="503"; REQ=""
for _ in $(seq 1 12); do
  CODE=$(post_ride "$ROUTE15" "$TMP/p15-final.json")
  [ "$CODE" = "202" ] && break
  sleep 5
done
[ "$CODE" = "202" ] && REQ=$(python3 -c "import json; print(json.load(open('$TMP/p15-final.json')).get('requestId',''))")
FINAL=""
for _ in $(seq 1 20); do
  sleep 2
  FINAL=$(curl -s "${GATEWAY_URL}/api/v1/ride-requests/$REQ" | python3 -c "import sys,json; print(json.load(sys.stdin).get('status',''))" 2>/dev/null || true)
  [ "$FINAL" = "CONFIRMED" ] && break
done
check "P15" "convergencia tras reinicio: nueva solicitud CONFIRMED" "$([ "$CODE" = "202" ] && [ "$FINAL" = "CONFIRMED" ] && echo 1 || echo 0)" "post=$CODE final=$FINAL req=$REQ"

echo; echo "=== Resumen: PASS=$PASS FAIL=$FAIL ==="
[ "$FAIL" = "0" ]
