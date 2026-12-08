package com.carbook.rides.service;

/**
 * Raised when the dropoff point exceeds the route max detour (maps to HTTP 422).
 */
public class DropoffOutOfRangeException extends RuntimeException {

    private final double distanceMeters;

    public DropoffOutOfRangeException(String message, double distanceMeters) {
        super(message);
        this.distanceMeters = distanceMeters;
    }

    public double getDistanceMeters() {
        return distanceMeters;
    }
}
