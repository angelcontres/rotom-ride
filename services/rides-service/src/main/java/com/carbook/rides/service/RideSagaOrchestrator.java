package com.carbook.rides.service;

import com.carbook.rides.client.ContributionQuoteClient;
import com.carbook.rides.client.ContributionQuoteResponse;
import com.carbook.rides.client.DownstreamBadRequestException;
import com.carbook.rides.client.DownstreamServiceUnavailableException;
import com.carbook.rides.client.ProximityEvaluation;
import com.carbook.rides.client.ProximityEvaluator;
import com.carbook.rides.client.QuoteNotFoundException;
import com.carbook.rides.domain.RideRequestEntity;
import com.carbook.rides.domain.RideRequestStatus;
import com.carbook.rides.domain.RouteEntity;
import com.carbook.rides.domain.OutboxStatus;
import com.carbook.rides.dto.CreateRideRequestPayload;
import com.carbook.rides.dto.RideRequestResponse;
import com.carbook.rides.dto.RideRequestSummaryResponse;
import com.carbook.rides.repository.OutboxEventRepository;
import com.carbook.rides.repository.RideRequestRepository;
import com.carbook.rides.repository.RouteRepository;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;

/**
 * Orchestrates the synchronous phase of the CARBOOK seat reservation Saga:
 * persist PENDING_VALIDATION -> Go gRPC proximity -> Python REST quote -> atomic seat lock (SEAT_RESERVED).
 */
@Service
public class RideSagaOrchestrator {

    private final RouteRepository routeRepository;
    private final RideRequestRepository rideRequestRepository;
    private final ProximityEvaluator proximityEvaluator;
    private final ContributionQuoteClient contributionQuoteClient;
    private final OutboxService outboxService;
    private final OutboxEventRepository outboxEventRepository;
    private final TransactionTemplate transactionTemplate;

    public RideSagaOrchestrator(
            RouteRepository routeRepository,
            RideRequestRepository rideRequestRepository,
            ProximityEvaluator proximityEvaluator,
            ContributionQuoteClient contributionQuoteClient,
            OutboxService outboxService,
            OutboxEventRepository outboxEventRepository,
            TransactionTemplate transactionTemplate
    ) {
        this.routeRepository = routeRepository;
        this.rideRequestRepository = rideRequestRepository;
        this.proximityEvaluator = proximityEvaluator;
        this.contributionQuoteClient = contributionQuoteClient;
        this.outboxService = outboxService;
        this.outboxEventRepository = outboxEventRepository;
        this.transactionTemplate = transactionTemplate;
    }

    public RideRequestResponse requestSeat(CreateRideRequestPayload payload, String correlationHeader) {
        UUID correlationId = resolveCorrelationId(correlationHeader);
        String passengerId = payload.passengerId().trim();

        InitialState initial = transactionTemplate.execute(status -> initializeRequest(payload, correlationId, passengerId));
        if (initial == null) {
            throw new IllegalStateException("Failed to initialize ride request");
        }
        if (initial.noSeats()) {
            throw new NoSeatsAvailableException("No available seats on route " + payload.routeId());
        }

        RideRequestEntity request = initial.request();
        RouteEntity route = initial.route();

        ProximityEvaluation evaluation = evaluateProximityOrFail(request, route, payload);
        if (!evaluation.withinRange()) {
            markFailed(request.getId(), evaluation.distanceMeters(), null, "Dropoff location outside max detour range");
            throw new DropoffOutOfRangeException(
                    "Dropoff location exceeds max detour of " + route.getMaxDetourMeters() + "m",
                    evaluation.distanceMeters()
            );
        }

        ContributionQuoteResponse quote = requestQuoteOrFail(request, route, evaluation.distanceMeters(), passengerId);

        RideRequestEntity reserved = transactionTemplate.execute(status -> {
            int updated = routeRepository.decrementAvailableSeatsIfAvailable(route.getId());
            if (updated == 0) {
                markFailedInCurrentTx(request.getId(), evaluation.distanceMeters(), quote.quotedAmountCents(),
                        "No available seats on route " + route.getId());
                return null;
            }
            RideRequestEntity entity = rideRequestRepository.findById(request.getId())
                    .orElseThrow(() -> new ResourceNotFoundException("Ride request not found: " + request.getId()));
            entity.setDistanceMeters(evaluation.distanceMeters());
            entity.setQuotedAmountCents(quote.quotedAmountCents());
            entity.setStatus(RideRequestStatus.SEAT_RESERVED);
            RideRequestEntity saved = rideRequestRepository.save(entity);
            outboxService.enqueueSeatReserved(
                    saved,
                    quote.quotedAmountCents(),
                    payload.simulateTransientError(),
                    payload.simulatePermanentError()
            );
            return saved;
        });

        if (reserved == null) {
            throw new NoSeatsAvailableException("No available seats on route " + route.getId());
        }
        return RideRequestResponse.fromEntity(reserved);
    }

    @Transactional(readOnly = true)
    public RideRequestResponse getRideRequest(UUID requestId) {
        RideRequestEntity entity = rideRequestRepository.findById(requestId)
                .orElseThrow(() -> new ResourceNotFoundException("Ride request not found: " + requestId));
        return RideRequestResponse.fromEntity(entity);
    }

    /**
     * Persisted history (CBK-25/P11): real state recovered after reload/reopen by
     * filtering passengerId and/or status, newest first. Null filters mean "all".
     */
    @Transactional(readOnly = true)
    public List<RideRequestResponse> listRideRequests(String passengerId, RideRequestStatus status) {
        List<RideRequestEntity> entities;
        if (passengerId != null && status != null) {
            entities = rideRequestRepository.findByPassengerIdAndStatusOrderByCreatedAtDesc(passengerId, status);
        } else if (passengerId != null) {
            entities = rideRequestRepository.findByPassengerIdOrderByCreatedAtDesc(passengerId);
        } else if (status != null) {
            entities = rideRequestRepository.findByStatusOrderByCreatedAtDesc(status);
        } else {
            entities = rideRequestRepository.findAllByOrderByCreatedAtDesc();
        }
        return entities.stream().map(RideRequestResponse::fromEntity).toList();
    }

