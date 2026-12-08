package com.carbook.rides;

import com.carbook.rides.client.ContributionQuoteClient;
import com.carbook.rides.client.ContributionQuoteResponse;
import com.carbook.rides.client.ProximityEvaluation;
import com.carbook.rides.client.ProximityEvaluator;
import com.carbook.rides.domain.OutboxEventEntity;
import com.carbook.rides.domain.OutboxStatus;
import com.carbook.rides.domain.RouteEntity;
import com.carbook.rides.messaging.EventPublisher;
import com.carbook.rides.messaging.PublishFailedException;
import com.carbook.rides.repository.OutboxEventRepository;
import com.carbook.rides.repository.RideRequestRepository;
import com.carbook.rides.repository.RouteRepository;
import com.carbook.rides.service.OutboxDispatcher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class OutboxTransactionalIntegrationTest {

    @TestConfiguration
    static class OutboxStubConfig {
        @Bean
        @Primary
        ProximityEvaluator outboxStubProximity() {
            return (correlationId, routeId, rLat, rLng, dLat, dLng, maxDetour) ->
                    new ProximityEvaluation(true, 180.0, "eval-outbox", "ok");
        }

        @Bean
        @Primary
        ContributionQuoteClient outboxStubQuote() {
            return (correlationId, passengerId, distanceMeters, baseCents) ->
                    new ContributionQuoteResponse(passengerId, 100, true, 500);
        }

        @Bean
        @Primary
        RecordingEventPublisher recordingEventPublisher() {
            return new RecordingEventPublisher();
        }
    }

    static class RecordingEventPublisher implements EventPublisher {
        final AtomicBoolean failNextPublish = new AtomicBoolean(false);
        final List<UUID> publishedEventIds = new CopyOnWriteArrayList<>();

        @Override
        public void publish(String routingKey, UUID eventId, Object envelope) {
            if (failNextPublish.get()) {
                throw new PublishFailedException("Simulated RabbitMQ outage");
            }
            publishedEventIds.add(eventId);
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private RouteRepository routeRepository;

    @Autowired
    private RideRequestRepository rideRequestRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private OutboxDispatcher outboxDispatcher;

    @Autowired
    private RecordingEventPublisher recordingEventPublisher;

    @BeforeEach
    void reset() {
        outboxEventRepository.deleteAll();
        rideRequestRepository.deleteAll();
        routeRepository.deleteAll();
        recordingEventPublisher.failNextPublish.set(false);
        recordingEventPublisher.publishedEventIds.clear();
    }

    @Test
    void p08OutboxPersistsPendingWithSeatLockAndRecoversAfterBrokerOutage() throws Exception {
        RouteEntity route = routeRepository.save(new RouteEntity(
                UUID.randomUUID(),
                "driver-1",
                "Ana Perez",
                "Kia Rio",
                "Campus Norte",
                "El Recreo",
                List.of(),
                -0.22,
                -78.51,
                500,
                100,
                2,
                2,
                "18:00"
        ));

        String payload = """
                {
                  "routeId": "%s",
                  "passengerId": "student-ana",
                  "dropoffLat": -0.221,
                  "dropoffLng": -78.511
                }
                """.formatted(route.getId());

        // Simulate RabbitMQ down during reservation
        recordingEventPublisher.failNextPublish.set(true);

        mockMvc.perform(post("/api/v1/ride-requests")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isAccepted());

        assertThat(routeRepository.findById(route.getId()).orElseThrow().getAvailableSeats()).isEqualTo(1);
        List<OutboxEventEntity> pendingEvents = outboxEventRepository.findAll();
        assertThat(pendingEvents).hasSize(1);
        OutboxEventEntity event = pendingEvents.get(0);
        assertThat(event.getStatus()).isEqualTo(OutboxStatus.PENDING);
        assertThat(event.getEventType()).isEqualTo("SeatReserved");
        assertThat(event.getRoutingKey()).isEqualTo("ride.seat.reserved");

        // Dispatch attempt while broker is still down -> stays PENDING with retryCount = 1
        int sentWhileDown = outboxDispatcher.dispatchPending();
        assertThat(sentWhileDown).isZero();
        OutboxEventEntity afterFailure = outboxEventRepository.findById(event.getId()).orElseThrow();
        assertThat(afterFailure.getStatus()).isEqualTo(OutboxStatus.PENDING);
        assertThat(afterFailure.getRetryCount()).isEqualTo(1);

        // Broker recovers; force nextAttemptAt into the past and dispatch
        afterFailure.setNextAttemptAt(Instant.now().minusSeconds(1));
        outboxEventRepository.save(afterFailure);
        recordingEventPublisher.failNextPublish.set(false);

        int sentAfterRecovery = outboxDispatcher.dispatchPending();
        assertThat(sentAfterRecovery).isEqualTo(1);

        OutboxEventEntity afterRecovery = outboxEventRepository.findById(event.getId()).orElseThrow();
        assertThat(afterRecovery.getStatus()).isEqualTo(OutboxStatus.SENT);
        assertThat(afterRecovery.getSentAt()).isNotNull();
        assertThat(recordingEventPublisher.publishedEventIds).containsExactly(event.getEventId());
    }
}
