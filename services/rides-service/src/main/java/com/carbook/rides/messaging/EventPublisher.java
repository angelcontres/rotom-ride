package com.carbook.rides.messaging;

import java.util.UUID;

/**
 * Port for publishing Outbox event envelopes with broker confirmation.
 */
public interface EventPublisher {

    void publish(String routingKey, UUID eventId, Object envelope);
}
