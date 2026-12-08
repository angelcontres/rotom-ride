package com.carbook.rides.messaging;

/**
 * Raised when RabbitMQ fails to confirm an outbox publication or is unreachable.
 */
public class PublishFailedException extends RuntimeException {

    public PublishFailedException(String message, Throwable cause) {
        super(message, cause);
    }

    public PublishFailedException(String message) {
        super(message);
    }
}
