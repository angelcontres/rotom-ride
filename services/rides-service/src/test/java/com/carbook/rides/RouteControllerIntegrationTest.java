package com.carbook.rides;

import com.carbook.rides.domain.RideRequestEntity;
import com.carbook.rides.domain.RideRequestStatus;
import com.carbook.rides.domain.RouteEntity;
import com.carbook.rides.domain.Waypoint;
import com.carbook.rides.repository.RideRequestRepository;
import com.carbook.rides.repository.RouteRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RouteControllerIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private RouteRepository routeRepository;

    @Autowired
    private RideRequestRepository rideRequestRepository;

    @BeforeEach
    void cleanDatabase() {
        rideRequestRepository.deleteAll();
        routeRepository.deleteAll();
    }

    @Test
    void createAndListRoutesPersistsJsonbWaypointsAndSeats() throws Exception {
        String payload = """
                {
                  "driverId": "student-carlos",
                  "driverName": "Carlos Patino",
                  "vehicleLabel": "Chevrolet Spark Blanco",
                  "originName": "Campus Norte",
                  "destinationName": "Estacion El Recreo",
                  "waypoints": [
                    { "name": "Parque La Carolina", "lat": -0.1815, "lng": -78.4846 }
                  ],
                  "endLat": -0.2512,
                  "endLng": -78.5221,
                  "maxDetourMeters": 500,
                  "contributionCents": 100,
                  "totalSeats": 3,
                  "departureTime": "18:30"
                }
                """;

        mockMvc.perform(post("/api/v1/routes")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.driverId", is("student-carlos")))
                .andExpect(jsonPath("$.totalSeats", is(3)))
                .andExpect(jsonPath("$.availableSeats", is(3)))
                .andExpect(jsonPath("$.waypoints", hasSize(1)))
                .andExpect(jsonPath("$.waypoints[0].name", is("Parque La Carolina")));

        mockMvc.perform(get("/api/v1/routes"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].destinationName", is("Estacion El Recreo")));
    }

    @Test
    void listRoutesAvailableOnlyFiltersFullRoutes() throws Exception {
        routeRepository.save(new RouteEntity(
                UUID.randomUUID(),
                "driver-1",
                "Ana Perez",
                "Kia Rio",
                "Campus",
                "Centro",
                List.of(new Waypoint("Plaza", -0.20, -78.50)),
                -0.22,
                -78.51,
                400,
                100,
                2,
                0,
                "17:00"
        ));
        routeRepository.save(new RouteEntity(
                UUID.randomUUID(),
                "driver-2",
                "Luis Mora",
                "Suzuki Swift",
                "Campus",
                "Norte",
                List.of(),
                -0.15,
                -78.48,
                500,
                100,
                3,
                2,
                "17:30"
        ));

        mockMvc.perform(get("/api/v1/routes").param("availableOnly", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].driverId", is("driver-2")));
    }

    @Test
    void createRouteRejectsInvalidCoordinatesWith422() throws Exception {
        String invalidPayload = """
                {
                  "driverId": "student-carlos",
                  "driverName": "Carlos123",
                  "vehicleLabel": "Spark",
                  "originName": "Campus",
                  "destinationName": "Centro",
                  "waypoints": [],
                  "endLat": 95.5,
                  "endLng": -78.5,
                  "maxDetourMeters": 0,
                  "contributionCents": 100,
                  "totalSeats": 0,
                  "departureTime": "18:30"
                }
                """;

        mockMvc.perform(post("/api/v1/routes")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidPayload))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.message", is("Validation failed")))
                .andExpect(jsonPath("$.errors.endLat").exists())
                .andExpect(jsonPath("$.errors.totalSeats").exists())
                .andExpect(jsonPath("$.errors.driverName").exists());
    }

    @Test
    void rideRequestEntityMapsCorrelationIdAndSagaStatus() {
        RouteEntity route = routeRepository.save(new RouteEntity(
                UUID.randomUUID(),
                "driver-1",
                "Ana Perez",
                "Kia Rio",
                "Campus",
                "Centro",
                List.of(),
                -0.22,
                -78.51,
                400,
                100,
                2,
                2,
                "17:00"
        ));

        UUID correlationId = UUID.randomUUID();
        RideRequestEntity request = new RideRequestEntity(
                UUID.randomUUID(),
                correlationId,
                route.getId(),
                "student-ana",
                -0.219,
                -78.509,
                RideRequestStatus.PENDING_VALIDATION
        );
        RideRequestEntity saved = rideRequestRepository.save(request);

        assertThat(rideRequestRepository.findByCorrelationId(correlationId))
                .isPresent()
                .get()
                .satisfies(found -> {
                    assertThat(found.getId()).isEqualTo(saved.getId());
                    assertThat(found.getStatus()).isEqualTo(RideRequestStatus.PENDING_VALIDATION);
                    assertThat(found.getCreatedAt()).isNotNull();
                    assertThat(found.getUpdatedAt()).isNotNull();
                });
    }
}
