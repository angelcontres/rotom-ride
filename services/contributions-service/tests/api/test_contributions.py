import uuid

VALID_CORRELATION_ID = "c1112222-3333-4444-8888-99990000aaaa"


def _quote_payload(**overrides):
    payload = {
        "correlationId": VALID_CORRELATION_ID,
        "passengerId": "student-ana",
        "distanceMeters": 182.4,
        "baseContributionCents": 100,
    }
    payload.update(overrides)
    return payload


def test_health(client):
    response = client.get("/api/v1/health")

    assert response.status_code == 200
    assert response.json() == {"status": "UP"}


def test_quote_ok_refleja_saldo_semilla(client):
    response = client.post("/api/v1/contributions/quote", json=_quote_payload())

    assert response.status_code == 200
    assert response.json() == {
        "passengerId": "student-ana",
        "quotedAmountCents": 100,
        "walletExists": True,
        "currentBalanceCents": 500,
    }


def test_quote_billetera_inexistente_devuelve_404(client):
    response = client.post(
        "/api/v1/contributions/quote",
        json=_quote_payload(passengerId="student-x"),
    )

    assert response.status_code == 404
    body = response.json()
    assert body["message"] == "Billetera no encontrada"
    assert "studentId" in body["errors"]


def test_quote_rechaza_distancia_negativa_422(client):
    response = client.post(
        "/api/v1/contributions/quote",
        json=_quote_payload(distanceMeters=-1),
    )

    assert response.status_code == 422
    assert "distanceMeters" in response.json()["errors"]


def test_quote_rechaza_monto_cero_422(client):
    response = client.post(
        "/api/v1/contributions/quote",
        json=_quote_payload(baseContributionCents=0),
    )

    assert response.status_code == 422
    assert "baseContributionCents" in response.json()["errors"]


def test_quote_rechaza_correlation_id_no_uuid_422(client):
    response = client.post(
        "/api/v1/contributions/quote",
        json=_quote_payload(correlationId="no-es-un-uuid"),
    )

    assert response.status_code == 422
    assert "correlationId" in response.json()["errors"]


def test_quote_rechaza_passenger_id_con_caracteres_invalidos_422(client):
    response = client.post(
        "/api/v1/contributions/quote",
        json=_quote_payload(passengerId="student ana!"),
    )

    assert response.status_code == 422
    assert "passengerId" in response.json()["errors"]


def test_quote_acepta_uuid_v4_generado(client):
    response = client.post(
        "/api/v1/contributions/quote",
        json=_quote_payload(correlationId=str(uuid.uuid4())),
    )

    assert response.status_code == 200


def test_wallet_semilla_ana_y_luis(client):
    ana = client.get("/api/v1/wallets/student-ana")
    luis = client.get("/api/v1/wallets/student-luis")

    assert ana.status_code == 200
    assert ana.json()["studentId"] == "student-ana"
    assert ana.json()["balanceCents"] == 500

    assert luis.status_code == 200
    assert luis.json()["balanceCents"] == 50


def test_wallet_inexistente_devuelve_404(client):
    response = client.get("/api/v1/wallets/student-x")

    assert response.status_code == 404
    assert "studentId" in response.json()["errors"]


def test_wallet_id_invalido_devuelve_422(client):
    response = client.get("/api/v1/wallets/bad%20id!")

    assert response.status_code == 422
    assert "studentId" in response.json()["errors"]
