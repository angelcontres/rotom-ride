#!/usr/bin/env python3
"""CBK-03 · Aplica la topología RabbitMQ (infra/rabbitmq/definitions.json)
contra la Management API. Idempotente: PUT/POST de declaración se pueden
repetir sin efectos duplicados. Las credenciales vienen del entorno
(RABBITMQ_USER / RABBITMQ_PASSWORD), nunca del JSON.

Se eligió esta vía frente a `load_definitions` porque ese mecanismo
reemplaza la lista de usuarios del broker por la del archivo (borraría
el usuario por defecto si no se incluye) y solo carga en el primer
arranque con la base vacía.
"""

import base64
import json
import os
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

API_URL = os.environ.get("RABBITMQ_API_URL", "http://rabbitmq:15672/api").rstrip("/")
USER = os.environ.get("RABBITMQ_USER", "carbook_mq")
PASSWORD = os.environ.get("RABBITMQ_PASSWORD", "CHANGE_ME_MQ")
VHOST = os.environ.get("RABBITMQ_VHOST", "/")
DEFINITIONS = os.environ.get(
    "RABBITMQ_DEFINITIONS", "/infra/rabbitmq/definitions.json"
)


def q(value):
    return urllib.parse.quote(str(value), safe="")


def request(method, path, body=None):
    data = json.dumps(body).encode() if body is not None else None
    token = base64.b64encode(f"{USER}:{PASSWORD}".encode()).decode()
    req = urllib.request.Request(
        f"{API_URL}{path}",
        data=data,
        method=method,
        headers={
            "Authorization": f"Basic {token}",
            "Content-Type": "application/json",
        },
    )
    with urllib.request.urlopen(req, timeout=10) as resp:
        raw = resp.read().decode()
        return json.loads(raw) if raw else {}


def wait_ready():
    for attempt in range(1, 31):
        try:
            request("GET", "/whoami")
            print("RabbitMQ Management API lista.")
            return
        except Exception as exc:  # broker aún arrancando
            print(f"Esperando a RabbitMQ ({attempt}/30): {exc}")
            time.sleep(2)
    raise SystemExit("RabbitMQ no respondió a tiempo en /whoami.")


def main():
    with open(DEFINITIONS, encoding="utf-8") as fh:
        definitions = json.load(fh)

    wait_ready()

    for exchange in definitions.get("exchanges", []):
        request(
            "PUT",
            f"/exchanges/{q(VHOST)}/{q(exchange['name'])}",
            {
                "type": exchange["type"],
                "durable": exchange.get("durable", True),
                "auto_delete": exchange.get("auto_delete", False),
                "internal": exchange.get("internal", False),
                "arguments": exchange.get("arguments", {}),
            },
        )
    print(f"Exchanges OK: {len(definitions.get('exchanges', []))}")

    for queue in definitions.get("queues", []):
        request(
            "PUT",
            f"/queues/{q(VHOST)}/{q(queue['name'])}",
            {
                "durable": queue.get("durable", True),
                "auto_delete": queue.get("auto_delete", False),
                "arguments": queue.get("arguments", {}),
            },
        )
    print(f"Colas OK: {len(definitions.get('queues', []))}")

    for binding in definitions.get("bindings", []):
        request(
            "POST",
            f"/bindings/{q(VHOST)}/e/{q(binding['source'])}"
            f"/q/{q(binding['destination'])}",
            {
                "routing_key": binding["routing_key"],
                "arguments": binding.get("arguments", {}),
            },
        )
    print(f"Bindings OK: {len(definitions.get('bindings', []))}")
    print("Topología RabbitMQ aplicada correctamente.")


if __name__ == "__main__":
    main()
