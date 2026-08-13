package com.dropstore.reservation.cache;

import com.dropstore.reservation.config.AppProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Optional;

/**
 * Redis-backed cache for drop availability counts.
 *
 * <p><strong>What we cache and why:</strong>
 * <ul>
 *   <li>{@code drop:availability:{id}} – the current available unit count.
 *       Reads are extremely frequent during a high-traffic drop opening.
 *       Caching availability allows the service to answer "is this drop
 *       sold out?" without hitting MySQL on every request.
 *   <li>{@code idem:{key}} – idempotency keys for hold creation.
 *       Storing these in Redis (TTL = 24 h) lets us deflect duplicate
 *       POSTs without touching the DB at all on the hot path.
 * </ul>
 *
 * <p><strong>Consistency model:</strong> The cache is write-through on
 * mutations (hold, confirm, cancel, expire) and has a short TTL as a
 * safety net.  Stale reads are tolerable for a brief window; the DB
 * pessimistic lock is the true oversell guard.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DropCacheService {

    private static final String PREFIX_AVAILABILITY = "drop:availability:";
    private static final String PREFIX_IDEMPOTENCY  = "idem:";

    private final RedisTemplate<String, Object> redisTemplate;
    private final AppProperties appProperties;

    // ── Drop availability cache ────────────────────────────────────────── //

    public void cacheAvailability(Long dropId, int availableUnits) {
        String key = availabilityKey(dropId);
        Duration ttl = Duration.ofSeconds(
                appProperties.getRedis().getDropAvailabilityTtlSeconds());
        try {
            redisTemplate.opsForValue().set(key, availableUnits, ttl);
        } catch (Exception ex) {
            log.warn("Redis write failed for availability cache key={}: {}", key, ex.getMessage());
        }
    }

    public Optional<Integer> getCachedAvailability(Long dropId) {
        String key = availabilityKey(dropId);
        try {
            Object value = redisTemplate.opsForValue().get(key);
            if (value instanceof Integer i) {
                return Optional.of(i);
            }
            if (value instanceof Number n) {
                return Optional.of(n.intValue());
            }
        } catch (Exception ex) {
            log.warn("Redis read failed for availability cache key={}: {}", key, ex.getMessage());
        }
        return Optional.empty();
    }

    public void evictAvailability(Long dropId) {
        try {
            redisTemplate.delete(availabilityKey(dropId));
        } catch (Exception ex) {
            log.warn("Redis evict failed for drop {}: {}", dropId, ex.getMessage());
        }
    }

    // ── Idempotency key cache ──────────────────────────────────────────── //

    /**
     * Store an idempotency key mapping to a reservation ID.
     * Returns {@code false} if the key already exists (duplicate request).
     */
    public boolean setIdempotencyKey(String idempotencyKey, String reservationId) {
        String key = idempotencyKey(idempotencyKey);
        Duration ttl = Duration.ofSeconds(
                appProperties.getRedis().getIdempotencyTtlSeconds());
        try {
            // setIfAbsent is atomic — returns true only if key was newly set
            Boolean set = redisTemplate.opsForValue().setIfAbsent(key, reservationId, ttl);
            return Boolean.TRUE.equals(set);
        } catch (Exception ex) {
            log.warn("Redis setIfAbsent failed for idempotency key={}: {}", key, ex.getMessage());
            // Fall through — DB unique index is the authoritative duplicate guard
            return true;
        }
    }

    public Optional<String> getIdempotencyKey(String idempotencyKey) {
        String key = idempotencyKey(idempotencyKey);
        try {
            Object value = redisTemplate.opsForValue().get(key);
            return Optional.ofNullable(value).map(Object::toString);
        } catch (Exception ex) {
            log.warn("Redis read failed for idempotency key={}: {}", key, ex.getMessage());
            return Optional.empty();
        }
    }

    // ── Key builders ───────────────────────────────────────────────────── //

    private String availabilityKey(Long dropId) {
        return PREFIX_AVAILABILITY + dropId;
    }

    private String idempotencyKey(String key) {
        return PREFIX_IDEMPOTENCY + key;
    }
}
