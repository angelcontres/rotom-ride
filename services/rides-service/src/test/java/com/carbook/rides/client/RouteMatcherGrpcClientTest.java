package com.carbook.rides.client;

import com.carbook.rides.grpc.routematcher.v1.ProximityRequest;
import com.carbook.rides.grpc.routematcher.v1.ProximityResponse;
import com.carbook.rides.grpc.routematcher.v1.RouteMatcherServiceGrpc;
import io.grpc.ManagedChannel;
import io.grpc.Server;
import io.grpc.Status;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.stub.StreamObserver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RouteMatcherGrpcClientTest {

    private Server server;
    private ManagedChannel channel;

    @AfterEach
    void cleanup() {
        if (channel != null) {
            channel.shutdownNow();
        }
        if (server != null) {
            server.shutdownNow();
        }
    }

    private RouteMatcherGrpcClient createClient(
            RouteMatcherServiceGrpc.RouteMatcherServiceImplBase impl,
            long deadlineMs
    ) throws Exception {
        String name = "route-matcher-test-" + UUID.randomUUID();
        server = InProcessServerBuilder.forName(name)
                .directExecutor()
                .addService(impl)
                .build()
                .start();
        channel = InProcessChannelBuilder.forName(name)
                .directExecutor()
                .build();
        return new RouteMatcherGrpcClient(channel, deadlineMs);
    }

    @Test
    void evaluateDropoffProximityReturnsEvaluationOnOk() throws Exception {
        RouteMatcherGrpcClient client = createClient(new RouteMatcherServiceGrpc.RouteMatcherServiceImplBase() {
            @Override
            public void evaluateDropoffProximity(
                    ProximityRequest request,
                    StreamObserver<ProximityResponse> responseObserver
            ) {
                responseObserver.onNext(ProximityResponse.newBuilder()
                        .setIsWithinRange(true)
                        .setDistanceMeters(182.4)
                        .setEvaluationId("eval-1")
                        .setReason("within detour")
                        .build());
                responseObserver.onCompleted();
            }
        }, 2000);

        ProximityEvaluation result = client.evaluateDropoffProximity(
                "corr-1", "route-1", -0.18, -78.48, -0.181, -78.485, 500.0
        );

        assertThat(result.withinRange()).isTrue();
        assertThat(result.distanceMeters()).isEqualTo(182.4);
        assertThat(result.evaluationId()).isEqualTo("eval-1");
    }

    @Test
    void evaluateDropoffProximityThrows503OnDeadlineExceeded() throws Exception {
        RouteMatcherGrpcClient client = createClient(new RouteMatcherServiceGrpc.RouteMatcherServiceImplBase() {
            @Override
            public void evaluateDropoffProximity(
                    ProximityRequest request,
                    StreamObserver<ProximityResponse> responseObserver
            ) {
                try {
                    Thread.sleep(200);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
                responseObserver.onNext(ProximityResponse.getDefaultInstance());
                responseObserver.onCompleted();
            }
        }, 50);

        assertThatThrownBy(() -> client.evaluateDropoffProximity(
                "corr-2", "route-1", -0.18, -78.48, -0.181, -78.485, 500.0
        ))
                .isInstanceOf(DownstreamServiceUnavailableException.class)
                .hasMessageContaining("DEADLINE_EXCEEDED");
    }

    @Test
    void evaluateDropoffProximityThrows503OnUnavailable() throws Exception {
        RouteMatcherGrpcClient client = createClient(new RouteMatcherServiceGrpc.RouteMatcherServiceImplBase() {
        }, 2000);
        server.shutdownNow();

        assertThatThrownBy(() -> client.evaluateDropoffProximity(
                "corr-3", "route-1", -0.18, -78.48, -0.181, -78.485, 500.0
        ))
                .isInstanceOf(DownstreamServiceUnavailableException.class);
    }

    @Test
    void evaluateDropoffProximityThrows400OnInvalidArgument() throws Exception {
        RouteMatcherGrpcClient client = createClient(new RouteMatcherServiceGrpc.RouteMatcherServiceImplBase() {
            @Override
            public void evaluateDropoffProximity(
                    ProximityRequest request,
                    StreamObserver<ProximityResponse> responseObserver
            ) {
                responseObserver.onError(Status.INVALID_ARGUMENT
                        .withDescription("dropoffLat out of range")
                        .asRuntimeException());
            }
        }, 2000);

        assertThatThrownBy(() -> client.evaluateDropoffProximity(
                "corr-4", "route-1", -0.18, -78.48, 95.0, -78.485, 500.0
        ))
                .isInstanceOf(DownstreamBadRequestException.class)
                .hasMessageContaining("dropoffLat out of range");
    }
}
