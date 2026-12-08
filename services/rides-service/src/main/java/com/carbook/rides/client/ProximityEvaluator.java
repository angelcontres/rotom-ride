package com.carbook.rides.client;

/**
 * Port for evaluating passenger dropoff proximity against a driver route.
 */
public interface ProximityEvaluator {

    ProximityEvaluation evaluateDropoffProximity(
            String correlationId,
            String routeId,
            double routeEndLat,
            double routeEndLng,
            double dropoffLat,
            double dropoffLng,
            double maxDetourMeters
    );
}
