package com.dropstore.reservation.cache;

import com.dropstore.reservation.config.AppProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("DropCacheService unit tests")
class DropCacheServiceTest {

    @Mock private RedisTemplate<String, Object> redisTemplate;
    @Mock private ValueOperations<String, Object> valueOps;
    @Mock private AppProperties appProperties;

    @InjectMocks
    private DropCacheService dropCacheService;

    @BeforeEach
    void setUp() {
        AppProperties.Redis redisProps = new AppProperties.Redis();
        redisProps.setDropAvailabilityTtlSeconds(60);
        redisProps.setIdempotencyTtlSeconds(86400);

        when(appProperties.getRedis()).thenReturn(redisProps);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
    }

    @Test
    @DisplayName("getCachedAvailability: should return empty when key is absent")
    void getCachedAvailability_absent() {
        when(valueOps.get("drop:availability:1")).thenReturn(null);
        assertThat(dropCacheService.getCachedAvailability(1L)).isEmpty();
    }

    @Test
    @DisplayName("getCachedAvailability: should return value when key is present")
    void getCachedAvailability_present() {
        when(valueOps.get("drop:availability:1")).thenReturn(42);
        Optional<Integer> result = dropCacheService.getCachedAvailability(1L);
        assertThat(result).contains(42);
    }

    @Test
    @DisplayName("getCachedAvailability: should return empty and not throw on Redis exception")
    void getCachedAvailability_resilientToRedisFailure() {
        when(valueOps.get("drop:availability:1")).thenThrow(new RuntimeException("Redis down"));
        assertThatCode(() -> dropCacheService.getCachedAvailability(1L))
                .doesNotThrowAnyException();
        assertThat(dropCacheService.getCachedAvailability(1L)).isEmpty();
    }

    @Test
    @DisplayName("cacheAvailability: should write to Redis with TTL")
    void cacheAvailability_writesWithTtl() {
        dropCacheService.cacheAvailability(1L, 50);
        verify(valueOps).set("drop:availability:1", 50, Duration.ofSeconds(60));
    }

    @Test
    @DisplayName("setIdempotencyKey: should return true when key is newly set")
    void setIdempotencyKey_newKey() {
        when(valueOps.setIfAbsent(eq("idem:my-key"), eq("res-123"), any(Duration.class)))
                .thenReturn(Boolean.TRUE);
        assertThat(dropCacheService.setIdempotencyKey("my-key", "res-123")).isTrue();
    }

    @Test
    @DisplayName("setIdempotencyKey: should return false when key already exists")
    void setIdempotencyKey_duplicate() {
        when(valueOps.setIfAbsent(eq("idem:my-key"), eq("res-123"), any(Duration.class)))
                .thenReturn(Boolean.FALSE);
        assertThat(dropCacheService.setIdempotencyKey("my-key", "res-123")).isFalse();
    }

    @Test
    @DisplayName("getIdempotencyKey: should return mapped reservation ID")
    void getIdempotencyKey_found() {
        when(valueOps.get("idem:my-key")).thenReturn("res-456");
        assertThat(dropCacheService.getIdempotencyKey("my-key")).contains("res-456");
    }

    @Test
    @DisplayName("evictAvailability: should delete the cache key")
    void evictAvailability_deletesKey() {
        dropCacheService.evictAvailability(5L);
        verify(redisTemplate).delete("drop:availability:5");
    }
}
