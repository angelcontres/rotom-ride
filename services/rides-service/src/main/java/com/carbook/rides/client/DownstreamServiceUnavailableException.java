package com.carbook.rides.client;

/**
 * Raised when a downstream service is unreachable or exceeds its deadline (maps to HTTP 503).
 */
public class DownstreamServiceUnavailableException extends RuntimeException {

    private final String serviceName;

    public DownstreamServiceUnavailableException(String serviceName, String message, Throwable cause) {
        super(message, cause);
        this.serviceName = serviceName;
    }

    public String getServiceName() {
        return serviceName;
    }
}
