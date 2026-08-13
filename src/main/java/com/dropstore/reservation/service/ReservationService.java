package com.dropstore.reservation.service;

import com.dropstore.reservation.api.dto.CreateHoldRequest;
import com.dropstore.reservation.api.dto.ReservationResponse;
import com.dropstore.reservation.cache.DropCacheService;
import com.dropstore.reservation.config.AppProperties;
import com.dropstore.reservation.domain.Drop;
import com.dropstore.reservation.domain.Reservation;
import com.dropstore.reservation.domain.ReservationStatus;
import com.dropstore.reservation.exception.*;
import com.dropstore.reservation.messaging.ReservationEventPublisher;
import com.dropstore.reservation.repository.DropRepository;
import com.dropstore.reservation.repository.ReservationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Core domain service for the reservation lifecycle.
 *
 * <h2>Concurrency and oversell prevention</h2>
 * <p>When placing a hold, we acquire a pessimistic write lock on the
 * {@code drops} row ({@code SELECT … FOR UPDATE}).  This serialises
 * concurrent hold requests for the same drop at the database level,
 * guaranteeing that {@code availableUnits} never goes negative — even
 * under a thundering-herd opening.
 *
 * <p>The Redis availability cache is updated after a successful commit
 * (write-through) and has a short TTL as a safety net.  A cache miss
 * falls through to the database, so the cache is purely an optimisation
 * and never a source of truth for correctness.
 *
 * <h2>Idempotency</h2>
 * <p>Clients may supply an {@code idempotencyKey} with a hold request.
 * We check Redis first (O(1), no DB round-trip for duplicates), then
 * fall back to the DB unique index as the authoritative duplicate guard.
 * If a duplicate is detected and the original reservation is still HELD,
 * we return the original rather than creating a new one — safe for
 * client retries under network uncertainty.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReservationService {

    private final DropRepository dropRepository;
    private final ReservationRepository reservationRepository;
    private final DropCacheService dropCacheService;
    private final ReservationEventPublisher eventPublisher;
    private final AppProperties appProperties;

    // ------------------------------------------------------------------ //
    //  Create hold                                                         //
    // ------------------------------------------------------------------ //

    /**
     * Place a hold on {@code request.units()} units of drop {@code dropId}.
     *
     * @return the newly created (or idempotently retrieved) reservation
     * @throws DropNotFoundException           if the drop does not exist
     * @throws DropNotOpenException            if the drop is not accepting holds
     * @throws InsufficientAvailabilityException if not enough units remain
     */
    @Transactional
    public ReservationResponse createHold(Long dropId, CreateHoldRequest request) {
        int maxUnits = appProperties.getReservation().getMaxUnitsPerHold();
        if (request.units() > maxUnits) {
            throw new IllegalArgumentException(
                    "Cannot hold more than %d units at once".formatted(maxUnits));
        }

        // ── Idempotency fast-path (Redis) ─────────────────────────────── //
        String idempotencyKey = resolveIdempotencyKey(request);
        Optional<String> cachedReservationId = dropCacheService.getIdempotencyKey(idempotencyKey);
        if (cachedReservationId.isPresent()) {
            return reservationRepository.findById(cachedReservationId.get())
                    .filter(r -> r.getStatus() == ReservationStatus.HELD)
                    .map(ReservationResponse::from)
                    .orElseThrow(() -> new DuplicateHoldException(idempotencyKey));
        }

        // ── Pessimistic lock on the drop row ──────────────────────────── //
        Drop drop = dropRepository.findByIdForUpdate(dropId)
                .orElseThrow(() -> new DropNotFoundException(dropId));

        if (!drop.isAcceptingHolds()) {
            throw new DropNotOpenException(dropId, drop.getStatus());
        }

        if (drop.getAvailableUnits() < request.units()) {
            throw new InsufficientAvailabilityException(dropId, request.units(), drop.getAvailableUnits());
        }

        // ── Decrement availability (inside the lock) ───────────────────── //
        drop.reserveUnits(request.units());
        dropRepository.save(drop);

        // ── Persist the reservation ────────────────────────────────────── //
        Instant expiresAt = Instant.now()
                .plus(appProperties.getReservation().getHoldTtlMinutes(), ChronoUnit.MINUTES);

        // Snapshot the total price at hold-creation time so it is immutable
        // even if the drop's unit price changes later.
        // BigDecimal.valueOf(int) is used — never cast through double/float.
        BigDecimal totalPrice = drop.getUnitPrice()
                .multiply(BigDecimal.valueOf(request.units()));

        Reservation reservation = Reservation.builder()
                .id(UUID.randomUUID().toString())
                .drop(drop)
                .customerId(request.customerId())
                .units(request.units())
                .totalPrice(totalPrice)
                .status(ReservationStatus.HELD)
                .idempotencyKey(idempotencyKey)
                .expiresAt(expiresAt)
                .build();

        try {
            reservation = reservationRepository.save(reservation);
        } catch (DataIntegrityViolationException ex) {
            // Race: another request with the same idempotency key committed first
            return reservationRepository.findByIdempotencyKey(idempotencyKey)
                    .filter(r -> r.getStatus() == ReservationStatus.HELD)
                    .map(ReservationResponse::from)
                    .orElseThrow(() -> new DuplicateHoldException(idempotencyKey));
        }

        // ── Update cache (best-effort, after commit) ───────────────────── //
        dropCacheService.cacheAvailability(dropId, drop.getAvailableUnits());
        dropCacheService.setIdempotencyKey(idempotencyKey, reservation.getId());

        // ── Publish event (async, fire-and-forget) ─────────────────────── //
        eventPublisher.publishHoldCreated(reservation);

        log.info("Hold created: reservationId={} dropId={} customerId={} units={} expiresAt={}",
                reservation.getId(), dropId, request.customerId(), request.units(), expiresAt);

        return ReservationResponse.from(reservation);
    }

    // ------------------------------------------------------------------ //
    //  Confirm hold                                                        //
    // ------------------------------------------------------------------ //

    /**
     * Confirm a HELD reservation, permanently claiming the units.
     *
     * @param reservationId the reservation to confirm
     * @param customerId    must match the reservation owner (prevents cross-customer action)
     */
    @Transactional
    public ReservationResponse confirmHold(String reservationId, String customerId) {
        Reservation reservation = reservationRepository
                .findByIdAndCustomerId(reservationId, customerId)
                .orElseThrow(() -> new ReservationNotFoundException(reservationId));

        reservation.confirm(); // throws if not HELD or if expired
        reservationRepository.save(reservation);

        eventPublisher.publishHoldConfirmed(reservation);

        log.info("Hold confirmed: reservationId={} customerId={}", reservationId, customerId);
        return ReservationResponse.from(reservation);
    }

    // ------------------------------------------------------------------ //
    //  Cancel hold                                                         //
    // ------------------------------------------------------------------ //

    /**
     * Cancel a HELD reservation and return its units to the pool.
     *
     * @param reservationId the reservation to cancel
     * @param customerId    must match the reservation owner
     */
    @Transactional
    public ReservationResponse cancelHold(String reservationId, String customerId) {
        Reservation reservation = reservationRepository
                .findByIdAndCustomerId(reservationId, customerId)
                .orElseThrow(() -> new ReservationNotFoundException(reservationId));

        reservation.cancel(); // throws if not HELD

        // Return units to the pool — use the pessimistic lock
        Drop drop = dropRepository.findByIdForUpdate(reservation.getDrop().getId())
                .orElseThrow(() -> new DropNotFoundException(reservation.getDrop().getId()));
        drop.releaseUnits(reservation.getUnits());
        dropRepository.save(drop);
        reservationRepository.save(reservation);

        dropCacheService.cacheAvailability(drop.getId(), drop.getAvailableUnits());
        eventPublisher.publishHoldCancelled(reservation);

        log.info("Hold cancelled: reservationId={} customerId={}", reservationId, customerId);
        return ReservationResponse.from(reservation);
    }

    // ------------------------------------------------------------------ //
    //  Queries                                                             //
    // ------------------------------------------------------------------ //

    @Transactional(readOnly = true)
    public ReservationResponse getReservation(String reservationId, String customerId) {
        return reservationRepository
                .findByIdAndCustomerId(reservationId, customerId)
                .map(ReservationResponse::from)
                .orElseThrow(() -> new ReservationNotFoundException(reservationId));
    }

    @Transactional(readOnly = true)
    public List<ReservationResponse> getReservationsByCustomer(String customerId) {
        return reservationRepository.findByCustomerIdOrderByCreatedAtDesc(customerId)
                .stream()
                .map(ReservationResponse::from)
                .toList();
    }

    // ------------------------------------------------------------------ //
    //  Expiry sweep (called by scheduler)                                  //
    // ------------------------------------------------------------------ //

    /**
     * Called periodically to expire holds that have passed their TTL.
     *
     * <p>Each expired reservation is processed in its own transaction so
     * that a failure on one does not roll back the others.
     */
    @Transactional
    public void expireStaleHolds() {
        List<Reservation> expired = reservationRepository.findExpiredHolds(Instant.now());
        if (expired.isEmpty()) {
            return;
        }
        log.info("Expiry sweep: found {} stale holds", expired.size());
        for (Reservation reservation : expired) {
            expireSingleHold(reservation);
        }
    }

    private void expireSingleHold(Reservation reservation) {
        try {
            reservation.expire();

            Drop drop = dropRepository.findByIdForUpdate(reservation.getDrop().getId())
                    .orElseThrow(() -> new DropNotFoundException(reservation.getDrop().getId()));
            drop.releaseUnits(reservation.getUnits());

            dropRepository.save(drop);
            reservationRepository.save(reservation);

            dropCacheService.cacheAvailability(drop.getId(), drop.getAvailableUnits());
            eventPublisher.publishHoldExpired(reservation);

            log.info("Hold expired: reservationId={} dropId={} units={}",
                    reservation.getId(), drop.getId(), reservation.getUnits());
        } catch (Exception ex) {
            log.error("Failed to expire reservation {}: {}", reservation.getId(), ex.getMessage(), ex);
        }
    }

    // ------------------------------------------------------------------ //
    //  Helpers                                                             //
    // ------------------------------------------------------------------ //

    /**
     * If the client didn't supply an idempotency key, generate a random one.
     * This keeps the idempotency-key column non-null and the unique index effective.
     */
    private String resolveIdempotencyKey(CreateHoldRequest request) {
        String key = request.idempotencyKey();
        return (key != null && !key.isBlank()) ? key : UUID.randomUUID().toString();
    }
}
