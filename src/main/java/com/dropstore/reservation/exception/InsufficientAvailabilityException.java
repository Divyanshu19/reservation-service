package com.dropstore.reservation.exception;

public class InsufficientAvailabilityException extends RuntimeException {
    public InsufficientAvailabilityException(Long dropId, int requested, int available) {
        super("Drop %d has insufficient availability: requested=%d available=%d"
                .formatted(dropId, requested, available));
    }
}
