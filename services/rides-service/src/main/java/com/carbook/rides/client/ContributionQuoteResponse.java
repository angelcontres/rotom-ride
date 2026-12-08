package com.carbook.rides.client;

/**
 * Response body from POST /api/v1/contributions/quote on contributions-service.
 */
public record ContributionQuoteResponse(
        String passengerId,
        int quotedAmountCents,
        boolean walletExists,
        int currentBalanceCents
) {
}
