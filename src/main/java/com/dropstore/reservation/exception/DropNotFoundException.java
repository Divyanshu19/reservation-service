package com.dropstore.reservation.exception;

public class DropNotFoundException extends RuntimeException {
    public DropNotFoundException(Long dropId) {
        super("Drop not found: " + dropId);
    }
}
