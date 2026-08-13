package com.dropstore.reservation.repository;

import com.dropstore.reservation.domain.Drop;
import com.dropstore.reservation.domain.DropStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface DropRepository extends JpaRepository<Drop, Long> {

    /**
     * Acquire a pessimistic write lock on the drop row.
     * Used when decrementing / incrementing availableUnits to prevent
     * concurrent overselling.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT d FROM Drop d WHERE d.id = :id")
    Optional<Drop> findByIdForUpdate(@Param("id") Long id);

    /**
     * Find all SCHEDULED drops whose opens_at has passed —
     * used by the scheduler to transition them to OPEN.
     */
    @Query("SELECT d FROM Drop d WHERE d.status = 'SCHEDULED' AND d.opensAt <= :now")
    List<Drop> findScheduledDropsDue(@Param("now") Instant now);

    /**
     * Find all OPEN drops whose closes_at has passed —
     * used by the scheduler to close them.
     */
    @Query("SELECT d FROM Drop d WHERE d.status = 'OPEN' AND d.closesAt IS NOT NULL AND d.closesAt <= :now")
    List<Drop> findOpenDropsPastCloseTime(@Param("now") Instant now);

    List<Drop> findByStatus(DropStatus status);
}
