package com.carbook.rides.repository;

import com.carbook.rides.domain.OutboxEventEntity;
import com.carbook.rides.domain.OutboxStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * JPA repository for rides_schema.outbox_events.
 */
public interface OutboxEventRepository extends JpaRepository<OutboxEventEntity, UUID> {

    List<OutboxEventEntity> findByStatusAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
            OutboxStatus status,
            Instant now,
            Pageable pageable
    );

    List<OutboxEventEntity> findByCorrelationId(UUID correlationId);

    long countByStatus(OutboxStatus status);
}
