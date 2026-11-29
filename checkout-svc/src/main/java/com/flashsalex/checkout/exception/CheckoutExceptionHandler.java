package com.flashsalex.checkout.exception;

import com.flashsalex.checkout.client.CartServiceClient;
import com.flashsalex.checkout.client.ProductServiceClient;
import com.flashsalex.checkout.service.CheckoutService;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class CheckoutExceptionHandler {

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> handleIllegalArgument(
        IllegalArgumentException ex
    ) {
        return ResponseEntity.badRequest().body(Map.of("message", ex.getMessage()));
    }

    @ExceptionHandler(CheckoutService.CheckoutConflictException.class)
    public ResponseEntity<Map<String, String>> handleConflict(
        CheckoutService.CheckoutConflictException ex
    ) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
            .body(Map.of("message", ex.getMessage()));
    }

    @ExceptionHandler(CheckoutService.CheckoutNotFoundException.class)
    public ResponseEntity<Map<String, String>> handleNotFound(
        CheckoutService.CheckoutNotFoundException ex
    ) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
            .body(Map.of("message", ex.getMessage()));
    }

    @ExceptionHandler(CartServiceClient.CheckoutInputException.class)
    public ResponseEntity<Map<String, String>> handleInput(
        CartServiceClient.CheckoutInputException ex
    ) {
        return ResponseEntity.badRequest().body(Map.of("message", ex.getMessage()));
    }

    @ExceptionHandler({
        CartServiceClient.CheckoutDependencyException.class,
        ProductServiceClient.CheckoutDependencyException.class,
        CheckoutService.CheckoutUnavailableException.class
    })
    public ResponseEntity<Map<String, String>> handleDependency(RuntimeException ex) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
            .body(Map.of("message", ex.getMessage()));
    }
}
