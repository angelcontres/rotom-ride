package com.carbook.rides.repository;

import com.carbook.rides.domain.RideRequestEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

/**
 * JPA repository for rides_schema.ride_requests.
 */
public interface RideRequestRepository extends JpaRepository<RideRequestEntity, UUID> {

    Optional<RideRequestEntity> findByCorrelationId(UUID correlationId);
}
