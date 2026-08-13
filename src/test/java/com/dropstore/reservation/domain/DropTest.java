package com.dropstore.reservation.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.assertj.core.api.Assertions.*;

@DisplayName("Drop domain entity unit tests")
class DropTest {

    private Drop openDrop(int total, int available) {
        return Drop.builder()
                .id(1L)
                .name("Test Drop")
                .totalUnits(total)
                .availableUnits(available)
                .unitPrice(new BigDecimal("99.99"))
                .currency("USD")
                .opensAt(Instant.now().minus(1, ChronoUnit.HOURS))
                .closesAt(Instant.now().plus(1, ChronoUnit.DAYS))
                .status(DropStatus.OPEN)
                .version(0L)
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();
    }

    @Test
    @DisplayName("reserveUnits: should decrement availableUnits")
    void reserveUnits_decrementsAvailability() {
        Drop drop = openDrop(10, 10);
        drop.reserveUnits(3);
        assertThat(drop.getAvailableUnits()).isEqualTo(7);
    }

    @Test
    @DisplayName("reserveUnits: should throw when not enough units")
    void reserveUnits_throwsOnInsufficient() {
        Drop drop = openDrop(5, 2);
        assertThatThrownBy(() -> drop.reserveUnits(3))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Insufficient availability");
    }

    @Test
    @DisplayName("reserveUnits: should throw when drop is not OPEN")
    void reserveUnits_throwsWhenNotOpen() {
        Drop closed = Drop.builder()
                .id(1L)
                .name("Closed")
                .totalUnits(10)
                .availableUnits(10)
                .unitPrice(new BigDecimal("99.99"))
                .currency("USD")
                .opensAt(Instant.now().minus(2, ChronoUnit.DAYS))
                .closesAt(Instant.now().minus(1, ChronoUnit.DAYS))
                .status(DropStatus.CLOSED)
                .version(0L)
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();

        assertThatThrownBy(() -> closed.reserveUnits(1))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("not open for reservations");
    }

    @Test
    @DisplayName("releaseUnits: should increment availableUnits without exceeding totalUnits")
    void releaseUnits_incrementsWithCap() {
        Drop drop = openDrop(10, 8);
        drop.releaseUnits(5); // would exceed total; capped at 10
        assertThat(drop.getAvailableUnits()).isEqualTo(10);
    }

    @Test
    @DisplayName("isAcceptingHolds: should return true for an OPEN drop within its window")
    void isAcceptingHolds_trueWhenOpen() {
        Drop drop = openDrop(10, 5);
        assertThat(drop.isAcceptingHolds()).isTrue();
    }

    @Test
    @DisplayName("isAcceptingHolds: should return false for a SCHEDULED drop")
    void isAcceptingHolds_falseWhenScheduled() {
        Drop scheduled = Drop.builder()
                .id(1L)
                .name("Scheduled")
                .totalUnits(10)
                .availableUnits(10)
                .unitPrice(new BigDecimal("99.99"))
                .currency("USD")
                .opensAt(Instant.now().plus(1, ChronoUnit.HOURS))
                .status(DropStatus.SCHEDULED)
                .version(0L)
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();
        assertThat(scheduled.isAcceptingHolds()).isFalse();
    }

    @Test
    @DisplayName("isAcceptingHolds: should return false after closesAt")
    void isAcceptingHolds_falseAfterClosesAt() {
        Drop drop = Drop.builder()
                .id(1L)
                .name("Past close")
                .totalUnits(10)
                .availableUnits(10)
                .unitPrice(new BigDecimal("99.99"))
                .currency("USD")
                .opensAt(Instant.now().minus(2, ChronoUnit.HOURS))
                .closesAt(Instant.now().minus(1, ChronoUnit.MINUTES))
                .status(DropStatus.OPEN)
                .version(0L)
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();
        assertThat(drop.isAcceptingHolds()).isFalse();
    }

    @Test
    @DisplayName("open: should transition SCHEDULED to OPEN")
    void open_transitionsScheduledToOpen() {
        Drop drop = Drop.builder()
                .id(1L).name("T").totalUnits(10).availableUnits(10)
                .unitPrice(new BigDecimal("99.99")).currency("USD")
                .opensAt(Instant.now()).status(DropStatus.SCHEDULED)
                .version(0L).createdAt(Instant.now()).updatedAt(Instant.now())
                .build();
        drop.open();
        assertThat(drop.getStatus()).isEqualTo(DropStatus.OPEN);
    }

    @Test
    @DisplayName("close: should transition OPEN to CLOSED")
    void close_transitionsOpenToClosed() {
        Drop drop = openDrop(10, 10);
        drop.close();
        assertThat(drop.getStatus()).isEqualTo(DropStatus.CLOSED);
    }
}
