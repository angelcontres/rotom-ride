package com.carbook.rides.messaging;

import java.util.Map;

/**
 * Standard JSON event envelope published to carpool.events (SAD-03 §3.5).
 */
public record EventEnvelope(
        String eventId,
        String eventType,
        String occurredAt,
        String correlationId,
        String traceparent,
        Map<String, Object> payload
) {
}
