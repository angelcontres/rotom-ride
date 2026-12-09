package com.carbook.rides.api;

import com.carbook.rides.domain.RideRequestStatus;
import com.carbook.rides.dto.CreateRideRequestPayload;
import com.carbook.rides.dto.RideRequestResponse;
import com.carbook.rides.dto.RideRequestSummaryResponse;
import com.carbook.rides.service.RideSagaOrchestrator;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * REST endpoints for creating and querying Saga-orchestrated ride requests.
 */
@RestController
@RequestMapping("/api/v1/ride-requests")
public class RideRequestController {

    private final RideSagaOrchestrator orchestrator;

    public RideRequestController(RideSagaOrchestrator orchestrator) {
        this.orchestrator = orchestrator;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    public RideRequestResponse createRideRequest(
            @Valid @RequestBody CreateRideRequestPayload payload,
            @RequestHeader(value = "X-Correlation-Id", required = false) String correlationId
    ) {
        return orchestrator.requestSeat(payload, correlationId);
    }

    /** Persisted history (CBK-25/P11): filter by passengerId and/or status, newest first. */
    @GetMapping
    public List<RideRequestResponse> listRideRequests(
            @RequestParam(value = "passengerId", required = false) String passengerId,
            @RequestParam(value = "status", required = false) RideRequestStatus status
    ) {
        String passenger = (passengerId == null || passengerId.isBlank()) ? null : passengerId.trim();
        return orchestrator.listRideRequests(passenger, status);
    }

    /** Real counts by status + pending outbox (CBK-25). Literal route wins over /{requestId}. */
    @GetMapping("/summary")
    public RideRequestSummaryResponse getSummary() {
        return orchestrator.getSummary();
    }

    @GetMapping("/{requestId}")
    public RideRequestResponse getRideRequest(@PathVariable("requestId") UUID requestId) {
        return orchestrator.getRideRequest(requestId);
    }
}
