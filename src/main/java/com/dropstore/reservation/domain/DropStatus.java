package com.dropstore.reservation.domain;

/**
 * Lifecycle states for a Drop.
 *
 * <pre>
 *   SCHEDULED → OPEN → CLOSED
 *               OPEN → CANCELLED
 * </pre>
 */
public enum DropStatus {
    /** Not yet open for reservations. */
    SCHEDULED,
    /** Currently accepting holds. */
    OPEN,
    /** Past the closes_at date or manually closed — no new holds accepted. */
    CLOSED,
    /** Administratively cancelled before or after opening. */
    CANCELLED
}
