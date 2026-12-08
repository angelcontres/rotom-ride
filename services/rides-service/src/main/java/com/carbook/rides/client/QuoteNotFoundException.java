package com.carbook.rides.client;

/**
 * Raised when contributions-service cannot find the student wallet for quoting (maps to HTTP 404).
 */
public class QuoteNotFoundException extends RuntimeException {

    public QuoteNotFoundException(String message, Throwable cause) {
        super(message, cause);
    }
}
