package com.carbook.rides.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.UUID;

/**
 * Request payload for POST /api/v1/ride-requests.
 */
public record CreateRideRequestPayload(
        @NotNull(message = "must not be null")
        UUID routeId,

        @NotBlank(message = "must not be blank")
        @Size(max = 100, message = "must be at most 100 characters")
        @Pattern(regexp = "^[A-Za-z0-9\\-_]+$", message = "must be alphanumeric with hyphens or underscores")
        String passengerId,

        @NotNull(message = "must not be null")
        @DecimalMin(value = "-90.0", message = "must be >= -90.0")
        @DecimalMax(value = "90.0", message = "must be <= 90.0")
        Double dropoffLat,

        @NotNull(message = "must not be null")
        @DecimalMin(value = "-180.0", message = "must be >= -180.0")
        @DecimalMax(value = "180.0", message = "must be <= 180.0")
        Double dropoffLng,

        boolean simulateTransientError,

        boolean simulatePermanentError
) {
}
