package com.carbook.rides.service;

/**
 * Raised when a route has zero available seats (maps to HTTP 409 Conflict).
 */
public class NoSeatsAvailableException extends RuntimeException {

    public NoSeatsAvailableException(String message) {
        super(message);
    }
}
