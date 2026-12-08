package com.carbook.rides.repository;

import com.carbook.rides.domain.RouteEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

/**
 * JPA repository for rides_schema.routes.
 */
public interface RouteRepository extends JpaRepository<RouteEntity, UUID> {

    List<RouteEntity> findAllByOrderByCreatedAtDesc();

    List<RouteEntity> findByAvailableSeatsGreaterThanOrderByCreatedAtDesc(int minSeats);
}
