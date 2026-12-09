package com.carbook.rides;

import com.carbook.rides.client.ContributionQuoteClient;
import com.carbook.rides.client.ContributionQuoteResponse;
import com.carbook.rides.client.ProximityEvaluation;
import com.carbook.rides.client.ProximityEvaluator;
import com.carbook.rides.domain.RideRequestEntity;
import com.carbook.rides.domain.RideRequestStatus;
import com.carbook.rides.domain.RouteEntity;
import com.carbook.rides.repository.RideRequestRepository;
import com.carbook.rides.repository.RouteRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CBK-25/P13: concurrent seat requests over a limited route must never oversell:
 * exactly the available seats return 202, the rest 409, and available_seats stays >= 0.
 * Uses a real HTTP server (RANDOM_PORT) so threads race over HTTP like real clients.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class RideRequestConcurrencyIntegrationTest {

    @TestConfiguration
    static class StubDownstreamConfig {
        @Bean
        @Primary
        ProximityEvaluator stubProximityEvaluator() {
            return (correlationId, routeId, routeEndLat, routeEndLng, dropoffLat, dropoffLng, maxDetourMeters) ->
                    new ProximityEvaluation(true, 10.0, "eval-concurrent", "within range");
        }

        @Bean
        @Primary
        ContributionQuoteClient stubContributionQuoteClient() {
            return (correlationId, passengerId, distanceMeters, baseContributionCents) ->
                    new ContributionQuoteResponse(passengerId, 100, true, 500);
        }
    }

    @LocalServerPort
    private int port;

    @Autowired
    private RouteRepository routeRepository;

    @Autowired
    private RideRequestRepository rideRequestRepository;

    @BeforeEach
    void resetState() {
        rideRequestRepository.deleteAll();
        routeRepository.deleteAll();
    }

    private RouteEntity saveRoute(int seats) {
        return routeRepository.save(new RouteEntity(
                UUID.randomUUID(), "driver-1", "Ana Perez", "Kia Rio",
                "Campus Norte", "El Recreo", List.of(),
                -0.22, -78.51, 500, 100, seats, seats, "18:00"));
    }

    private List<Integer> fireConcurrently(UUID routeId, int threads) throws Exception {
        URI uri = URI.create("http://localhost:" + port + "/api/v1/ride-requests");
        String payload = """
                {
                  "routeId": "%s",
                  "passengerId": "student-ana",
                  "dropoffLat": -0.221,
                  "dropoffLng": -78.511,
                  "simulateTransientError": false,
                  "simulatePermanentError": false
                }
                """.formatted(routeId);

        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<>();
        HttpClient client = HttpClient.newHttpClient();
        try {
            for (int i = 0; i < threads; i++) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await(10, TimeUnit.SECONDS);
                    HttpRequest request = HttpRequest.newBuilder(uri)
                            .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                            .POST(HttpRequest.BodyPublishers.ofString(payload))
                            .build();
                    return client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
                }));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> future : futures) {
                statuses.add(future.get(60, TimeUnit.SECONDS));
            }
            return statuses;
        } finally {
            executor.shutdownNow();
        }
    }

    private void assertNoOversell(UUID routeId, int seats, List<Integer> statuses) {
        long accepted = statuses.stream().filter(s -> s == 202).count();
        long conflicts = statuses.stream().filter(s -> s == 409).count();

        assertThat(accepted).as("202 count").isEqualTo(seats);
        assertThat(accepted + conflicts).as("every response is 202 or 409").isEqualTo(statuses.size());

        RouteEntity route = routeRepository.findById(routeId).orElseThrow();
        assertThat(route.getAvailableSeats()).as("available_seats").isGreaterThanOrEqualTo(0);
        assertThat(route.getAvailableSeats()).isZero();

        List<RideRequestEntity> requests = rideRequestRepository.findAll().stream()
                .filter(r -> r.getRouteId().equals(routeId))
                .toList();
        long reserved = requests.stream()
                .filter(r -> r.getStatus() == RideRequestStatus.SEAT_RESERVED
                        || r.getStatus() == RideRequestStatus.CONFIRMED)
                .count();
        assertThat(reserved).as("successful reservations never exceed seats").isEqualTo(seats);
    }

    @Test
    void concurrentRequestsNeverOversellTwoSeats() throws Exception {
        RouteEntity route = saveRoute(2);
        List<Integer> statuses = fireConcurrently(route.getId(), 6);
        assertNoOversell(route.getId(), 2, statuses);
    }

    @Test
    void concurrentRequestsNeverOversellOneSeat() throws Exception {
        RouteEntity route = saveRoute(1);
        List<Integer> statuses = fireConcurrently(route.getId(), 4);
        assertNoOversell(route.getId(), 1, statuses);
    }
}
