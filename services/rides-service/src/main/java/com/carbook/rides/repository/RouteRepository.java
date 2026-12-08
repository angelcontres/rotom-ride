package com.carbook.rides.repository;

import com.carbook.rides.domain.RouteEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

/**
 * JPA repository for rides_schema.routes.
 */
public interface RouteRepository extends JpaRepository<RouteEntity, UUID> {

    List<RouteEntity> findAllByOrderByCreatedAtDesc();

    List<RouteEntity> findByAvailableSeatsGreaterThanOrderByCreatedAtDesc(int minSeats);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE RouteEntity r SET r.availableSeats = r.availableSeats - 1 WHERE r.id = :routeId AND r.availableSeats > 0")
    int decrementAvailableSeatsIfAvailable(@Param("routeId") UUID routeId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE RouteEntity r SET r.availableSeats = r.availableSeats + 1 WHERE r.id = :routeId AND r.availableSeats < r.totalSeats")
    int incrementAvailableSeats(@Param("routeId") UUID routeId);
}
