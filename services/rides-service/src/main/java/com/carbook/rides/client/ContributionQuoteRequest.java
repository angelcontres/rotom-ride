package com.carbook.rides.client;

/**
 * Request body for POST /api/v1/contributions/quote on contributions-service.
 */
public record ContributionQuoteRequest(
        String correlationId,
        String passengerId,
        double distanceMeters,
        int baseContributionCents
) {
}
