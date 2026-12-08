use chrono::{DateTime, Utc};
use serde::{Deserialize, Serialize};
use serde_json::Value;
use uuid::Uuid;

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct IncomingEnvelope {
    pub event_id: String,
    pub event_type: String,
    pub occurred_at: Option<String>,
    pub correlation_id: String,
    pub payload: Value,
}

#[derive(Clone, Debug, Serialize, Deserialize, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct AuditEvent {
    pub event_id: Uuid,
    pub correlation_id: Uuid,
    pub event_type: String,
    pub routing_key: String,
    pub source_service: String,
    pub payload: Value,
    pub occurred_at: DateTime<Utc>,
    pub received_at: DateTime<Utc>,
}

pub fn infer_source_service(event_type: &str) -> &'static str {
    match event_type {
        "SeatReserved" | "RideConfirmed" | "RideCancelled" => "rides-service",
        "ContributionApproved" | "ContributionRejected" => "contributions-service",
        _ => "unknown",
    }
}

pub fn parse_event(body: &[u8], routing_key: &str) -> Result<AuditEvent, String> {
    let envelope: IncomingEnvelope =
        serde_json::from_slice(body).map_err(|e| format!("invalid JSON: {e}"))?;

    let event_id = Uuid::parse_str(envelope.event_id.trim())
        .map_err(|_| "invalid eventId UUID".to_string())?;
    let correlation_id = Uuid::parse_str(envelope.correlation_id.trim())
        .map_err(|_| "invalid correlationId UUID".to_string())?;

    let event_type = envelope.event_type.trim().to_string();
    if event_type.is_empty() {
        return Err("missing eventType".to_string());
    }

    let now = Utc::now();
    let occurred_at = envelope
        .occurred_at
        .as_deref()
        .and_then(|s| DateTime::parse_from_rfc3339(s.trim()).ok())
        .map(|dt| dt.with_timezone(&Utc))
        .unwrap_or(now);

    Ok(AuditEvent {
        event_id,
        correlation_id,
        event_type: event_type.clone(),
        routing_key: routing_key.to_string(),
        source_service: infer_source_service(&event_type).to_string(),
        payload: envelope.payload,
        occurred_at,
        received_at: now,
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parse_valid_seat_reserved_event() {
        let ev_id = Uuid::new_v4();
        let corr_id = Uuid::new_v4();
        let raw = serde_json::json!({
            "eventId": ev_id.to_string(),
            "eventType": "SeatReserved",
            "occurredAt": "2026-12-08T04:00:00Z",
            "correlationId": corr_id.to_string(),
            "payload": { "passengerId": "student-ana", "amountCents": 100 }
        });
        let parsed = parse_event(&serde_json::to_vec(&raw).unwrap(), "ride.seat.reserved")
            .expect("valid event should parse");

        assert_eq!(parsed.event_id, ev_id);
        assert_eq!(parsed.correlation_id, corr_id);
        assert_eq!(parsed.source_service, "rides-service");
        assert_eq!(parsed.routing_key, "ride.seat.reserved");
    }

    #[test]
    fn reject_invalid_uuid_or_json() {
        assert!(parse_event(b"not-json", "x").is_err());

        let bad_uuid = serde_json::json!({
            "eventId": "nope",
            "eventType": "SeatReserved",
            "correlationId": Uuid::new_v4().to_string(),
            "payload": {}
        });
        assert!(parse_event(&serde_json::to_vec(&bad_uuid).unwrap(), "x").is_err());
    }
}
