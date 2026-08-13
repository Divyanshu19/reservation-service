package com.dropstore.reservation.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;

@DisplayName("Reservation domain entity unit tests")
class ReservationTest {

    private Reservation heldReservation(Instant expiresAt) {
        Drop drop = Drop.builder()
                .id(1L).name("Drop").totalUnits(10).availableUnits(8)
                .unitPrice(new BigDecimal("99.99")).currency("USD")
                .opensAt(Instant.now().minus(1, ChronoUnit.HOURS))
                .status(DropStatus.OPEN).version(0L)
                .createdAt(Instant.now()).updatedAt(Instant.now())
                .build();

        return Reservation.builder()
                .id(UUID.randomUUID().toString())
                .drop(drop)
                .customerId("customer-1")
                .units(2)
                .totalPrice(new BigDecimal("199.98"))  // 99.99 × 2
                .status(ReservationStatus.HELD)
                .idempotencyKey(UUID.randomUUID().toString())
                .expiresAt(expiresAt)
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();
    }

    @Test
    @DisplayName("confirm: should transition HELD to CONFIRMED")
    void confirm_happyPath() {
        Reservation reservation = heldReservation(Instant.now().plus(15, ChronoUnit.MINUTES));
        reservation.confirm();
        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.CONFIRMED);
        assertThat(reservation.getConfirmedAt()).isNotNull();
    }

    @Test
    @DisplayName("confirm: should throw when already CONFIRMED")
    void confirm_throwsIfAlreadyConfirmed() {
        Reservation reservation = heldReservation(Instant.now().plus(15, ChronoUnit.MINUTES));
        reservation.confirm();
        assertThatThrownBy(reservation::confirm)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("CONFIRMED");
    }

    @Test
    @DisplayName("confirm: should throw when hold has expired")
    void confirm_throwsIfExpired() {
        Reservation reservation = heldReservation(Instant.now().minus(1, ChronoUnit.MINUTES));
        assertThatThrownBy(reservation::confirm)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("hold has already expired");
    }

    @Test
    @DisplayName("cancel: should transition HELD to CANCELLED")
    void cancel_happyPath() {
        Reservation reservation = heldReservation(Instant.now().plus(15, ChronoUnit.MINUTES));
        reservation.cancel();
        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.CANCELLED);
        assertThat(reservation.getCancelledAt()).isNotNull();
    }

    @Test
    @DisplayName("cancel: should throw when CONFIRMED")
    void cancel_throwsIfConfirmed() {
        Reservation reservation = heldReservation(Instant.now().plus(15, ChronoUnit.MINUTES));
        reservation.confirm();
        assertThatThrownBy(reservation::cancel)
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("expire: should transition HELD to EXPIRED")
    void expire_happyPath() {
        Reservation reservation = heldReservation(Instant.now().minus(1, ChronoUnit.MINUTES));
        reservation.expire();
        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.EXPIRED);
    }

    @Test
    @DisplayName("expire: should throw when already EXPIRED")
    void expire_throwsIfAlreadyExpired() {
        Reservation reservation = heldReservation(Instant.now().minus(1, ChronoUnit.MINUTES));
        reservation.expire();
        assertThatThrownBy(reservation::expire)
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("isExpired: should return true when HELD and past expiresAt")
    void isExpired_trueWhenPastTtl() {
        Reservation reservation = heldReservation(Instant.now().minus(1, ChronoUnit.MINUTES));
        assertThat(reservation.isExpired()).isTrue();
    }

    @Test
    @DisplayName("isExpired: should return false when HELD and within TTL")
    void isExpired_falseWhenWithinTtl() {
        Reservation reservation = heldReservation(Instant.now().plus(15, ChronoUnit.MINUTES));
        assertThat(reservation.isExpired()).isFalse();
    }

    @Test
    @DisplayName("isExpired: should return false when CONFIRMED even if past expiresAt")
    void isExpired_falseWhenConfirmedEvenIfPastTtl() {
        Reservation reservation = heldReservation(Instant.now().plus(15, ChronoUnit.MINUTES));
        reservation.confirm();
        assertThat(reservation.isExpired()).isFalse();
    }
}
