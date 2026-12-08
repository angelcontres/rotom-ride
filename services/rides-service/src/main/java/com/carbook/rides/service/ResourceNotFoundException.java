package com.carbook.rides.service;

/**
 * Raised when a requested route or ride request does not exist (maps to HTTP 404).
 */
public class ResourceNotFoundException extends RuntimeException {

    public ResourceNotFoundException(String message) {
        super(message);
    }
}
