package com.dropstore.reservation.repository;

import com.dropstore.reservation.domain.Reservation;
import com.dropstore.reservation.domain.ReservationStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface ReservationRepository extends JpaRepository<Reservation, String> {

    /**
     * Fetch all HELD reservations that have passed their expiresAt timestamp.
     * Called by the expiry sweep scheduler.
     */
    @Query("SELECT r FROM Reservation r WHERE r.status = 'HELD' AND r.expiresAt <= :now")
    List<Reservation> findExpiredHolds(@Param("now") Instant now);

    /**
     * Look up a reservation for a specific customer — used to verify ownership
     * before allowing confirm / cancel operations.
     */
    Optional<Reservation> findByIdAndCustomerId(String id, String customerId);

    /**
     * Find by idempotency key to support duplicate-request detection at the
     * DB level (the unique index is the true guard; this query is for the fast path).
     */
    Optional<Reservation> findByIdempotencyKey(String idempotencyKey);

    List<Reservation> findByCustomerIdOrderByCreatedAtDesc(String customerId);

    List<Reservation> findByDropIdAndStatus(Long dropId, ReservationStatus status);
}
