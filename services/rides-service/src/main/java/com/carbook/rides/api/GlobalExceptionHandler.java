package com.carbook.rides.api;

import com.carbook.rides.client.DownstreamBadRequestException;
import com.carbook.rides.client.DownstreamServiceUnavailableException;
import com.carbook.rides.client.QuoteNotFoundException;
import com.carbook.rides.service.DropoffOutOfRangeException;
import com.carbook.rides.service.NoSeatsAvailableException;
import com.carbook.rides.service.ResourceNotFoundException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Maps validation, malformed payload, and downstream client errors to standardized REST responses.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, Object>> handleValidationError(MethodArgumentNotValidException ex) {
        Map<String, List<String>> fieldErrors = new LinkedHashMap<>();
        for (FieldError error : ex.getBindingResult().getFieldErrors()) {
            fieldErrors
                    .computeIfAbsent(error.getField(), ignored -> new ArrayList<>())
                    .add(error.getDefaultMessage());
        }
        Map<String, Object> body = Map.of(
                "message", "Validation failed",
                "errors", fieldErrors
        );
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).body(body);
    }

    /** Invalid path/query type (e.g. unknown status enum, non-UUID id) -> 422 per field (CBK-25). */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Map<String, Object>> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        String field = ex.getName() != null ? ex.getName() : "parameter";
        String required = ex.getRequiredType() != null ? ex.getRequiredType().getSimpleName() : "valid value";
        Map<String, Object> body = Map.of(
                "message", "Validation failed",
                "errors", Map.of(field, List.of("must be a valid " + required))
        );
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).body(body);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, Object>> handleMalformedJson(HttpMessageNotReadableException ex) {
        Map<String, Object> body = Map.of(
                "message", "Malformed JSON request body",
                "errors", Map.of("body", List.of("invalid JSON syntax or field type"))
        );
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body);
    }

    @ExceptionHandler(DownstreamServiceUnavailableException.class)
    public ResponseEntity<Map<String, Object>> handleDownstreamUnavailable(DownstreamServiceUnavailableException ex) {
        Map<String, Object> body = Map.of(
                "message", ex.getMessage(),
                "service", ex.getServiceName()
        );
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(body);
    }

    @ExceptionHandler(CallNotPermittedException.class)
    public ResponseEntity<Map<String, Object>> handleCircuitBreakerOpen(CallNotPermittedException ex) {
        Map<String, Object> body = Map.of(
                "message", "Downstream circuit breaker is open",
                "circuitBreaker", ex.getCausingCircuitBreakerName()
        );
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(body);
    }

    @ExceptionHandler(DownstreamBadRequestException.class)
    public ResponseEntity<Map<String, Object>> handleDownstreamBadRequest(DownstreamBadRequestException ex) {
        Map<String, Object> body = Map.of("message", ex.getMessage());
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body);
    }

    @ExceptionHandler(QuoteNotFoundException.class)
    public ResponseEntity<Map<String, Object>> handleQuoteNotFound(QuoteNotFoundException ex) {
        Map<String, Object> body = Map.of("message", ex.getMessage());
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(body);
    }

    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<Map<String, Object>> handleResourceNotFound(ResourceNotFoundException ex) {
        Map<String, Object> body = Map.of("message", ex.getMessage());
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(body);
    }

    @ExceptionHandler(NoSeatsAvailableException.class)
    public ResponseEntity<Map<String, Object>> handleNoSeats(NoSeatsAvailableException ex) {
        Map<String, Object> body = Map.of("message", ex.getMessage());
        return ResponseEntity.status(HttpStatus.CONFLICT).body(body);
    }

    @ExceptionHandler(DropoffOutOfRangeException.class)
    public ResponseEntity<Map<String, Object>> handleDropoffOutOfRange(DropoffOutOfRangeException ex) {
        Map<String, Object> body = Map.of(
                "message", ex.getMessage(),
                "distanceMeters", ex.getDistanceMeters()
        );
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).body(body);
    }
}
