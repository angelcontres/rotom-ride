package com.carbook.rides.domain;

/**
 * Saga lifecycle states for a student ride request in rides_schema.ride_requests.
 */
public enum RideRequestStatus {
    PENDING_VALIDATION,
    FAILED_VALIDATION,
    SEAT_RESERVED,
    CONFIRMED,
    CANCELLED_COMPENSATED
}
