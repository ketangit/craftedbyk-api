package com.craftedbyk.api.config;

import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

/**
 * Errors as {@code {"error":"..."}}. Messages are fixed strings or validation text, never echoes.
 */
@RestControllerAdvice
public class ApiExceptionHandler {

  @ExceptionHandler(IllegalArgumentException.class)
  @ResponseStatus(HttpStatus.BAD_REQUEST)
  public Map<String, String> badRequest(IllegalArgumentException ex) {
    return Map.of("error", ex.getMessage() == null ? "invalid request" : ex.getMessage());
  }

  @ExceptionHandler(MethodArgumentNotValidException.class)
  @ResponseStatus(HttpStatus.BAD_REQUEST)
  public Map<String, String> invalid(MethodArgumentNotValidException ex) {
    var fe = ex.getBindingResult().getFieldErrors().stream().findFirst();
    String msg = fe.map(f -> f.getField() + " " + f.getDefaultMessage()).orElse("invalid request");
    return Map.of("error", msg);
  }

  @ExceptionHandler(ResponseStatusException.class)
  public ResponseEntity<Map<String, String>> status(ResponseStatusException ex) {
    String reason = ex.getReason() == null ? "error" : ex.getReason();
    return ResponseEntity.status(ex.getStatusCode()).body(Map.of("error", reason));
  }
}
