package com.dropstore.reservation.messaging;

import com.dropstore.reservation.domain.ReservationStatus;
import lombok.Builder;

import java.time.Instant;

/**
 * Immutable event payload published to RabbitMQ for every reservation
 * lifecycle transition.
 *
 * <p>Keeping the event as a plain record / value object (no JPA annotations,
 * no circular references) ensures clean JSON serialisation and decouples the
 * messaging contract from the persistence model.
 */
@Builder
public record ReservationEvent(
        String reservationId,
        Long dropId,
        String dropName,
        String customerId,
        int units,
        ReservationStatus status,
        Instant occurredAt
) {
}
