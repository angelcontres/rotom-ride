#!/usr/bin/env python3
"""CBK-29 · Verificación reproducible de P11, P12 y P14 sobre el stack real.

Requisitos locales:
  docker compose --env-file .env.example --profile app up -d
  pip install playwright && playwright install firefox   (solo para P11/P12/P14 browser)

P11: solicitud desde el Portal (Cabina) -> efectos en PostgreSQL
     (rides_schema, contributions_schema, geo_schema) y recuperación tras recargar.
P12: transiciones SEAT_RESERVED -> CONFIRMED y CANCELLED_COMPENSATED por SSE sin recargar.
P14: corte del audit-stream-service con el SSE abierto, avance backend,
     restablecimiento y reconexión + resincronización (timeline/feed + replay Last-Event-ID).

SKIP_DOCKER_P14=1 omite detener/reiniciar el contenedor (solo replay por API).
"""
import json
import os
import subprocess
import sys
import time
import urllib.error
import urllib.request

WEB = os.environ.get("WEB_URL", "http://localhost:3000")
GATEWAY = os.environ.get("GATEWAY_URL", "http://localhost:8080")
REPO = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RESULTS = []


def check(test, name, ok, detail=""):
    RESULTS.append((test, name, ok, detail))
    print(f"[{'PASS' if ok else 'FAIL'}] {test} · {name} {detail}".rstrip())
    return ok


def api(method, path, body=None, timeout=20):
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(
        f"{GATEWAY}{path}", method=method, data=data,
        headers={"Content-Type": "application/json"},
    )
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            return resp.status, json.loads(resp.read().decode() or "{}")
    except urllib.error.HTTPError as e:
        return e.code, json.loads(e.read().decode() or "{}")


def psql(sql):
    cmd = [
        "docker", "compose", "--env-file", ".env.example", "--profile", "app",
        "exec", "-T", "postgres", "psql", "-U", "postgres", "-d", "carbook",
        "-At", "-F", "|", "-c", sql,
    ]
    out = subprocess.run(cmd, cwd=REPO, capture_output=True, text=True, timeout=60)
    if out.returncode != 0:
        raise RuntimeError(f"psql fallo: {out.stderr.strip()}")
    return [line for line in out.stdout.strip().splitlines() if line]


def compose(*args):
    cmd = ["docker", "compose", "--env-file", ".env.example", "--profile", "app", *args]
    return subprocess.run(cmd, cwd=REPO, capture_output=True, text=True, timeout=300)


def wait_terminal(request_id, timeout_s=60):
    deadline = time.time() + timeout_s
    last = None
    while time.time() < deadline:
        _, last = api("GET", f"/api/v1/ride-requests/{request_id}")
        if last.get("status") in ("CONFIRMED", "FAILED_VALIDATION", "CANCELLED_COMPENSATED"):
            return last
        time.sleep(1.5)
    return last


def create_route(suffix):
    # Nombre único por corrida (solo letras/espacios, como exige la validación Java).
    driver_name = "Paulo " + "".join(chr(97 + int(d)) for d in suffix)
    payload = {
        "driverId": f"driver-cbk29-{suffix}",
        "driverName": driver_name,
        "vehicleLabel": "Kia Rio CBK29",
        "originName": "Campus Central",
        "destinationName": "Parque La Carolina",
        "waypoints": [{"name": "Puerta principal", "lat": -0.1845, "lng": -78.484}],
        "endLat": -0.1845, "endLng": -78.484,
        "maxDetourMeters": 500, "contributionCents": 100,
        "totalSeats": 3, "departureTime": "17:30",
    }
    status, route = api("POST", "/api/v1/routes", payload)
    assert status == 201, f"POST /routes -> {status} {route}"
    return route


def ride_request(route, passenger="student-ana", permanent=False):
    status, created = api("POST", "/api/v1/ride-requests", {
        "routeId": route["id"], "passengerId": passenger,
        "dropoffLat": route["endLat"], "dropoffLng": route["endLng"],
        "simulateTransientError": False, "simulatePermanentError": permanent,
    })
    assert status == 202, f"POST /ride-requests -> {status} {created}"
    return created


