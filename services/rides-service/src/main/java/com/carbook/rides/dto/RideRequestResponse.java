package com.carbook.rides.dto;

import com.carbook.rides.domain.RideRequestEntity;
import com.carbook.rides.domain.RideRequestStatus;

import java.time.Instant;
import java.util.UUID;

/**
 * Response representation of a ride request and its Saga state.
 */
public record RideRequestResponse(
        UUID requestId,
        UUID correlationId,
        UUID routeId,
        String passengerId,
        RideRequestStatus status,
        Double distanceMeters,
        Integer quotedAmountCents,
        String failureReason,
        Instant createdAt,
        Instant updatedAt
) {
    public static RideRequestResponse fromEntity(RideRequestEntity entity) {
        return new RideRequestResponse(
                entity.getId(),
                entity.getCorrelationId(),
                entity.getRouteId(),
                entity.getPassengerId(),
                entity.getStatus(),
                entity.getDistanceMeters(),
                entity.getQuotedAmountCents(),
                entity.getFailureReason(),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }
}
