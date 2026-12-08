package com.carbook.rides.repository;

import com.carbook.rides.domain.ProcessedEventEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

/**
 * JPA repository for rides_schema.processed_events.
 */
public interface ProcessedEventRepository extends JpaRepository<ProcessedEventEntity, UUID> {
}
