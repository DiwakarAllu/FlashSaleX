package com.flashsalex.gateway.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.ResourceAccessException;

@RestControllerAdvice
public class GatewayExceptionHandler {

    @ExceptionHandler(ResourceAccessException.class)
    public ResponseEntity<GatewayError> handleUnavailableUpstream(ResourceAccessException exception) {
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
            .body(new GatewayError("Upstream service unavailable"));
    }

    public record GatewayError(String error) {}
}
