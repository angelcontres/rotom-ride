package com.carbook.rides.client;

/**
 * Port for requesting a symbolic contribution quote and wallet check.
 */
public interface ContributionQuoteClient {

    ContributionQuoteResponse requestQuote(
            String correlationId,
            String passengerId,
            double distanceMeters,
            int baseContributionCents
    );
}
