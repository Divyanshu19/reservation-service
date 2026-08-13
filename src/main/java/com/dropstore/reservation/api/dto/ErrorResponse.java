package com.dropstore.reservation.api.dto;

import java.time.Instant;
import java.util.List;

/**
 * Standardised error envelope returned for all 4xx/5xx responses.
 */
public record ErrorResponse(
        int status,
        String error,
        String message,
        Instant timestamp,
        List<String> details
) {

    public static ErrorResponse of(int status, String error, String message) {
        return new ErrorResponse(status, error, message, Instant.now(), List.of());
    }

    public static ErrorResponse of(int status, String error, String message, List<String> details) {
        return new ErrorResponse(status, error, message, Instant.now(), details);
    }
}
