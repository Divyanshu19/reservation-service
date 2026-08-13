package com.dropstore.reservation.api.dto;

import com.dropstore.reservation.domain.Reservation;
import com.dropstore.reservation.domain.ReservationStatus;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Outbound representation of a {@link Reservation}.
 *
 * <p>Mapped from the domain entity so that the API contract is stable
 * independent of internal persistence changes.
 */
public record ReservationResponse(
        String id,
        Long dropId,
        String dropName,
        String customerId,
        int units,
        BigDecimal totalPrice,
        String currency,
        ReservationStatus status,
        Instant expiresAt,
        Instant confirmedAt,
        Instant cancelledAt,
        Instant createdAt
) {

    public static ReservationResponse from(Reservation r) {
        return new ReservationResponse(
                r.getId(),
                r.getDrop().getId(),
                r.getDrop().getName(),
                r.getCustomerId(),
                r.getUnits(),
                r.getTotalPrice(),
                r.getDrop().getCurrency(),
                r.getStatus(),
                r.getExpiresAt(),
                r.getConfirmedAt(),
                r.getCancelledAt(),
                r.getCreatedAt()
        );
    }
}
