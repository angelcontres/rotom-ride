package com.carbook.rides.service;

import com.carbook.rides.domain.OutboxEventEntity;
import com.carbook.rides.domain.OutboxStatus;
import com.carbook.rides.messaging.EventPublisher;
import com.carbook.rides.repository.OutboxEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;

/**
 * Periodically dispatches PENDING outbox_events to RabbitMQ and marks them SENT only after Publisher Confirm.
 */
@Component
public class OutboxDispatcher {

    private static final Logger log = LoggerFactory.getLogger(OutboxDispatcher.class);
    private static final long MAX_BACKOFF_SECONDS = 30L;

    private final OutboxEventRepository outboxEventRepository;
    private final EventPublisher eventPublisher;
    private final TransactionTemplate transactionTemplate;
    private final int batchSize;
    private final boolean schedulerEnabled;

    public OutboxDispatcher(
            OutboxEventRepository outboxEventRepository,
            EventPublisher eventPublisher,
            TransactionTemplate transactionTemplate,
            @Value("${carbook.outbox.batch-size:50}") int batchSize,
            @Value("${carbook.outbox.scheduler-enabled:true}") boolean schedulerEnabled
    ) {
        this.outboxEventRepository = outboxEventRepository;
        this.eventPublisher = eventPublisher;
        this.transactionTemplate = transactionTemplate;
        this.batchSize = batchSize;
        this.schedulerEnabled = schedulerEnabled;
    }

    @Scheduled(fixedDelayString = "${carbook.outbox.poll-interval-ms:1000}")
    public void scheduledDispatch() {
        if (schedulerEnabled) {
            dispatchPending();
        }
    }

    public int dispatchPending() {
        List<OutboxEventEntity> pending = outboxEventRepository
                .findByStatusAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
                        OutboxStatus.PENDING,
                        Instant.now(),
                        PageRequest.of(0, batchSize)
                );

        int sentCount = 0;
        for (OutboxEventEntity event : pending) {
            if (dispatchSingle(event)) {
                sentCount++;
            }
        }
        return sentCount;
    }

    private boolean dispatchSingle(OutboxEventEntity event) {
        try {
            eventPublisher.publish(event.getRoutingKey(), event.getEventId(), event.getPayload());
            transactionTemplate.executeWithoutResult(status -> outboxEventRepository.findById(event.getId())
                    .ifPresent(found -> {
                        found.setStatus(OutboxStatus.SENT);
                        found.setSentAt(Instant.now());
                        outboxEventRepository.save(found);
                    }));
            return true;
        } catch (RuntimeException ex) {
            log.warn("Outbox dispatch failed for eventId={} (retry={}): {}",
                    event.getEventId(), event.getRetryCount(), ex.getMessage());
            transactionTemplate.executeWithoutResult(status -> outboxEventRepository.findById(event.getId())
                    .ifPresent(found -> {
                        int nextRetry = found.getRetryCount() + 1;
                        long backoffSeconds = Math.min(MAX_BACKOFF_SECONDS, 1L << Math.min(nextRetry - 1, 4));
                        found.setRetryCount(nextRetry);
                        found.setNextAttemptAt(Instant.now().plusSeconds(backoffSeconds));
                        outboxEventRepository.save(found);
                    }));
            return false;
        }
    }
}
