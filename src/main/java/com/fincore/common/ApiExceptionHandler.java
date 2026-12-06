package com.fincore.common;

import jakarta.validation.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import java.time.Instant;
import java.util.Map;

@RestControllerAdvice
public class ApiExceptionHandler {
    @ExceptionHandler(ApiException.class) ResponseEntity<?> handle(ApiException e) { return response(e.status(), e.getMessage()); }
    @ExceptionHandler(AccessDeniedException.class) ResponseEntity<?> forbidden(AccessDeniedException e) { return response(HttpStatus.FORBIDDEN, "You do not have permission to perform this action"); }
    @ExceptionHandler(MethodArgumentNotValidException.class) ResponseEntity<?> validation(MethodArgumentNotValidException e) {
        String message = e.getBindingResult().getFieldErrors().stream().map(x -> x.getField()+": "+x.getDefaultMessage()).findFirst().orElse("Invalid request");
        return response(HttpStatus.BAD_REQUEST, message);
    }
    @ExceptionHandler({ConstraintViolationException.class, IllegalArgumentException.class}) ResponseEntity<?> invalid(Exception e) { return response(HttpStatus.BAD_REQUEST, e.getMessage()); }
    @ExceptionHandler(DataIntegrityViolationException.class) ResponseEntity<?> conflict() { return response(HttpStatus.CONFLICT, "Request conflicts with existing data"); }
    @ExceptionHandler(Exception.class) ResponseEntity<?> unexpected() { return response(HttpStatus.INTERNAL_SERVER_ERROR, "An unexpected error occurred"); }
    private ResponseEntity<?> response(HttpStatus status, String message) { return ResponseEntity.status(status).body(Map.of("timestamp", Instant.now(), "status", status.value(), "error", status.getReasonPhrase(), "message", message)); }
}
