#!/usr/bin/env python3
"""Helper local seguro para automatizar stop/start de servicios Docker en la presentación CARBOOK."""

from __future__ import annotations

import json
import subprocess
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

HOST = "127.0.0.1"
PORT = 9999
REPO_ROOT = Path(__file__).resolve().parent.parent
ALLOWED_SERVICES = {"rabbitmq", "route-matcher-service", "contributions-service"}
ALLOWED_ACTIONS = {"stop", "start"}
ALLOWED_ORIGINS = {"http://localhost:3000", "http://127.0.0.1:3000"}


def run_cmd(args: list[str], timeout: int = 60) -> tuple[int, str]:
    proc = subprocess.run(
        args,
        cwd=str(REPO_ROOT),
        capture_output=True,
        text=True,
        timeout=timeout,
        shell=False,
    )
    output = (proc.stdout or "") + (proc.stderr or "")
    return proc.returncode, output.strip()


class ChaosHandler(BaseHTTPRequestHandler):
    def _cors_headers(self) -> None:
        origin = self.headers.get("Origin", "")
        if origin in ALLOWED_ORIGINS:
            self.send_header("Access-Control-Allow-Origin", origin)
        else:
            self.send_header("Access-Control-Allow-Origin", "http://localhost:3000")
        self.send_header("Access-Control-Allow-Methods", "GET, POST, OPTIONS")
        self.send_header("Access-Control-Allow-Headers", "Content-Type")

    def _send_json(self, status: int, payload: dict) -> None:
        raw = json.dumps(payload).encode("utf-8")
        self.send_response(status)
        self._cors_headers()
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(raw)))
        self.end_headers()
        self.wfile.write(raw)

    def do_OPTIONS(self) -> None:
        self.send_response(204)
        self._cors_headers()
        self.end_headers()

    def do_GET(self) -> None:
        if self.path == "/health":
            self._send_json(
                200,
                {
                    "status": "UP",
                    "allowedServices": sorted(ALLOWED_SERVICES),
                },
            )
            return
        self._send_json(404, {"error": "Not found"})

    def do_POST(self) -> None:
        if self.path == "/demo/reset-all":
            sql = (
                "TRUNCATE TABLE "
                "rides_schema.outbox_events, rides_schema.processed_events, rides_schema.ride_requests, rides_schema.routes, "
                "contributions_schema.contributions, contributions_schema.processed_events, "
                "geo_schema.proximity_evaluations, geo_schema.confirmed_dropoffs, geo_schema.processed_events, "
                "audit_schema.saga_audit_events RESTART IDENTITY CASCADE; "
                "UPDATE contributions_schema.student_wallets SET balance_cents = 500, updated_at = NOW() WHERE student_id = 'student-ana'; "
                "UPDATE contributions_schema.student_wallets SET balance_cents = 50, updated_at = NOW() WHERE student_id = 'student-luis';"
            )
            pg_code, pg_out = run_cmd(
                [
                    "docker",
                    "compose",
                    "--env-file",
                    ".env.example",
                    "exec",
                    "-T",
                    "postgres",
                    "psql",
                    "-U",
                    "postgres",
                    "-d",
                    "carbook",
                    "-c",
                    sql,
                ],
                timeout=60,
            )
            queues = [
                "audit.all-events.dlq",
                "contributions.seat-reserved.dlq",
                "rides.contribution-results.dlq",
                "geo.ride-lifecycle.dlq",
                "contributions.seat-reserved.q",
                "rides.contribution-results.q",
                "geo.ride-lifecycle.q",
                "audit.all-events.q",
            ]
            for q in queues:
                run_cmd(
                    [
                        "docker",
                        "compose",
                        "--env-file",
                        ".env.example",
                        "exec",
                        "-T",
                        "rabbitmq",
                        "rabbitmqctl",
                        "purge_queue",
                        q,
                    ],
                    timeout=15,
                )
            self._send_json(
                200 if pg_code == 0 else 500,
                {"ok": pg_code == 0, "exitCode": pg_code, "output": pg_out},
            )
            return

        if self.path == "/wallet/reset-ana":
            code, out = run_cmd(
                [
                    "docker",
                    "compose",
                    "--env-file",
                    ".env.example",
                    "exec",
                    "-T",
                    "postgres",
                    "psql",
                    "-U",
                    "contributions_user",
                    "-d",
                    "carbook",
                    "-c",
                    "UPDATE contributions_schema.student_wallets SET balance_cents = 500, updated_at = NOW() WHERE student_id = 'student-ana';",
                ]
            )
            self._send_json(200 if code == 0 else 500, {"ok": code == 0, "exitCode": code, "output": out})
            return

        parts = [p for p in self.path.split("/") if p]
        if len(parts) == 3 and parts[0] == "service":
            service, action = parts[1], parts[2]
            if service not in ALLOWED_SERVICES or action not in ALLOWED_ACTIONS:
                self._send_json(403, {"ok": False, "error": "Service or action not allowed"})
                return
            code, out = run_cmd(
                [
                    "docker",
                    "compose",
                    "--env-file",
                    ".env.example",
                    "--profile",
                    "app",
                    action,
                    service,
                ]
            )
            self._send_json(
                200 if code == 0 else 500,
                {"ok": code == 0, "service": service, "action": action, "exitCode": code, "output": out},
            )
            return

        self._send_json(404, {"error": "Not found"})

    def log_message(self, format: str, *args) -> None:  # noqa: A002
        return


if __name__ == "__main__":
    server = ThreadingHTTPServer((HOST, PORT), ChaosHandler)
    print(f"CARBOOK demo-chaos-helper listening on http://{HOST}:{PORT}", flush=True)
    server.serve_forever()
