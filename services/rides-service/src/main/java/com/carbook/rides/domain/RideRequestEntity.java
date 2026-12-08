package com.carbook.rides.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Passenger seat request and Saga state persisted in rides_schema.ride_requests.
 */
@Entity
@Table(name = "ride_requests", schema = "rides_schema")
public class RideRequestEntity {

    @Id
    private UUID id;

    @Column(name = "correlation_id", nullable = false)
    private UUID correlationId;

    @Column(name = "route_id", nullable = false)
    private UUID routeId;

    @Column(name = "passenger_id", nullable = false, length = 100)
    private String passengerId;

    @Column(name = "dropoff_lat", nullable = false)
    private double dropoffLat;

    @Column(name = "dropoff_lng", nullable = false)
    private double dropoffLng;

    @Column(name = "distance_meters")
    private Double distanceMeters;

    @Column(name = "quoted_amount_cents")
    private Integer quotedAmountCents;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 40)
    private RideRequestStatus status;

    @Column(name = "failure_reason", length = 500)
    private String failureReason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected RideRequestEntity() {
    }

    public RideRequestEntity(
            UUID id,
            UUID correlationId,
            UUID routeId,
            String passengerId,
            double dropoffLat,
            double dropoffLng,
            RideRequestStatus status
    ) {
        this.id = id;
        this.correlationId = correlationId;
        this.routeId = routeId;
        this.passengerId = passengerId;
        this.dropoffLat = dropoffLat;
        this.dropoffLng = dropoffLng;
        this.status = status;
    }

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        if (this.id == null) {
            this.id = UUID.randomUUID();
        }
        if (this.correlationId == null) {
            this.correlationId = UUID.randomUUID();
        }
        if (this.createdAt == null) {
            this.createdAt = now;
        }
        this.updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        this.updatedAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public UUID getCorrelationId() {
        return correlationId;
    }

    public UUID getRouteId() {
        return routeId;
    }

    public String getPassengerId() {
        return passengerId;
    }

    public double getDropoffLat() {
        return dropoffLat;
    }

    public double getDropoffLng() {
        return dropoffLng;
    }

    public Double getDistanceMeters() {
        return distanceMeters;
    }

    public void setDistanceMeters(Double distanceMeters) {
        this.distanceMeters = distanceMeters;
    }

    public Integer getQuotedAmountCents() {
        return quotedAmountCents;
    }

    public void setQuotedAmountCents(Integer quotedAmountCents) {
        this.quotedAmountCents = quotedAmountCents;
    }

    public RideRequestStatus getStatus() {
        return status;
    }

    public void setStatus(RideRequestStatus status) {
        this.status = status;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public void setFailureReason(String failureReason) {
        this.failureReason = failureReason;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
