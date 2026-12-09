use chrono::{DateTime, Utc};
use lapin::types::{AMQPValue, FieldTable};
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
    /// Intentos previos de esta entrega (`x-retry-count`, CBK-26); None = sin header.
    pub retry_count: Option<i64>,
    /// Muertes en cola asociadas (`x-death` de RabbitMQ); None = nunca dead-lettered.
    pub x_death_count: Option<i64>,
}

pub fn infer_source_service(event_type: &str) -> &'static str {
    match event_type {
        "SeatReserved" | "RideConfirmed" | "RideCancelled" => "rides-service",
        "ContributionApproved" | "ContributionRejected" => "contributions-service",
        _ => "unknown",
    }
}

fn numeric_value(value: &AMQPValue) -> Option<i64> {
    match value {
        AMQPValue::ShortShortInt(v) => Some(i64::from(*v)),
        AMQPValue::ShortShortUInt(v) => Some(i64::from(*v)),
        AMQPValue::ShortInt(v) => Some(i64::from(*v)),
        AMQPValue::ShortUInt(v) => Some(i64::from(*v)),
        AMQPValue::LongInt(v) => Some(i64::from(*v)),
        AMQPValue::LongUInt(v) => Some(i64::from(*v)),
        AMQPValue::LongLongInt(v) => Some(*v),
        AMQPValue::LongString(v) => String::from_utf8_lossy(v.as_bytes())
            .trim()
            .parse::<i64>()
            .ok(),
        AMQPValue::ShortString(v) => v.as_str().trim().parse::<i64>().ok(),
        _ => None,
    }
}

/// Extrae (x-retry-count, x-death) de los headers AMQP de la entrega (CBK-26).
/// `x-retry-count` lo incrementa contributions-service al republicar fallos
/// transitorios; `x-death` lo agrega RabbitMQ al dead-letterear (suma de counts).
pub fn retry_metadata(headers: Option<&FieldTable>) -> (Option<i64>, Option<i64>) {
    let Some(table) = headers else {
        return (None, None);
    };
    let inner = table.inner();
    let retry_count = inner.get("x-retry-count").and_then(numeric_value);
    let x_death_count = inner.get("x-death").and_then(|value| {
        let mut total: i64 = 0;
        let mut found = false;
        if let Some(array) = value.as_array() {
            for entry in array.as_slice() {
                if let Some(entry_table) = entry.as_field_table() {
                    if let Some(count) = entry_table.inner().get("count").and_then(numeric_value) {
                        total += count;
                        found = true;
                    }
                }
            }
        }
        found.then_some(total)
    });
    (retry_count, x_death_count)
}

pub fn parse_event(
    body: &[u8],
    routing_key: &str,
    headers: Option<&FieldTable>,
) -> Result<AuditEvent, String> {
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

    let (retry_count, x_death_count) = retry_metadata(headers);

    Ok(AuditEvent {
        event_id,
        correlation_id,
        event_type: event_type.clone(),
        routing_key: routing_key.to_string(),
        source_service: infer_source_service(&event_type).to_string(),
        payload: envelope.payload,
        occurred_at,
        received_at: now,
        retry_count,
        x_death_count,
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
        let parsed = parse_event(&serde_json::to_vec(&raw).unwrap(), "ride.seat.reserved", None)
            .expect("valid event should parse");

        assert_eq!(parsed.event_id, ev_id);
        assert_eq!(parsed.correlation_id, corr_id);
        assert_eq!(parsed.source_service, "rides-service");
        assert_eq!(parsed.routing_key, "ride.seat.reserved");
    }

    #[test]
    fn reject_invalid_uuid_or_json() {
        assert!(parse_event(b"not-json", "x", None).is_err());

        let bad_uuid = serde_json::json!({
            "eventId": "nope",
            "eventType": "SeatReserved",
            "correlationId": Uuid::new_v4().to_string(),
            "payload": {}
        });
        assert!(parse_event(&serde_json::to_vec(&bad_uuid).unwrap(), "x", None).is_err());
    }

    #[test]
    fn retry_metadata_extracts_headers() {
        use lapin::types::{AMQPValue, FieldArray, FieldTable};

        let mut headers = FieldTable::default();
        headers.insert("x-retry-count".into(), AMQPValue::LongInt(2));

        let mut death = FieldTable::default();
        death.insert("queue".into(), AMQPValue::ShortString("contributions.seat-reserved.retry.q".into()));
        death.insert("count".into(), AMQPValue::LongLongInt(3));
        let mut deaths = FieldArray::default();
        deaths.push(AMQPValue::FieldTable(death));
        headers.insert("x-death".into(), AMQPValue::FieldArray(deaths));

        assert_eq!(retry_metadata(Some(&headers)), (Some(2), Some(3)));
        assert_eq!(retry_metadata(None), (None, None));
    }

    #[test]
    fn parse_event_carries_retry_count_from_headers() {
        use lapin::types::{AMQPValue, FieldTable};

        let mut headers = FieldTable::default();
        headers.insert("x-retry-count".into(), AMQPValue::LongLongInt(1));

        let raw = serde_json::json!({
            "eventId": Uuid::new_v4().to_string(),
            "eventType": "SeatReserved",
            "occurredAt": "2026-12-08T04:00:00Z",
            "correlationId": Uuid::new_v4().to_string(),
            "payload": { "passengerId": "student-ana" }
        });
        let parsed = parse_event(
            &serde_json::to_vec(&raw).unwrap(),
            "ride.seat.reserved",
            Some(&headers),
        )
        .expect("valid event should parse");
        assert_eq!(parsed.retry_count, Some(1));
        assert_eq!(parsed.x_death_count, None);
    }
}
