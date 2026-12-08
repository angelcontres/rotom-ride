package com.carbook.rides.domain;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Intermediate stop along a student carpool route, stored inside routes.waypoints JSONB.
 */
public record Waypoint(
        @NotBlank(message = "must not be blank")
        @Size(max = 120, message = "must be at most 120 characters")
        @Pattern(regexp = "^[\\p{L}0-9\\s.,\\-#()]+$", message = "contains invalid characters")
        String name,

        @NotNull(message = "must not be null")
        @DecimalMin(value = "-90.0", message = "must be >= -90.0")
        @DecimalMax(value = "90.0", message = "must be <= 90.0")
        Double lat,

        @NotNull(message = "must not be null")
        @DecimalMin(value = "-180.0", message = "must be >= -180.0")
        @DecimalMax(value = "180.0", message = "must be <= 180.0")
        Double lng
) {
}
