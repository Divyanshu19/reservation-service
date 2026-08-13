package com.dropstore.reservation.exception;

/**
 * Thrown when a hold creation is rejected because the supplied idempotency key
 * has already been used and the matching reservation is in a terminal state
 * (i.e. it cannot be returned as an idempotent success).
 */
public class DuplicateHoldException extends RuntimeException {
    public DuplicateHoldException(String idempotencyKey) {
        super("Idempotency key already used: " + idempotencyKey);
    }
}
