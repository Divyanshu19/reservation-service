package com.dropstore.reservation.api.dto;

import com.dropstore.reservation.domain.Drop;
import com.dropstore.reservation.domain.DropStatus;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Outbound representation of a {@link Drop}.
 */
public record DropResponse(
        Long id,
        String name,
        String description,
        int totalUnits,
        int availableUnits,
        BigDecimal unitPrice,
        String currency,
        Instant opensAt,
        Instant closesAt,
        DropStatus status,
        Instant createdAt
) {

    public static DropResponse from(Drop d) {
        return new DropResponse(
                d.getId(),
                d.getName(),
                d.getDescription(),
                d.getTotalUnits(),
                d.getAvailableUnits(),
                d.getUnitPrice(),
                d.getCurrency(),
                d.getOpensAt(),
                d.getClosesAt(),
                d.getStatus(),
                d.getCreatedAt()
        );
    }
}
