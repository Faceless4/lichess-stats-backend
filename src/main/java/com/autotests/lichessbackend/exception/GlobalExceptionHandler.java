package com.autotests.lichessbackend.exception;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {
    @ExceptionHandler(NotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public Map<String, Object> handleNotFound(NotFoundException exception) {
        log.warn("Not found error: {}", exception.getMessage());
        return Map.of("timestamp", Instant.now(), "status", 404, "error", "Not Found", "message", exception.getMessage());
    }

    @ExceptionHandler(SyncException.class)
    @ResponseStatus(HttpStatus.BAD_GATEWAY)
    public Map<String, Object> handleSyncException(SyncException exception) {
        log.error("Sync error: {}", exception.getMessage(), exception);
        return Map.of("timestamp", Instant.now(), "status", 502, "error", "Sync Error", "message", exception.getMessage());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, Object> handleValidationException(MethodArgumentNotValidException exception) {
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        exception.getBindingResult().getFieldErrors().forEach(error -> fieldErrors.put(error.getField(), error.getDefaultMessage()));
        log.warn("Validation failed: {}", fieldErrors);
        return Map.of("timestamp", Instant.now(), "status", 400, "error", "Validation Failed", "message", "Request validation failed", "fieldErrors", fieldErrors);
    }

    @ExceptionHandler(NoResourceFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public Map<String, Object> handleNoResourceFound(NoResourceFoundException exception) {
        log.warn("Resource not found: {}", exception.getMessage());
        return Map.of("timestamp", Instant.now(), "status", 404, "error", "Not Found", "message", exception.getMessage());
    }

    @ExceptionHandler(ConflictException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public Map<String, Object> handleConflict(ConflictException exception) {
        return Map.of("status", 409, "message", exception.getMessage());
    }

    @ExceptionHandler(org.springframework.security.core.AuthenticationException.class)
    @ResponseStatus(HttpStatus.UNAUTHORIZED)
    public Map<String, Object> handleAuthentication() {
        return Map.of("status", 401, "message", "Invalid credentials");
    }

    @ExceptionHandler(org.springframework.security.access.AccessDeniedException.class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    public Map<String, Object> handleAccessDenied() {
        return Map.of("status", 403, "message", "Access denied");
    }

    @ExceptionHandler(org.springframework.http.converter.HttpMessageNotReadableException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, Object> handleUnreadableRequest() {
        return Map.of("status", 400, "message", "Invalid request body");
    }

    @ExceptionHandler(org.springframework.web.HttpRequestMethodNotSupportedException.class)
    @ResponseStatus(HttpStatus.METHOD_NOT_ALLOWED)
    public Map<String, Object> handleUnsupportedMethod() {
        return Map.of("status", 405, "message", "HTTP method is not supported for this endpoint");
    }

    @ExceptionHandler(Exception.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public Map<String, Object> handleGeneralException(Exception exception) {
        log.error("Unexpected application error", exception);
        return Map.of("timestamp", Instant.now(), "status", 500, "error", "Internal Server Error", "message", "Unexpected application error");
    }
}
