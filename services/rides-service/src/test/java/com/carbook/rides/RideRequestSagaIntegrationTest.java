package com.carbook.rides;

import com.carbook.rides.client.ContributionQuoteClient;
import com.carbook.rides.client.ContributionQuoteResponse;
import com.carbook.rides.client.DownstreamServiceUnavailableException;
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
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RideRequestSagaIntegrationTest {

    @TestConfiguration
    static class StubDownstreamConfig {
        @Bean
        @Primary
        StubProximityEvaluator stubProximityEvaluator() {
            return new StubProximityEvaluator();
        }

        @Bean
        @Primary
        StubContributionQuoteClient stubContributionQuoteClient() {
            return new StubContributionQuoteClient();
        }
    }

    static class StubProximityEvaluator implements ProximityEvaluator {
        Supplier<ProximityEvaluation> behavior = () ->
                new ProximityEvaluation(true, 182.4, "eval-1", "within range");
        final AtomicInteger calls = new AtomicInteger(0);

        @Override
        public ProximityEvaluation evaluateDropoffProximity(
                String correlationId, String routeId, double routeEndLat, double routeEndLng,
                double dropoffLat, double dropoffLng, double maxDetourMeters
        ) {
            calls.incrementAndGet();
            return behavior.get();
        }
    }

    static class StubContributionQuoteClient implements ContributionQuoteClient {
        Supplier<ContributionQuoteResponse> behavior = () ->
                new ContributionQuoteResponse("student-ana", 100, true, 500);
        final AtomicInteger calls = new AtomicInteger(0);

        @Override
        public ContributionQuoteResponse requestQuote(
                String correlationId, String passengerId, double distanceMeters, int baseContributionCents
        ) {
            calls.incrementAndGet();
            return behavior.get();
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private RouteRepository routeRepository;

    @Autowired
    private RideRequestRepository rideRequestRepository;

    @Autowired
    private StubProximityEvaluator proximityEvaluator;

    @Autowired
    private StubContributionQuoteClient contributionQuoteClient;

    @BeforeEach
    void resetState() {
        rideRequestRepository.deleteAll();
        routeRepository.deleteAll();
        proximityEvaluator.calls.set(0);
        contributionQuoteClient.calls.set(0);
        proximityEvaluator.behavior = () ->
                new ProximityEvaluation(true, 182.4, "eval-1", "within range");
        contributionQuoteClient.behavior = () ->
                new ContributionQuoteResponse("student-ana", 100, true, 500);
    }

    private RouteEntity saveRoute(int totalSeats, int availableSeats) {
        return routeRepository.save(new RouteEntity(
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
    }

    @Test
    void postRideRequestHappyPathReservesSeatAndIsQueryable() throws Exception {
        RouteEntity route = saveRoute(3, 3);

        String payload = """
                {
                  "routeId": "%s",
                  "passengerId": "student-ana",
                  "dropoffLat": -0.221,
                  "dropoffLng": -78.511,
                  "simulateTransientError": false,
                  "simulatePermanentError": false
                }
                """.formatted(route.getId());

        MvcResult result = mockMvc.perform(post("/api/v1/ride-requests")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status", is("SEAT_RESERVED")))
                .andExpect(jsonPath("$.distanceMeters", is(182.4)))
                .andExpect(jsonPath("$.quotedAmountCents", is(100)))
                .andReturn();

        RouteEntity updatedRoute = routeRepository.findById(route.getId()).orElseThrow();
        assertThat(updatedRoute.getAvailableSeats()).isEqualTo(2);

        List<RideRequestEntity> requests = rideRequestRepository.findAll();
        assertThat(requests).hasSize(1);
        UUID requestId = requests.get(0).getId();

        mockMvc.perform(get("/api/v1/ride-requests/{requestId}", requestId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requestId", is(requestId.toString())))
                .andExpect(jsonPath("$.status", is("SEAT_RESERVED")));
        assertThat(result.getResponse().getContentAsString()).contains(requestId.toString());
    }

    @Test
    void postRideRequestOutOfRangeReturns422AndMarksFailedValidation() throws Exception {
        RouteEntity route = saveRoute(2, 2);
        proximityEvaluator.behavior = () ->
                new ProximityEvaluation(false, 1850.0, "eval-2", "too far");

        String payload = """
                {
                  "routeId": "%s",
                  "passengerId": "student-ana",
                  "dropoffLat": -0.35,
                  "dropoffLng": -78.60
                }
                """.formatted(route.getId());

        mockMvc.perform(post("/api/v1/ride-requests")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.distanceMeters", is(1850.0)));

        assertThat(routeRepository.findById(route.getId()).orElseThrow().getAvailableSeats()).isEqualTo(2);
        assertThat(rideRequestRepository.findAll())
                .singleElement()
                .extracting(RideRequestEntity::getStatus)
                .isEqualTo(RideRequestStatus.FAILED_VALIDATION);
    }

    @Test
    void postRideRequestWhenNoSeatsReturns409WithoutCallingDownstream() throws Exception {
        RouteEntity route = saveRoute(2, 0);

        String payload = """
                {
                  "routeId": "%s",
                  "passengerId": "student-ana",
                  "dropoffLat": -0.221,
                  "dropoffLng": -78.511
                }
                """.formatted(route.getId());

        mockMvc.perform(post("/api/v1/ride-requests")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isConflict());

        assertThat(proximityEvaluator.calls.get()).isZero();
        assertThat(contributionQuoteClient.calls.get()).isZero();
        assertThat(rideRequestRepository.findAll())
                .singleElement()
                .extracting(RideRequestEntity::getStatus)
                .isEqualTo(RideRequestStatus.FAILED_VALIDATION);
    }

    @Test
    void postRideRequestWhenGrpcUnavailableReturns503AndPreservesSeat() throws Exception {
        RouteEntity route = saveRoute(2, 2);
        proximityEvaluator.behavior = () -> {
            throw new DownstreamServiceUnavailableException(
                    "route-matcher-service", "DEADLINE_EXCEEDED", null);
        };

        String payload = """
                {
                  "routeId": "%s",
                  "passengerId": "student-ana",
                  "dropoffLat": -0.221,
                  "dropoffLng": -78.511
                }
                """.formatted(route.getId());

        mockMvc.perform(post("/api/v1/ride-requests")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.service", is("route-matcher-service")));

        assertThat(routeRepository.findById(route.getId()).orElseThrow().getAvailableSeats()).isEqualTo(2);
        assertThat(rideRequestRepository.findAll())
                .singleElement()
                .extracting(RideRequestEntity::getStatus)
                .isEqualTo(RideRequestStatus.FAILED_VALIDATION);
    }

    @Test
    void getRideRequestUnknownIdReturns404() throws Exception {
        mockMvc.perform(get("/api/v1/ride-requests/{requestId}", UUID.randomUUID()))
                .andExpect(status().isNotFound());
    }

    @Test
    void listAndSummaryExposePersistedHistoryFiltered() throws Exception {
        UUID routeId = saveRoute(3, 3).getId();
        rideRequestRepository.save(new RideRequestEntity(
                UUID.randomUUID(), UUID.randomUUID(), routeId, "student-ana",
                -0.221, -78.511, RideRequestStatus.CONFIRMED));
        rideRequestRepository.save(new RideRequestEntity(
                UUID.randomUUID(), UUID.randomUUID(), routeId, "student-ana",
                -0.221, -78.511, RideRequestStatus.FAILED_VALIDATION));
        rideRequestRepository.save(new RideRequestEntity(
                UUID.randomUUID(), UUID.randomUUID(), routeId, "student-luis",
                -0.221, -78.511, RideRequestStatus.SEAT_RESERVED));

        mockMvc.perform(get("/api/v1/ride-requests")
                        .param("passengerId", "student-ana"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", is(org.hamcrest.Matchers.hasSize(2))))
                .andExpect(jsonPath("$[0].passengerId", is("student-ana")))
                .andExpect(jsonPath("$[1].passengerId", is("student-ana")));

        mockMvc.perform(get("/api/v1/ride-requests")
                        .param("status", "CONFIRMED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", is(org.hamcrest.Matchers.hasSize(1))))
                .andExpect(jsonPath("$[0].status", is("CONFIRMED")));

        mockMvc.perform(get("/api/v1/ride-requests/summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.confirmed", is(1)))
                .andExpect(jsonPath("$.failedValidation", is(1)))
                .andExpect(jsonPath("$.seatReserved", is(1)))
                .andExpect(jsonPath("$.total", is(3)))
                .andExpect(jsonPath("$.outboxPending").exists());

        mockMvc.perform(get("/api/v1/ride-requests")
                        .param("status", "NOPE"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errors.status").exists());
    }
}
