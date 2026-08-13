package com.dropstore.reservation.domain;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * A Reservation is a temporary hold on one or more units of a {@link Drop}.
 *
 * <p>The reservation progresses through a strict linear lifecycle:
 * {@code HELD → CONFIRMED | EXPIRED | CANCELLED}.
 * State transitions are enforced by domain methods rather than
 * left to callers, preventing invalid transitions.
 */
@Entity
@Table(name = "reservations")
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Reservation {

    @Id
    private String id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "drop_id", nullable = false)
    private Drop drop;

    @Column(nullable = false)
    private String customerId;

    @Column(nullable = false)
    private int units;

    /**
     * Total price for this reservation, captured as a snapshot at hold-creation
     * time ({@code unitPrice × units}).
     *
     * <p>Snapshotting the price protects against post-creation price changes on
     * the parent Drop and gives a clear audit trail of what the customer agreed to.
     *
     * <p>Stored as {@code DECIMAL(19,4)} — {@code double}/{@code float} are
     * never used for monetary values.
     */
    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal totalPrice;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private ReservationStatus status;

    /** Client-supplied idempotency key — unique index prevents duplicate holds. */
    @Column(unique = true)
    private String idempotencyKey;

    @Column(nullable = false)
    private Instant expiresAt;

    private Instant confirmedAt;
    private Instant cancelledAt;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    @PrePersist
    void prePersist() {
        if (this.id == null) {
            this.id = UUID.randomUUID().toString();
        }
        Instant now = Instant.now();
        this.createdAt = now;
        this.updatedAt = now;
    }

    @PreUpdate
    void preUpdate() {
        this.updatedAt = Instant.now();
    }

    // ------------------------------------------------------------------ //
    //  Business operations                                                 //
    // ------------------------------------------------------------------ //

    /**
     * Confirm this reservation.
     *
     * @throws IllegalStateException if the reservation is not currently HELD
     */
    public void confirm() {
        requireStatus(ReservationStatus.HELD, "confirm");
        requireNotExpired();
        this.status = ReservationStatus.CONFIRMED;
        this.confirmedAt = Instant.now();
    }

    /**
     * Cancel this reservation.
     *
     * @throws IllegalStateException if the reservation is not currently HELD
     */
    public void cancel() {
        requireStatus(ReservationStatus.HELD, "cancel");
        this.status = ReservationStatus.CANCELLED;
        this.cancelledAt = Instant.now();
    }

    /**
     * Expire this reservation (called by the expiry sweep).
     *
     * @throws IllegalStateException if the reservation is not currently HELD
     */
    public void expire() {
        requireStatus(ReservationStatus.HELD, "expire");
        this.status = ReservationStatus.EXPIRED;
    }

    /** Returns {@code true} if the hold TTL has passed and it is still HELD. */
    public boolean isExpired() {
        return this.status == ReservationStatus.HELD && Instant.now().isAfter(this.expiresAt);
    }

    // ------------------------------------------------------------------ //
    //  Helpers                                                             //
    // ------------------------------------------------------------------ //

    private void requireStatus(ReservationStatus required, String operation) {
        if (this.status != required) {
            throw new IllegalStateException(
                    "Cannot %s reservation %s: current status is %s".formatted(operation, id, status));
        }
    }

    private void requireNotExpired() {
        if (Instant.now().isAfter(this.expiresAt)) {
            throw new IllegalStateException(
                    "Cannot confirm reservation %s: hold has already expired".formatted(id));
        }
    }
}
