package com.carbook.rides.domain;

/**
 * Delivery state for transactional outbox records.
 */
public enum OutboxStatus {
    PENDING,
    SENT
}
