package com.dropstore.reservation.api;

import com.dropstore.reservation.api.dto.CreateHoldRequest;
import com.dropstore.reservation.api.dto.ReservationResponse;
import com.dropstore.reservation.service.ReservationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * REST endpoints for the reservation (hold) lifecycle.
 *
 * <pre>
 * POST   /api/v1/drops/{dropId}/reservations             – place a hold
 * POST   /api/v1/drops/{dropId}/reservations/{id}/confirm – confirm a hold
 * DELETE /api/v1/drops/{dropId}/reservations/{id}         – cancel a hold
 * GET    /api/v1/drops/{dropId}/reservations/{id}?customerId=X – get hold details
 * GET    /api/v1/customers/{customerId}/reservations       – list customer's holds
 * </pre>
 */
@RestController
@RequiredArgsConstructor
public class ReservationController {

    private final ReservationService reservationService;

    /**
     * Place a hold on units of a drop.
     * Returns 201 Created with the reservation in the body.
     * Supports idempotency: if {@code idempotencyKey} matches an existing HELD
     * reservation for this drop and customer, the original is returned.
     */
    @PostMapping("/api/v1/drops/{dropId}/reservations")
    public ResponseEntity<ReservationResponse> createHold(
            @PathVariable Long dropId,
            @Valid @RequestBody CreateHoldRequest request) {

        ReservationResponse response = reservationService.createHold(dropId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    /**
     * Confirm a held reservation, permanently claiming the units.
     * Only the owning customer (identified by {@code customerId} query param) may confirm.
     */
    @PostMapping("/api/v1/drops/{dropId}/reservations/{reservationId}/confirm")
    public ResponseEntity<ReservationResponse> confirmHold(
            @PathVariable Long dropId,
            @PathVariable String reservationId,
            @RequestParam String customerId) {

        ReservationResponse response = reservationService.confirmHold(reservationId, customerId);
        return ResponseEntity.ok(response);
    }

    /**
     * Cancel a held reservation, returning units to the pool.
     * Only the owning customer may cancel.
     */
    @DeleteMapping("/api/v1/drops/{dropId}/reservations/{reservationId}")
    public ResponseEntity<ReservationResponse> cancelHold(
            @PathVariable Long dropId,
            @PathVariable String reservationId,
            @RequestParam String customerId) {

        ReservationResponse response = reservationService.cancelHold(reservationId, customerId);
        return ResponseEntity.ok(response);
    }

    /**
     * Fetch a single reservation (owner only).
     */
    @GetMapping("/api/v1/drops/{dropId}/reservations/{reservationId}")
    public ResponseEntity<ReservationResponse> getReservation(
            @PathVariable Long dropId,
            @PathVariable String reservationId,
            @RequestParam String customerId) {

        return ResponseEntity.ok(reservationService.getReservation(reservationId, customerId));
    }

    /**
     * List all reservations for a customer across all drops.
     */
    @GetMapping("/api/v1/customers/{customerId}/reservations")
    public ResponseEntity<List<ReservationResponse>> getCustomerReservations(
            @PathVariable String customerId) {

        return ResponseEntity.ok(reservationService.getReservationsByCustomer(customerId));
    }
}