    /** Real per-status counts + PENDING outbox events (CBK-25; consumed by CBK-26 monitoring). */
    @Transactional(readOnly = true)
    public RideRequestSummaryResponse getSummary() {
        long pending = rideRequestRepository.countByStatus(RideRequestStatus.PENDING_VALIDATION);
        long reserved = rideRequestRepository.countByStatus(RideRequestStatus.SEAT_RESERVED);
        long confirmed = rideRequestRepository.countByStatus(RideRequestStatus.CONFIRMED);
        long failed = rideRequestRepository.countByStatus(RideRequestStatus.FAILED_VALIDATION);
        long compensated = rideRequestRepository.countByStatus(RideRequestStatus.CANCELLED_COMPENSATED);
        return new RideRequestSummaryResponse(
                pending, reserved, confirmed, failed, compensated,
                outboxEventRepository.countByStatus(OutboxStatus.PENDING),
                pending + reserved + confirmed + failed + compensated
        );
    }

    private InitialState initializeRequest(CreateRideRequestPayload payload, UUID correlationId, String passengerId) {
        RouteEntity route = routeRepository.findById(payload.routeId())
                .orElseThrow(() -> new ResourceNotFoundException("Route not found: " + payload.routeId()));

        if (route.getAvailableSeats() <= 0) {
            RideRequestEntity failed = new RideRequestEntity(
                    UUID.randomUUID(),
                    correlationId,
                    route.getId(),
                    passengerId,
                    payload.dropoffLat(),
                    payload.dropoffLng(),
                    RideRequestStatus.FAILED_VALIDATION
            );
            failed.setFailureReason("No available seats on route " + route.getId());
            rideRequestRepository.save(failed);
            return new InitialState(route, failed, true);
        }

        RideRequestEntity pending = new RideRequestEntity(
                UUID.randomUUID(),
                correlationId,
                route.getId(),
                passengerId,
                payload.dropoffLat(),
                payload.dropoffLng(),
                RideRequestStatus.PENDING_VALIDATION
        );
        return new InitialState(route, rideRequestRepository.save(pending), false);
    }

    private ProximityEvaluation evaluateProximityOrFail(
            RideRequestEntity request,
            RouteEntity route,
            CreateRideRequestPayload payload
    ) {
        try {
            return proximityEvaluator.evaluateDropoffProximity(
                    request.getCorrelationId().toString(),
                    route.getId().toString(),
                    route.getEndLat(),
                    route.getEndLng(),
                    payload.dropoffLat(),
                    payload.dropoffLng(),
                    route.getMaxDetourMeters()
            );
        } catch (CallNotPermittedException ex) {
            DownstreamServiceUnavailableException unavailable = new DownstreamServiceUnavailableException(
                    "route-matcher-service", "Circuit breaker open for route-matcher-service", ex);
            markFailed(request.getId(), null, null, unavailable.getMessage());
            throw unavailable;
        } catch (DownstreamServiceUnavailableException | DownstreamBadRequestException ex) {
            markFailed(request.getId(), null, null, ex.getMessage());
            throw ex;
        }
    }

    private ContributionQuoteResponse requestQuoteOrFail(
            RideRequestEntity request,
            RouteEntity route,
            double distanceMeters,
            String passengerId
    ) {
        try {
            return contributionQuoteClient.requestQuote(
                    request.getCorrelationId().toString(),
                    passengerId,
                    distanceMeters,
                    route.getContributionCents()
            );
        } catch (CallNotPermittedException ex) {
            DownstreamServiceUnavailableException unavailable = new DownstreamServiceUnavailableException(
                    "contributions-service", "Circuit breaker open for contributions-service", ex);
            markFailed(request.getId(), distanceMeters, null, unavailable.getMessage());
            throw unavailable;
        } catch (DownstreamServiceUnavailableException | QuoteNotFoundException | DownstreamBadRequestException ex) {
            markFailed(request.getId(), distanceMeters, null, ex.getMessage());
            throw ex;
        }
    }

    private void markFailed(UUID requestId, Double distanceMeters, Integer quotedAmountCents, String reason) {
        transactionTemplate.executeWithoutResult(status ->
                markFailedInCurrentTx(requestId, distanceMeters, quotedAmountCents, reason)
        );
    }

    private void markFailedInCurrentTx(UUID requestId, Double distanceMeters, Integer quotedAmountCents, String reason) {
        rideRequestRepository.findById(requestId).ifPresent(entity -> {
            entity.setDistanceMeters(distanceMeters);
            entity.setQuotedAmountCents(quotedAmountCents);
            entity.setStatus(RideRequestStatus.FAILED_VALIDATION);
            entity.setFailureReason(truncateReason(reason));
            rideRequestRepository.save(entity);
        });
    }

    private static UUID resolveCorrelationId(String correlationHeader) {
        if (correlationHeader != null && !correlationHeader.isBlank()) {
            try {
                return UUID.fromString(correlationHeader.trim());
            } catch (IllegalArgumentException ignored) {
                // Fall back to generated correlationId when header is not a valid UUID.
            }
        }
        return UUID.randomUUID();
    }

    private static String truncateReason(String reason) {
        if (reason == null) {
            return null;
        }
        return reason.length() <= 500 ? reason : reason.substring(0, 500);
    }

    private record InitialState(RouteEntity route, RideRequestEntity request, boolean noSeats) {
    }
}
