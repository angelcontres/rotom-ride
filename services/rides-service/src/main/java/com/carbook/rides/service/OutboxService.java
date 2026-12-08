package com.carbook.rides.service;

import com.carbook.rides.domain.OutboxEventEntity;
import com.carbook.rides.domain.RideRequestEntity;
import com.carbook.rides.repository.OutboxEventRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Enqueues domain events into rides_schema.outbox_events inside the caller's ACID transaction.
 */
@Service
public class OutboxService {

    public static final String EVENT_SEAT_RESERVED = "SeatReserved";
    public static final String ROUTING_SEAT_RESERVED = "ride.seat.reserved";
    public static final String EVENT_RIDE_CONFIRMED = "RideConfirmed";
    public static final String ROUTING_RIDE_CONFIRMED = "ride.confirmed";
    public static final String EVENT_RIDE_CANCELLED = "RideCancelled";
    public static final String ROUTING_RIDE_CANCELLED = "ride.cancelled";

    private final OutboxEventRepository outboxEventRepository;

    public OutboxService(OutboxEventRepository outboxEventRepository) {
        this.outboxEventRepository = outboxEventRepository;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public OutboxEventEntity enqueueSeatReserved(
            RideRequestEntity request,
            int amountCents,
            boolean simulateTransientError,
            boolean simulatePermanentError
    ) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("requestId", request.getId().toString());
        payload.put("routeId", request.getRouteId().toString());
        payload.put("passengerId", request.getPassengerId());
        payload.put("dropoffLat", request.getDropoffLat());
        payload.put("dropoffLng", request.getDropoffLng());
        payload.put("amountCents", amountCents);
        payload.put("simulateTransientError", simulateTransientError);
        payload.put("simulatePermanentError", simulatePermanentError);

        return enqueueEvent(request.getCorrelationId(), EVENT_SEAT_RESERVED, ROUTING_SEAT_RESERVED, payload);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public OutboxEventEntity enqueueRideConfirmed(RideRequestEntity request) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("requestId", request.getId().toString());
        payload.put("routeId", request.getRouteId().toString());
        payload.put("passengerId", request.getPassengerId());
        payload.put("dropoffLat", request.getDropoffLat());
        payload.put("dropoffLng", request.getDropoffLng());
        payload.put("status", "CONFIRMED");
        return enqueueEvent(request.getCorrelationId(), EVENT_RIDE_CONFIRMED, ROUTING_RIDE_CONFIRMED, payload);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public OutboxEventEntity enqueueRideCancelled(RideRequestEntity request, String reason) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("requestId", request.getId().toString());
        payload.put("routeId", request.getRouteId().toString());
        payload.put("passengerId", request.getPassengerId());
        payload.put("dropoffLat", request.getDropoffLat());
        payload.put("dropoffLng", request.getDropoffLng());
        payload.put("status", "CANCELLED");
        payload.put("reason", reason);
        return enqueueEvent(request.getCorrelationId(), EVENT_RIDE_CANCELLED, ROUTING_RIDE_CANCELLED, payload);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public OutboxEventEntity enqueueEvent(
            UUID correlationId,
            String eventType,
            String routingKey,
            Map<String, Object> payload
    ) {
        UUID eventId = UUID.randomUUID();
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("eventId", eventId.toString());
        envelope.put("eventType", eventType);
        envelope.put("occurredAt", Instant.now().toString());
        envelope.put("correlationId", correlationId.toString());
        envelope.put("traceparent", null);
        envelope.put("payload", payload);

        OutboxEventEntity entity = new OutboxEventEntity(
                UUID.randomUUID(),
                eventId,
                correlationId,
                eventType,
                routingKey,
                envelope
        );
        return outboxEventRepository.save(entity);
    }
}
