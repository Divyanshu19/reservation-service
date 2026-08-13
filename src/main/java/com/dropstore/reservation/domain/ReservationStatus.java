package com.dropstore.reservation.domain;

/**
 * Lifecycle states for a Reservation (hold).
 *
 * <pre>
 *   HELD → CONFIRMED
 *   HELD → EXPIRED
 *   HELD → CANCELLED
 * </pre>
 */
public enum ReservationStatus {
    /** Units are temporarily held; awaiting customer confirmation. */
    HELD,
    /** Customer confirmed — units are permanently claimed. */
    CONFIRMED,
    /** Hold was not confirmed within the TTL; units returned to pool. */
    EXPIRED,
    /** Customer explicitly cancelled the hold; units returned to pool. */
    CANCELLED
}
