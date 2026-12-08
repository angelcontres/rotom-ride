package com.carbook.rides.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Student driver route published in rides_schema.routes.
 */
@Entity
@Table(name = "routes", schema = "rides_schema")
public class RouteEntity {

    @Id
    private UUID id;

    @Column(name = "driver_id", nullable = false, length = 100)
    private String driverId;

    @Column(name = "driver_name", nullable = false, length = 120)
    private String driverName;

    @Column(name = "vehicle_label", nullable = false, length = 120)
    private String vehicleLabel;

    @Column(name = "origin_name", nullable = false, length = 160)
    private String originName;

    @Column(name = "destination_name", nullable = false, length = 160)
    private String destinationName;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "waypoints", nullable = false, columnDefinition = "jsonb")
    private List<Waypoint> waypoints;

    @Column(name = "end_lat", nullable = false)
    private double endLat;

    @Column(name = "end_lng", nullable = false)
    private double endLng;

    @Column(name = "max_detour_meters", nullable = false)
    private int maxDetourMeters;

    @Column(name = "contribution_cents", nullable = false)
    private int contributionCents;

    @Column(name = "total_seats", nullable = false)
    private int totalSeats;

    @Column(name = "available_seats", nullable = false)
    private int availableSeats;

    @Column(name = "departure_time", nullable = false, length = 64)
    private String departureTime;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected RouteEntity() {
    }

    public RouteEntity(
            UUID id,
            String driverId,
            String driverName,
            String vehicleLabel,
            String originName,
            String destinationName,
            List<Waypoint> waypoints,
            double endLat,
            double endLng,
            int maxDetourMeters,
            int contributionCents,
            int totalSeats,
            int availableSeats,
            String departureTime
    ) {
        this.id = id;
        this.driverId = driverId;
        this.driverName = driverName;
        this.vehicleLabel = vehicleLabel;
        this.originName = originName;
        this.destinationName = destinationName;
        this.waypoints = waypoints;
        this.endLat = endLat;
        this.endLng = endLng;
        this.maxDetourMeters = maxDetourMeters;
        this.contributionCents = contributionCents;
        this.totalSeats = totalSeats;
        this.availableSeats = availableSeats;
        this.departureTime = departureTime;
    }

    @PrePersist
    void onCreate() {
        if (this.id == null) {
            this.id = UUID.randomUUID();
        }
        if (this.createdAt == null) {
            this.createdAt = Instant.now();
        }
        if (this.waypoints == null) {
            this.waypoints = List.of();
        }
    }

    public UUID getId() {
        return id;
    }

    public String getDriverId() {
        return driverId;
    }

    public String getDriverName() {
        return driverName;
    }

    public String getVehicleLabel() {
        return vehicleLabel;
    }

    public String getOriginName() {
        return originName;
    }

    public String getDestinationName() {
        return destinationName;
    }

    public List<Waypoint> getWaypoints() {
        return waypoints;
    }

    public double getEndLat() {
        return endLat;
    }

    public double getEndLng() {
        return endLng;
    }

    public int getMaxDetourMeters() {
        return maxDetourMeters;
    }

    public int getContributionCents() {
        return contributionCents;
    }

    public int getTotalSeats() {
        return totalSeats;
    }

    public int getAvailableSeats() {
        return availableSeats;
    }

    public String getDepartureTime() {
        return departureTime;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
