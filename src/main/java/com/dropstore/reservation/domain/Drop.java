package com.dropstore.reservation.domain;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * A Drop represents a limited-availability release event.
 *
 * <p>Concurrency note: {@code availableUnits} is mutated only inside a
 * {@code SELECT ... FOR UPDATE} transaction boundary (pessimistic write lock),
 * ensuring that concurrent hold requests never oversell.  The {@code version}
 * field supports JPA optimistic locking as an additional safety net for
 * read-side caches that may write back stale state.
 *
 * <p>Money rule: {@code unitPrice} is stored as {@link java.math.BigDecimal}
 * mapped to {@code DECIMAL(19,4)}.  {@code double} and {@code float} are
 * never used for monetary values — they cannot represent decimal fractions
 * exactly and silently accumulate rounding error.
 */
@Entity
@Table(name = "drops")
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Drop {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String name;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(nullable = false)
    private int totalUnits;

    @Column(nullable = false)
    private int availableUnits;

    /**
     * Price per unit in the drop.
     *
     * <p>Stored as {@code DECIMAL(19,4)} — sufficient precision for any
     * real-world currency without floating-point rounding loss.
     */
    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal unitPrice;

    /**
     * ISO-4217 currency code (e.g. {@code "USD"}, {@code "EUR"}, {@code "GBP"}).
     */
    @Column(nullable = false, length = 3)
    private String currency;

    @Column(nullable = false)
    private Instant opensAt;

    private Instant closesAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private DropStatus status;

    @Version
    private long version;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    @PrePersist
    void prePersist() {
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
     * Attempt to reserve {@code units} from this drop.
     *
     * @throws IllegalStateException    if the drop is not OPEN
     * @throws IllegalArgumentException if there are not enough units available
     */
    public void reserveUnits(int units) {
        if (this.status != DropStatus.OPEN) {
            throw new IllegalStateException(
                    "Drop %d is not open for reservations (status=%s)".formatted(id, status));
        }
        if (this.availableUnits < units) {
            throw new IllegalArgumentException(
                    "Insufficient availability: requested=%d available=%d".formatted(units, availableUnits));
        }
        this.availableUnits -= units;
    }

    /**
     * Return {@code units} to the pool (on expiry or cancellation).
     */
    public void releaseUnits(int units) {
        this.availableUnits = Math.min(this.totalUnits, this.availableUnits + units);
    }

    /**
     * Transition the drop to {@code OPEN} if it is currently {@code SCHEDULED}.
     */
    public void open() {
        if (this.status == DropStatus.SCHEDULED) {
            this.status = DropStatus.OPEN;
        }
    }

    /**
     * Transition the drop to {@code CLOSED}.
     */
    public void close() {
        if (this.status == DropStatus.OPEN || this.status == DropStatus.SCHEDULED) {
            this.status = DropStatus.CLOSED;
        }
    }

    /** Whether the drop is currently accepting new holds. */
    public boolean isAcceptingHolds() {
        Instant now = Instant.now();
        return this.status == DropStatus.OPEN
                && now.isAfter(opensAt)
                && (closesAt == null || now.isBefore(closesAt));
    }
}
