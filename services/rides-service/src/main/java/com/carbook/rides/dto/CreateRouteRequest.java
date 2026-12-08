package com.carbook.rides.dto;

import com.carbook.rides.domain.Waypoint;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * Request payload for POST /api/v1/routes, validated against the SAD-03 contract.
 */
public record CreateRouteRequest(
        @NotBlank(message = "must not be blank")
        @Size(max = 100, message = "must be at most 100 characters")
        @Pattern(regexp = "^[A-Za-z0-9\\-_]+$", message = "must be alphanumeric with hyphens or underscores")
        String driverId,

        @NotBlank(message = "must not be blank")
        @Size(min = 2, max = 120, message = "must be between 2 and 120 characters")
        @Pattern(regexp = "^[\\p{L}]+(?:[ '\\-][\\p{L}]+)*$", message = "must contain only alphabetic characters")
        String driverName,

        @NotBlank(message = "must not be blank")
        @Size(max = 120, message = "must be at most 120 characters")
        @Pattern(regexp = "^[\\p{L}0-9\\s.,\\-#()]+$", message = "contains invalid characters")
        String vehicleLabel,

        @NotBlank(message = "must not be blank")
        @Size(max = 160, message = "must be at most 160 characters")
        @Pattern(regexp = "^[\\p{L}0-9\\s.,\\-#()]+$", message = "contains invalid characters")
        String originName,

        @NotBlank(message = "must not be blank")
        @Size(max = 160, message = "must be at most 160 characters")
        @Pattern(regexp = "^[\\p{L}0-9\\s.,\\-#()]+$", message = "contains invalid characters")
        String destinationName,

        @NotNull(message = "must not be null")
        @Valid
        List<Waypoint> waypoints,

        @NotNull(message = "must not be null")
        @DecimalMin(value = "-90.0", message = "must be >= -90.0")
        @DecimalMax(value = "90.0", message = "must be <= 90.0")
        Double endLat,

        @NotNull(message = "must not be null")
        @DecimalMin(value = "-180.0", message = "must be >= -180.0")
        @DecimalMax(value = "180.0", message = "must be <= 180.0")
        Double endLng,

        @NotNull(message = "must not be null")
        @Min(value = 1, message = "must be at least 1 meter")
        @Max(value = 50000, message = "must be at most 50000 meters")
        Integer maxDetourMeters,

        @NotNull(message = "must not be null")
        @Min(value = 0, message = "must be >= 0")
        @Max(value = 100000, message = "must be <= 100000 cents")
        Integer contributionCents,

        @NotNull(message = "must not be null")
        @Min(value = 1, message = "must be at least 1 seat")
        @Max(value = 20, message = "must be at most 20 seats")
        Integer totalSeats,

        @NotBlank(message = "must not be blank")
        @Size(max = 64, message = "must be at most 64 characters")
        String departureTime
) {
}
