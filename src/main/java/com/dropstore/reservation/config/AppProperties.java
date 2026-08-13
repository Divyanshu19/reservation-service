package com.dropstore.reservation.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * Strongly-typed binding of the {@code app.*} configuration namespace.
 *
 * <p>All tuneable values are externalised through environment variables
 * with sensible defaults defined in {@code application.yaml}.
 * No values are hard-coded here.
 */
@Component
@ConfigurationProperties(prefix = "app")
@Validated
@Getter
@Setter
public class AppProperties {

    @NotNull
    private Reservation reservation = new Reservation();

    @NotNull
    private Redis redis = new Redis();

    @Getter
    @Setter
    public static class Reservation {
        @Min(1)
        private int holdTtlMinutes = 15;

        @Min(5)
        private int expirySweepSeconds = 30;

        @Min(1)
        private int maxUnitsPerHold = 10;
    }

    @Getter
    @Setter
    public static class Redis {
        @Min(1)
        private long dropAvailabilityTtlSeconds = 60;

        @Min(60)
        private long idempotencyTtlSeconds = 86400;
    }
}
