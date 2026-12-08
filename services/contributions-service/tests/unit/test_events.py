import uuid

from app.messaging.events import SeatReservedEnvelope, build_result_envelope


def _source_envelope():
    return SeatReservedEnvelope.model_validate(
        {
            "eventId": str(uuid.uuid4()),
            "eventType": "SeatReserved",
            "occurredAt": "2026-12-08T04:00:00Z",
            "correlationId": str(uuid.uuid4()),
            "payload": {
                "requestId": str(uuid.uuid4()),
                "routeId": str(uuid.uuid4()),
                "passengerId": "student-ana",
                "dropoffLat": -0.180653,
                "dropoffLng": -78.484863,
                "amountCents": 100,
                "simulateTransientError": False,
                "simulatePermanentError": False,
            },
        }
    )


def test_build_result_envelope_usa_aliases_del_contrato():
    source = _source_envelope()
    contribution_id = uuid.uuid4()

    envelope = build_result_envelope(
        source=source,
        status="APPROVED",
        contribution_id=contribution_id,
        reason=None,
    )

    assert envelope["eventType"] == "ContributionApproved"
    assert envelope["correlationId"] == str(source.correlation_id)
    payload = envelope["payload"]
    assert payload["requestId"] == str(source.payload.request_id)
    assert payload["routeId"] == str(source.payload.route_id)
    assert payload["passengerId"] == "student-ana"
    assert payload["amountCents"] == 100
    assert payload["contributionId"] == str(contribution_id)
    assert payload["status"] == "APPROVED"
    assert "reason" not in payload


def test_result_event_id_es_determinista_por_evento_origen():
    source = _source_envelope()

    first = build_result_envelope(
        source=source, status="APPROVED", contribution_id=uuid.uuid4(), reason=None
    )
    second = build_result_envelope(
        source=source, status="APPROVED", contribution_id=uuid.uuid4(), reason=None
    )

    assert first["eventId"] == second["eventId"]
