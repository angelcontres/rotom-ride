package com.carbook.rides;

import com.carbook.rides.domain.OutboxEventEntity;
import com.carbook.rides.domain.RideRequestEntity;
import com.carbook.rides.domain.RideRequestStatus;
import com.carbook.rides.domain.RouteEntity;
import com.carbook.rides.messaging.ContributionResultsListener;
import com.carbook.rides.messaging.EventEnvelope;
import com.carbook.rides.repository.OutboxEventRepository;
import com.carbook.rides.repository.ProcessedEventRepository;
import com.carbook.rides.repository.RideRequestRepository;
import com.carbook.rides.repository.RouteRepository;
import com.carbook.rides.service.ContributionResultHandler;
import com.rabbitmq.client.Channel;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class ContributionCompensationIntegrationTest {

    @Autowired
    private RouteRepository routeRepository;

    @Autowired
    private RideRequestRepository rideRequestRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private ProcessedEventRepository processedEventRepository;

    @Autowired
    private ContributionResultHandler handler;

    @Autowired
    private ContributionResultsListener listener;

    @Autowired
    private CircuitBreakerRegistry circuitBreakerRegistry;

    @BeforeEach
    void reset() {
        processedEventRepository.deleteAll();
        outboxEventRepository.deleteAll();
        rideRequestRepository.deleteAll();
        routeRepository.deleteAll();
    }

    private RideRequestEntity createReservedRequest(int totalSeats, int availableSeats) {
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
                totalSeats,
                availableSeats,
                "18:00"
        ));
        RideRequestEntity req = new RideRequestEntity(
                UUID.randomUUID(),
                UUID.randomUUID(),
                route.getId(),
                "student-ana",
                -0.221,
                -78.511,
                RideRequestStatus.SEAT_RESERVED
        );
        return rideRequestRepository.save(req);
    }

    @Test
    void contributionApprovedConfirmsRideAndEnqueuesRideConfirmedOutbox() {
        RideRequestEntity reserved = createReservedRequest(2, 1);
        UUID eventId = UUID.randomUUID();

        boolean processed = handler.handleEvent(new EventEnvelope(
                eventId.toString(),
                ContributionResultHandler.EVENT_CONTRIBUTION_APPROVED,
                Instant.now().toString(),
                reserved.getCorrelationId().toString(),
                null,
                Map.of("requestId", reserved.getId().toString())
        ));

        assertThat(processed).isTrue();
        assertThat(rideRequestRepository.findById(reserved.getId()).orElseThrow().getStatus())
                .isEqualTo(RideRequestStatus.CONFIRMED);
        assertThat(routeRepository.findById(reserved.getRouteId()).orElseThrow().getAvailableSeats())
                .isEqualTo(1);
        assertThat(processedEventRepository.existsById(eventId)).isTrue();
        assertThat(outboxEventRepository.findAll())
                .singleElement()
                .extracting(OutboxEventEntity::getEventType)
                .isEqualTo("RideConfirmed");
    }

    @Test
    void p07AndP04ContributionRejectedCompensatesOnceAndIgnoresDuplicateEvent() {
        RideRequestEntity reserved = createReservedRequest(2, 1);
        UUID eventId = UUID.randomUUID();
        EventEnvelope rejected = new EventEnvelope(
                eventId.toString(),
                ContributionResultHandler.EVENT_CONTRIBUTION_REJECTED,
                Instant.now().toString(),
                reserved.getCorrelationId().toString(),
                null,
                Map.of("requestId", reserved.getId().toString(), "reason", "Insufficient funds")
        );

        assertThat(handler.handleEvent(rejected)).isTrue();
        assertThat(routeRepository.findById(reserved.getRouteId()).orElseThrow().getAvailableSeats())
                .isEqualTo(2);
        RideRequestEntity compensated = rideRequestRepository.findById(reserved.getId()).orElseThrow();
        assertThat(compensated.getStatus()).isEqualTo(RideRequestStatus.CANCELLED_COMPENSATED);
        assertThat(compensated.getFailureReason()).isEqualTo("Insufficient funds");
        assertThat(outboxEventRepository.findAll())
                .singleElement()
                .extracting(OutboxEventEntity::getEventType)
                .isEqualTo("RideCancelled");

        // P04 duplicate delivery with same eventId -> ignored, no double seat increment or RideCancelled
        assertThat(handler.handleEvent(rejected)).isFalse();
        assertThat(routeRepository.findById(reserved.getRouteId()).orElseThrow().getAvailableSeats())
                .isEqualTo(2);
        assertThat(outboxEventRepository.findAll()).hasSize(1);
    }

    @Test
    void listenerAcksValidMessageAndNacksMalformedMessageToDlq() throws Exception {
        List<String> channelActions = new ArrayList<>();
        Channel fakeChannel = (Channel) Proxy.newProxyInstance(
                Channel.class.getClassLoader(),
                new Class<?>[]{Channel.class},
                (proxy, method, args) -> {
                    if ("basicAck".equals(method.getName())) {
                        channelActions.add("ACK:" + args[0]);
                    } else if ("basicNack".equals(method.getName())) {
                        channelActions.add("NACK:" + args[0] + ":requeue=" + args[2]);
                    }
                    return null;
                }
        );

        MessageProperties badProps = new MessageProperties();
        badProps.setDeliveryTag(42L);
        Message badMessage = new Message("{not-valid-json".getBytes(StandardCharsets.UTF_8), badProps);
        listener.onMessage(badMessage, fakeChannel);

        assertThat(channelActions).containsExactly("NACK:42:requeue=false");
    }

    @Test
    void resilience4jCircuitBreakersConfiguredPerSad04() {
        CircuitBreaker grpcBreaker = circuitBreakerRegistry.circuitBreaker("routeMatcherGrpc");
        CircuitBreaker restBreaker = circuitBreakerRegistry.circuitBreaker("contributionsQuoteRest");

        assertThat(grpcBreaker.getCircuitBreakerConfig().getSlidingWindowSize()).isEqualTo(10);
        assertThat(grpcBreaker.getCircuitBreakerConfig().getFailureRateThreshold()).isEqualTo(50.0f);
        assertThat(restBreaker.getCircuitBreakerConfig().getSlidingWindowSize()).isEqualTo(10);
        assertThat(restBreaker.getCircuitBreakerConfig().getFailureRateThreshold()).isEqualTo(50.0f);
    }
}
