package com.carbook.rides.client;

import com.carbook.rides.grpc.routematcher.v1.ProximityRequest;
import com.carbook.rides.grpc.routematcher.v1.ProximityResponse;
import com.carbook.rides.grpc.routematcher.v1.RouteMatcherServiceGrpc;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

/**
 * Synchronous gRPC client for route-matcher-service with explicit per-call deadline.
 */
@Component
public class RouteMatcherGrpcClient implements ProximityEvaluator {

    private static final String SERVICE_NAME = "route-matcher-service";

    private final ManagedChannel channel;
    private final RouteMatcherServiceGrpc.RouteMatcherServiceBlockingStub blockingStub;
    private final long deadlineMs;

    @Autowired
    public RouteMatcherGrpcClient(ClientProperties properties) {
        ClientProperties.RouteMatcherProperties cfg = properties.routeMatcher();
        this.channel = ManagedChannelBuilder
                .forAddress(cfg.host(), cfg.port())
                .usePlaintext()
                .build();
        this.blockingStub = RouteMatcherServiceGrpc.newBlockingStub(this.channel);
        this.deadlineMs = cfg.deadlineMs();
    }

    RouteMatcherGrpcClient(ManagedChannel channel, long deadlineMs) {
        this.channel = channel;
        this.blockingStub = RouteMatcherServiceGrpc.newBlockingStub(channel);
        this.deadlineMs = deadlineMs;
    }

    @Override
    @CircuitBreaker(name = "routeMatcherGrpc")
    public ProximityEvaluation evaluateDropoffProximity(
            String correlationId,
            String routeId,
            double routeEndLat,
            double routeEndLng,
            double dropoffLat,
            double dropoffLng,
            double maxDetourMeters
    ) {
        ProximityRequest request = ProximityRequest.newBuilder()
                .setCorrelationId(correlationId)
                .setRouteId(routeId)
                .setRouteEndLat(routeEndLat)
                .setRouteEndLng(routeEndLng)
                .setDropoffLat(dropoffLat)
                .setDropoffLng(dropoffLng)
                .setMaxDetourMeters(maxDetourMeters)
                .build();

        try {
            ProximityResponse response = blockingStub
                    .withDeadlineAfter(deadlineMs, TimeUnit.MILLISECONDS)
                    .evaluateDropoffProximity(request);
            return new ProximityEvaluation(
                    response.getIsWithinRange(),
                    response.getDistanceMeters(),
                    response.getEvaluationId(),
                    response.getReason()
            );
        } catch (StatusRuntimeException ex) {
            Status.Code code = ex.getStatus().getCode();
            if (code == Status.Code.INVALID_ARGUMENT) {
                throw new DownstreamBadRequestException(
                        "Invalid proximity evaluation arguments: " + ex.getStatus().getDescription(), ex
                );
            }
            if (code == Status.Code.DEADLINE_EXCEEDED || code == Status.Code.UNAVAILABLE) {
                throw new DownstreamServiceUnavailableException(
                        SERVICE_NAME,
                        "route-matcher-service unavailable or deadline exceeded (" + code + ")",
                        ex
                );
            }
            throw new DownstreamServiceUnavailableException(
                    SERVICE_NAME,
                    "Unexpected gRPC error from route-matcher-service (" + code + ")",
                    ex
            );
        }
    }

    @PreDestroy
    public void shutdown() {
        channel.shutdown();
    }
}
