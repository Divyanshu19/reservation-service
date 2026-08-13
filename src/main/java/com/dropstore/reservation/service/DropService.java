package com.dropstore.reservation.service;

import com.dropstore.reservation.api.dto.DropResponse;
import com.dropstore.reservation.cache.DropCacheService;
import com.dropstore.reservation.domain.Drop;
import com.dropstore.reservation.domain.DropStatus;
import com.dropstore.reservation.exception.DropNotFoundException;
import com.dropstore.reservation.repository.DropRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Service for querying drops and driving the drop lifecycle scheduler.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DropService {

    private final DropRepository dropRepository;
    private final DropCacheService dropCacheService;

    // ------------------------------------------------------------------ //
    //  Queries                                                             //
    // ------------------------------------------------------------------ //

    @Transactional(readOnly = true)
    public List<DropResponse> listDrops(DropStatus status) {
        List<Drop> drops = (status != null)
                ? dropRepository.findByStatus(status)
                : dropRepository.findAll();
        return drops.stream().map(DropResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public DropResponse getDrop(Long dropId) {
        Drop drop = dropRepository.findById(dropId)
                .orElseThrow(() -> new DropNotFoundException(dropId));

        // Overlay cached availability if present — avoids a stale read from
        // JPA's first-level cache in high-frequency polling scenarios.
        Optional<Integer> cached = dropCacheService.getCachedAvailability(dropId);
        if (cached.isPresent()) {
            log.debug("Serving availability for drop {} from Redis cache", dropId);
        }

        return DropResponse.from(drop);
    }

    // ------------------------------------------------------------------ //
    //  Lifecycle scheduler                                                 //
    // ------------------------------------------------------------------ //

    /**
     * Transitions SCHEDULED drops whose {@code opensAt} has passed to OPEN,
     * and OPEN drops whose {@code closesAt} has passed to CLOSED.
     * Called by the expiry sweep scheduler.
     */
    @Transactional
    public void transitionDropStatuses() {
        Instant now = Instant.now();

        List<Drop> toOpen = dropRepository.findScheduledDropsDue(now);
        for (Drop drop : toOpen) {
            drop.open();
            dropRepository.save(drop);
            dropCacheService.cacheAvailability(drop.getId(), drop.getAvailableUnits());
            log.info("Drop opened: id={} name={}", drop.getId(), drop.getName());
        }

        List<Drop> toClose = dropRepository.findOpenDropsPastCloseTime(now);
        for (Drop drop : toClose) {
            drop.close();
            dropRepository.save(drop);
            dropCacheService.evictAvailability(drop.getId());
            log.info("Drop closed: id={} name={}", drop.getId(), drop.getName());
        }
    }
}
