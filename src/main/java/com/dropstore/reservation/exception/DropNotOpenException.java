package com.dropstore.reservation.exception;

import com.dropstore.reservation.domain.DropStatus;

public class DropNotOpenException extends RuntimeException {
    public DropNotOpenException(Long dropId, DropStatus status) {
        super("Drop %d is not accepting holds (status=%s)".formatted(dropId, status));
    }
}
