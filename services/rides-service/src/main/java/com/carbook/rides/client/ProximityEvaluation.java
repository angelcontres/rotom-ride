package com.carbook.rides.client;

/**
 * Result of calling route-matcher-service EvaluateDropoffProximity over gRPC.
 */
public record ProximityEvaluation(
        boolean withinRange,
        double distanceMeters,
        String evaluationId,
        String reason
) {
}
