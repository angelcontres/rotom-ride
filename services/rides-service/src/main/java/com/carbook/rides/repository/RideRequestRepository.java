package com.carbook.rides.repository;

import com.carbook.rides.domain.RideRequestEntity;
import com.carbook.rides.domain.RideRequestStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * JPA repository for rides_schema.ride_requests.
 */
public interface RideRequestRepository extends JpaRepository<RideRequestEntity, UUID> {

    Optional<RideRequestEntity> findByCorrelationId(UUID correlationId);

    /** Persisted history for the user portal (CBK-25/P11), newest first. */
    List<RideRequestEntity> findByPassengerIdOrderByCreatedAtDesc(String passengerId);

    List<RideRequestEntity> findByStatusOrderByCreatedAtDesc(RideRequestStatus status);

    List<RideRequestEntity> findByPassengerIdAndStatusOrderByCreatedAtDesc(
            String passengerId, RideRequestStatus status);

    List<RideRequestEntity> findAllByOrderByCreatedAtDesc();

    long countByStatus(RideRequestStatus status);
}
