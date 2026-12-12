package com.aic.core.system.api;

import java.time.Instant;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice
public class ApiExceptionHandler {
    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Map<String, Object>> handleStatus(ResponseStatusException ex) {
        return ResponseEntity.status(ex.getStatusCode()).body(Map.of(
            "error", Map.of("code", ex.getStatusCode().toString(), "message", ex.getReason() == null ? "Request failed" : ex.getReason()),
            "timestamp", Instant.now().toString()
        ));
    }
    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<Map<String, Object>> handleValidation(MethodArgumentNotValidException ex) {
        var details = ex.getBindingResult().getFieldErrors().stream()
            .map(e -> Map.of("field", e.getField(), "message", e.getDefaultMessage() == null ? "Invalid value" : e.getDefaultMessage())).toList();
        return ResponseEntity.unprocessableEntity().body(Map.of(
            "error", Map.of("code", "VALIDATION_ERROR", "message", "Request validation failed", "details", details),
            "timestamp", Instant.now().toString()));
    }
    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<Map<String, Object>> handleIllegalArgument(IllegalArgumentException ex) {
        return ResponseEntity.badRequest().body(Map.of(
            "error", Map.of("code", "INVALID_ARGUMENT", "message", ex.getMessage() == null ? "Invalid argument" : ex.getMessage()),
            "timestamp", Instant.now().toString()));
    }
    @ExceptionHandler(Exception.class)
    ResponseEntity<Map<String, Object>> handleUnexpected(Exception ex) {
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of(
            "error", Map.of("code", "INTERNAL_ERROR", "message", "An unexpected error occurred"),
            "timestamp", Instant.now().toString()));
    }
}
