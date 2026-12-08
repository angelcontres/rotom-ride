package com.carbook.rides.dto;

import com.carbook.rides.domain.RouteEntity;
import com.carbook.rides.domain.Waypoint;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Response representation of a published student route.
 */
public record RouteResponse(
        UUID id,
        String driverId,
        String driverName,
        String vehicleLabel,
        String originName,
        String destinationName,
        List<Waypoint> waypoints,
        double endLat,
        double endLng,
        int maxDetourMeters,
        int contributionCents,
        int totalSeats,
        int availableSeats,
        String departureTime,
        Instant createdAt
) {
    public static RouteResponse fromEntity(RouteEntity entity) {
        return new RouteResponse(
                entity.getId(),
                entity.getDriverId(),
                entity.getDriverName(),
                entity.getVehicleLabel(),
                entity.getOriginName(),
                entity.getDestinationName(),
                entity.getWaypoints(),
                entity.getEndLat(),
                entity.getEndLng(),
                entity.getMaxDetourMeters(),
                entity.getContributionCents(),
                entity.getTotalSeats(),
                entity.getAvailableSeats(),
                entity.getDepartureTime(),
                entity.getCreatedAt()
        );
    }
}
