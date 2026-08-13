package com.dropstore.reservation.scheduler;

import com.dropstore.reservation.service.DropService;
import com.dropstore.reservation.service.ReservationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Periodic background tasks for the reservation lifecycle.
 *
 * <p>Two jobs run on the same cadence (configurable, default 30 s):
 * <ol>
 *   <li><strong>Expiry sweep</strong> – finds HELD reservations past their TTL,
 *       marks them EXPIRED, returns units to the pool, and emits events.
 *   <li><strong>Drop status transitions</strong> – opens SCHEDULED drops whose
 *       {@code opensAt} has passed, and closes OPEN drops past {@code closesAt}.
 * </ol>
 *
 * <p>Both jobs delegate to their respective services and are kept thin here
 * to keep scheduling concerns separate from business logic.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReservationExpiryScheduler {

    private final ReservationService reservationService;
    private final DropService dropService;

    /**
     * Expire stale holds.
     * Fixed delay (not fixed rate) prevents overlapping executions if the
     * sweep takes longer than the interval.
     */
    @Scheduled(
            fixedDelayString = "${app.reservation.expiry-sweep-seconds:30}000",
            initialDelayString = "10000"
    )
    public void sweepExpiredHolds() {
        log.debug("Expiry sweep starting");
        try {
            reservationService.expireStaleHolds();
        } catch (Exception ex) {
            log.error("Expiry sweep failed: {}", ex.getMessage(), ex);
        }
        log.debug("Expiry sweep complete");
    }

    /**
     * Transition drop statuses (SCHEDULED → OPEN, OPEN → CLOSED).
     * Runs on the same cadence as the expiry sweep.
     */
    @Scheduled(
            fixedDelayString = "${app.reservation.expiry-sweep-seconds:30}000",
            initialDelayString = "5000"
    )
    public void transitionDropStatuses() {
        log.debug("Drop status transition starting");
        try {
            dropService.transitionDropStatuses();
        } catch (Exception ex) {
            log.error("Drop status transition failed: {}", ex.getMessage(), ex);
        }
    }
}
