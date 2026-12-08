package com.kestrelbank.core.api;

import static com.kestrelbank.core.api.LegacyFormat.ERROR;

import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/** Every API failure is a Liberty-style {@code {"errorMessage": ...}} body. */
@RestControllerAdvice(basePackageClasses = ApiExceptionHandler.class)
public class ApiExceptionHandler {

    @ExceptionHandler(ProgramGateway.ProgramNotPortedException.class)
    public ResponseEntity<Map<String, Object>> notPorted(ProgramGateway.ProgramNotPortedException e) {
        return ResponseEntity.status(501).body(Map.of(ERROR, e.getMessage()));
    }

    @ExceptionHandler(ProgramGateway.ProgramAbendException.class)
    public ResponseEntity<Map<String, Object>> abend(ProgramGateway.ProgramAbendException e) {
        return ResponseEntity.status(500).body(Map.of(ERROR, e.getMessage()));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, Object>> unreadable(HttpMessageNotReadableException e) {
        return ResponseEntity.status(400).body(Map.of(ERROR, "Request body is not valid JSON for this resource"));
    }

    @ExceptionHandler({MethodArgumentTypeMismatchException.class, NumberFormatException.class})
    public ResponseEntity<Map<String, Object>> badNumber(Exception e) {
        return ResponseEntity.status(400).body(Map.of(ERROR, "Invalid number: " + e.getMessage()));
    }
}
