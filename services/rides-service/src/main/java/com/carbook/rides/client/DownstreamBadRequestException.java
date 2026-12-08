package com.carbook.rides.client;

/**
 * Raised when a downstream service rejects the request as invalid arguments (maps to HTTP 400).
 */
public class DownstreamBadRequestException extends RuntimeException {

    public DownstreamBadRequestException(String message, Throwable cause) {
        super(message, cause);
    }
}
