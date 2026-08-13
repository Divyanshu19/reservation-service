package com.dropstore.reservation.api.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * Request body for placing a hold on units of a drop.
 *
 * @param customerId     Opaque customer identifier — in a real system this
 *                       would come from a JWT/session; we accept it explicitly
 *                       here to keep the service self-contained.
 * @param units          Number of units to hold (1–10, configurable via app.reservation.max-units-per-hold).
 * @param idempotencyKey Optional client-generated key.  If the same key is
 *                       submitted twice, the second call returns the original
 *                       reservation rather than creating a duplicate.
 */
public record CreateHoldRequest(

        @NotBlank(message = "customerId must not be blank")
        String customerId,

        @NotNull(message = "units must not be null")
        @Min(value = 1, message = "units must be at least 1")
        @Max(value = 100, message = "units must not exceed 100")
        Integer units,

        String idempotencyKey
) {
}