def main():
    from playwright.sync_api import sync_playwright

    suffix = str(int(time.time()))[-6:]
    print("=== 0. Precondiciones ===")
    for _ in range(30):
        try:
            status, _ = api("GET", "/api/v1/monitoring/overview", timeout=5)
            if status == 200:
                break
        except Exception:
            pass
        time.sleep(2)
    check("P11", "overview responde via gateway", status == 200)

    # Precondición de entorno local: saldo semilla de Ana (las corridas previas lo agotan).
    psql("UPDATE contributions_schema.student_wallets SET balance_cents = 500 "
         "WHERE student_id = 'student-ana';")
    balance_before = int(psql(
        "SELECT balance_cents FROM contributions_schema.student_wallets "
        "WHERE student_id = 'student-ana';")[0])
    print(f"saldo student-ana antes: {balance_before} centavos")

    route = create_route(suffix)
    print(f"ruta creada: {route['id']} asientos={route['availableSeats']}")

    with sync_playwright() as p:
        browser = p.firefox.launch()
        page = browser.new_page()
        page_errors = []
        page.on("pageerror", lambda e: page_errors.append(str(e)))

        # ---------------- P11 ----------------
        print("\n=== P11 · Portal -> DB -> recarga ===")
        page.goto(f"{WEB}/#/cabina", wait_until="networkidle", timeout=30000)
        page.get_by_role("button", name=f"Ver ruta de {route['driverName']}").click()
        _, before_history = api("GET", "/api/v1/ride-requests?passengerId=student-ana")
        before_ids = {r["requestId"] for r in before_history}
        page.get_by_role("button", name="Pedir cupo").click()
        # El toast de terminal es la señal UI inequívoca (el stepper siempre pinta las etiquetas).
        page.wait_for_selector("text=Cupo confirmado", timeout=60000)
        check("P11", "solicitud CONFIRMED desde la Cabina", True)

        portal_req = None
        for _ in range(20):
            _, history = api("GET", "/api/v1/ride-requests?passengerId=student-ana")
            nuevos = [r for r in history if r["requestId"] not in before_ids]
            if nuevos:
                portal_req = nuevos[0]
                break
            time.sleep(1)
        assert portal_req is not None, "la solicitud del Portal no aparecio en el historial"
        corr = portal_req["correlationId"]
        print(f"requestId={portal_req['requestId']} correlationId={corr} status={portal_req['status']}")
        check("P11", "requestId/correlationId en historial persistido",
              portal_req["status"] == "CONFIRMED" and bool(corr))

        rows = psql(
            "SELECT status, round(distance_meters::numeric,2), quoted_amount_cents "
            f"FROM rides_schema.ride_requests WHERE id = '{portal_req['requestId']}';")
        check("P11", "efecto en rides_schema.ride_requests", rows == ["CONFIRMED|0.00|100"], str(rows))

        balance_after = int(psql(
            "SELECT balance_cents FROM contributions_schema.student_wallets "
            "WHERE student_id = 'student-ana';")[0])
        check("P11", "efecto en contributions_schema (debito $1.00)",
              balance_after == balance_before - 100, f"{balance_before} -> {balance_after}")

        rows = psql(
            "SELECT is_within_range FROM geo_schema.proximity_evaluations "
            f"WHERE correlation_id = '{corr}' ORDER BY evaluated_at DESC LIMIT 1;")
        check("P11", "efecto en geo_schema.proximity_evaluations", rows == ["t"], str(rows))

        page.reload(wait_until="networkidle")
        page.wait_for_selector("text=Tu historial persistido", timeout=20000)
        body = page.inner_text("body")
        req_short = portal_req["requestId"][:8]
        check("P11", "estado recuperado tras recargar (historial CONFIRMED visible)",
              "CONFIRMED" in body and req_short in body, f"req={req_short}…")
        page.screenshot(path="/tmp/opencode/cbk29-p11-cabina.png")

        # ---------------- P12 ----------------
        print("\n=== P12 · Transiciones por SSE sin recargar ===")
        page.goto(f"{WEB}/#/sistema", wait_until="networkidle", timeout=30000)
        page.get_by_role("button", name="Conectar stream").click()
        page.wait_for_selector("text=SSE en vivo", timeout=15000)
        check("P12", "SSE abierto via gateway", True)

        # Compensación real: Python publica REJECTED si el saldo no alcanza la cotización.
        # (simulatePermanentError iría a DLQ sin resultado: la saga quedaría SEAT_RESERVED.)
        psql("UPDATE contributions_schema.student_wallets SET balance_cents = 0 "
             "WHERE student_id = 'student-luis';")
        comp = ride_request(route, passenger="student-luis")
        comp_final = wait_terminal(comp["requestId"])
        psql("UPDATE contributions_schema.student_wallets SET balance_cents = 500 "
             "WHERE student_id = 'student-luis';")
        print(f"compensada: {comp_final['status']} corr={comp['correlationId']}")
        ok_final = ride_request(route)
        ok_terminal = wait_terminal(ok_final["requestId"])
        print(f"confirmada: {ok_terminal['status']} corr={ok_final['correlationId']}")

        deadline = time.time() + 30
        feed = ""
        while time.time() < deadline:
            feed = page.inner_text("body")
            if "RideConfirmed" in feed and "RideCancelled" in feed:
                break
            time.sleep(1)
        check("P12", "terminal compensada en backend (via API)",
              comp_final["status"] == "CANCELLED_COMPENSATED", comp_final["status"])
        check("P12", "SSE: SEAT_RESERVED -> CONFIRMED en vivo", "RideConfirmed" in feed)
        check("P12", "SSE: CANCELLED_COMPENSATED en vivo", "RideCancelled" in feed)
        page.screenshot(path="/tmp/opencode/cbk29-p12-sistema.png")

        # ---------------- P14 ----------------
        print("\n=== P14 · Corte SSE, avance backend y resincronización ===")
        outage_corr = None
        try:
            if os.environ.get("SKIP_DOCKER_P14") == "1":
                print("(SKIP_DOCKER_P14=1: se omite el corte de contenedor)")
            else:
                compose("stop", "audit-stream-service")
                page.wait_for_selector("text=reconectando", timeout=30000)
                check("P14", "frontend detecta la caida (estado reconectando)", True)

                outage = ride_request(route)
                outage_corr = outage["correlationId"]
                final = wait_terminal(outage["requestId"])
                print(f"backend avanzo sin audit-stream: {final['status']} corr={outage_corr}")
                check("P14", "la Saga avanzo en backend durante el corte",
                      final["status"] == "CONFIRMED")

                compose("up", "-d", "audit-stream-service")
                page.wait_for_selector("text=SSE en vivo", timeout=90000)
                check("P14", "reconexion SSE tras restablecer", True)

                deadline = time.time() + 90
                feed = ""
                while time.time() < deadline:
                    feed = page.inner_text("body")
                    if feed.count("RideConfirmed") >= 2:
                        break
                    time.sleep(2)
                check("P14", "feed resincronizado con el evento del corte",
                      feed.count("RideConfirmed") >= 2,
                      f"RideConfirmed x{feed.count('RideConfirmed')}")
        finally:
            if os.environ.get("SKIP_DOCKER_P14") != "1":
                compose("up", "-d", "audit-stream-service")

        # Replay por Last-Event-ID (API): desde el 1er evento de la saga confirmada
        # de P12 deben reproducirse los posteriores persistidos.
        _, timeline = api("GET", f"/api/v1/audit/sagas/{ok_final['correlationId']}")
        events = timeline.get("events", [])
        if events:
            first_id = events[0]["eventId"]
            raw = subprocess.run(
                ["curl", "-sN", "-m", "6", "-H", f"Last-Event-ID: {first_id}",
                 f"{GATEWAY}/api/v1/audit/stream"],
                capture_output=True, text=True, timeout=30).stdout
            replayed = [ln for ln in raw.splitlines() if ln.startswith("event:")]
            check("P14", "replay Last-Event-ID reproduce eventos posteriores",
                  len(replayed) >= 1, f"eventos={replayed}")
        else:
            check("P14", "timeline REST de la saga (precondicion del replay)", False, "sin eventos")

        check("P12/P14", "sin errores JS de pagina", not page_errors, str(page_errors[:2]))
        browser.close()

    failed = [r for r in RESULTS if not r[2]]
    print(f"\n=== Resumen: {len(RESULTS) - len(failed)}/{len(RESULTS)} PASS ===")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
