package com.carbook.rides.dto;

/**
 * Real counts of persisted ride requests by Saga status plus pending outbox events (CBK-25).
 * Consumed by audit-stream-service to build GET /api/v1/monitoring/overview (CBK-26),
 * respecting schema isolation (ADR-004): only rides-service reads rides_schema.
 */
public record RideRequestSummaryResponse(
        long pendingValidation,
        long seatReserved,
        long confirmed,
        long failedValidation,
        long cancelledCompensated,
        long outboxPending,
        long total
) {
}
