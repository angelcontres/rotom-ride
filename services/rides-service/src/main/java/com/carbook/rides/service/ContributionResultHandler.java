package com.carbook.rides.service;

import com.carbook.rides.domain.ProcessedEventEntity;
import com.carbook.rides.domain.RideRequestEntity;
import com.carbook.rides.domain.RideRequestStatus;
import com.carbook.rides.messaging.EventEnvelope;
import com.carbook.rides.repository.ProcessedEventRepository;
import com.carbook.rides.repository.RideRequestRepository;
import com.carbook.rides.repository.RouteRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.UUID;

/**
 * Idempotently processes ContributionApproved and ContributionRejected events,
 * executing Saga confirmation or real compensation (available_seats + 1) in one ACID transaction.
 */
@Service
public class ContributionResultHandler {

    private static final Logger log = LoggerFactory.getLogger(ContributionResultHandler.class);
    public static final String EVENT_CONTRIBUTION_APPROVED = "ContributionApproved";
    public static final String EVENT_CONTRIBUTION_REJECTED = "ContributionRejected";

    private final ProcessedEventRepository processedEventRepository;
    private final RideRequestRepository rideRequestRepository;
    private final RouteRepository routeRepository;
    private final OutboxService outboxService;

    public ContributionResultHandler(
            ProcessedEventRepository processedEventRepository,
            RideRequestRepository rideRequestRepository,
            RouteRepository routeRepository,
            OutboxService outboxService
    ) {
        this.processedEventRepository = processedEventRepository;
        this.rideRequestRepository = rideRequestRepository;
        this.routeRepository = routeRepository;
        this.outboxService = outboxService;
    }

    /**
     * @return true if processed, false if ignored as a duplicate eventId.
     */
    @Transactional
    public boolean handleEvent(EventEnvelope envelope) {
        UUID eventId = parseRequiredUuid(envelope.eventId(), "eventId");
        String eventType = envelope.eventType();
        if (eventType == null || eventType.isBlank()) {
            throw new IllegalArgumentException("Missing eventType");
        }
        if (processedEventRepository.existsById(eventId)) {
            log.info("Duplicate event ignored: eventId={}, eventType={}", eventId, eventType);
            return false;
        }

        Map<String, Object> payload = envelope.payload();
        if (payload == null) {
            throw new IllegalArgumentException("Missing event payload");
        }
        UUID requestId = parseRequiredUuid(asString(payload.get("requestId")), "payload.requestId");

        RideRequestEntity request = rideRequestRepository.findById(requestId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown ride request: " + requestId));

        switch (eventType) {
            case EVENT_CONTRIBUTION_APPROVED -> confirmRide(request);
            case EVENT_CONTRIBUTION_REJECTED -> compensateRide(request, asString(payload.get("reason")));
            default -> throw new IllegalArgumentException("Unsupported eventType: " + eventType);
        }

        processedEventRepository.save(new ProcessedEventEntity(eventId, eventType));
        return true;
    }

    private void confirmRide(RideRequestEntity request) {
        if (request.getStatus() == RideRequestStatus.SEAT_RESERVED) {
            request.setStatus(RideRequestStatus.CONFIRMED);
            rideRequestRepository.save(request);
            outboxService.enqueueRideConfirmed(request);
        }
    }

    private void compensateRide(RideRequestEntity request, String reason) {
        if (request.getStatus() == RideRequestStatus.SEAT_RESERVED) {
            String effectiveReason = (reason == null || reason.isBlank()) ? "Contribution rejected" : reason;
            routeRepository.incrementAvailableSeats(request.getRouteId());
            request.setStatus(RideRequestStatus.CANCELLED_COMPENSATED);
            request.setFailureReason(effectiveReason.length() <= 500
                    ? effectiveReason : effectiveReason.substring(0, 500));
            rideRequestRepository.save(request);
            outboxService.enqueueRideCancelled(request, effectiveReason);
        }
    }

    private static UUID parseRequiredUuid(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Missing required UUID field: " + fieldName);
        }
        try {
            return UUID.fromString(value.trim());
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Invalid UUID in field: " + fieldName, ex);
        }
    }

    private static String asString(Object value) {
        return value == null ? null : value.toString();
    }
}
