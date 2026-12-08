package com.carbook.rides.service;

import com.carbook.rides.domain.RouteEntity;
import com.carbook.rides.dto.CreateRouteRequest;
import com.carbook.rides.dto.RouteResponse;
import com.carbook.rides.repository.RouteRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * Application service for publishing and querying student carpool routes.
 */
@Service
public class RouteService {

    private final RouteRepository routeRepository;

    public RouteService(RouteRepository routeRepository) {
        this.routeRepository = routeRepository;
    }

    @Transactional
    public RouteResponse createRoute(CreateRouteRequest request) {
        RouteEntity entity = new RouteEntity(
                UUID.randomUUID(),
                request.driverId().trim(),
                request.driverName().trim(),
                request.vehicleLabel().trim(),
                request.originName().trim(),
                request.destinationName().trim(),
                List.copyOf(request.waypoints()),
                request.endLat(),
                request.endLng(),
                request.maxDetourMeters(),
                request.contributionCents(),
                request.totalSeats(),
                request.totalSeats(),
                request.departureTime().trim()
        );
        RouteEntity saved = routeRepository.save(entity);
        return RouteResponse.fromEntity(saved);
    }

    @Transactional(readOnly = true)
    public List<RouteResponse> listRoutes(boolean availableOnly) {
        List<RouteEntity> entities = availableOnly
                ? routeRepository.findByAvailableSeatsGreaterThanOrderByCreatedAtDesc(0)
                : routeRepository.findAllByOrderByCreatedAtDesc();
        return entities.stream().map(RouteResponse::fromEntity).toList();
    }
}
