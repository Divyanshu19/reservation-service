package com.dropstore.reservation.service;

import com.dropstore.reservation.api.dto.CreateHoldRequest;
import com.dropstore.reservation.api.dto.ReservationResponse;
import com.dropstore.reservation.cache.DropCacheService;
import com.dropstore.reservation.config.AppProperties;
import com.dropstore.reservation.domain.Drop;
import com.dropstore.reservation.domain.DropStatus;
import com.dropstore.reservation.domain.Reservation;
import com.dropstore.reservation.domain.ReservationStatus;
import com.dropstore.reservation.exception.*;
import com.dropstore.reservation.messaging.ReservationEventPublisher;
import com.dropstore.reservation.repository.DropRepository;
import com.dropstore.reservation.repository.ReservationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("ReservationService unit tests")
class ReservationServiceTest {

    @Mock private DropRepository dropRepository;
    @Mock private ReservationRepository reservationRepository;
    @Mock private DropCacheService dropCacheService;
    @Mock private ReservationEventPublisher eventPublisher;
    @Mock private AppProperties appProperties;

    @InjectMocks
    private ReservationService reservationService;

    private AppProperties.Reservation reservationProps;
    private AppProperties.Redis redisProps;

    @BeforeEach
    void setUpProperties() {
        reservationProps = new AppProperties.Reservation();
        reservationProps.setHoldTtlMinutes(15);
        reservationProps.setMaxUnitsPerHold(10);
        reservationProps.setExpirySweepSeconds(30);

        redisProps = new AppProperties.Redis();
        redisProps.setDropAvailabilityTtlSeconds(60);
        redisProps.setIdempotencyTtlSeconds(86400);

        when(appProperties.getReservation()).thenReturn(reservationProps);
        when(appProperties.getRedis()).thenReturn(redisProps);
    }

    // ------------------------------------------------------------------ //
    //  Helpers                                                             //
    // ------------------------------------------------------------------ //

    private Drop openDrop(int totalUnits, int availableUnits) {
        return Drop.builder()
                .id(1L)
                .name("Test Drop")
                .totalUnits(totalUnits)
                .availableUnits(availableUnits)
                .unitPrice(new BigDecimal("199.99"))
                .currency("USD")
                .opensAt(Instant.now().minus(1, ChronoUnit.HOURS))
                .closesAt(Instant.now().plus(1, ChronoUnit.DAYS))
                .status(DropStatus.OPEN)
                .version(0L)
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();
    }

    private Reservation heldReservation(Drop drop, int units) {
        return Reservation.builder()
                .id(UUID.randomUUID().toString())
                .drop(drop)
                .customerId("customer-1")
                .units(units)
                .totalPrice(drop.getUnitPrice().multiply(BigDecimal.valueOf(units)))
                .status(ReservationStatus.HELD)
                .idempotencyKey(UUID.randomUUID().toString())
                .expiresAt(Instant.now().plus(15, ChronoUnit.MINUTES))
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();
    }

    // ================================================================== //
    //  createHold                                                         //
    // ================================================================== //

    @Nested
    @DisplayName("createHold")
    class CreateHold {

        @Test
        @DisplayName("should create a hold when the drop is open and has availability")
        void createHold_happyPath() {
            Drop drop = openDrop(50, 50);
            Reservation saved = heldReservation(drop, 2);

            when(dropCacheService.getIdempotencyKey(anyString())).thenReturn(Optional.empty());
            when(dropRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(drop));
            when(reservationRepository.save(any())).thenReturn(saved);

            CreateHoldRequest request = new CreateHoldRequest("customer-1", 2, null);
            ReservationResponse response = reservationService.createHold(1L, request);

            assertThat(response.units()).isEqualTo(2);
            assertThat(response.status()).isEqualTo(ReservationStatus.HELD);
            assertThat(response.totalPrice()).isEqualByComparingTo(new BigDecimal("399.98"));
            assertThat(response.currency()).isEqualTo("USD");
            verify(dropRepository).save(drop);
            verify(eventPublisher).publishHoldCreated(saved);
        }

        @Test
        @DisplayName("should throw DropNotFoundException when drop does not exist")
        void createHold_dropNotFound() {
            when(dropCacheService.getIdempotencyKey(anyString())).thenReturn(Optional.empty());
            when(dropRepository.findByIdForUpdate(99L)).thenReturn(Optional.empty());

            CreateHoldRequest request = new CreateHoldRequest("customer-1", 1, null);

            assertThatThrownBy(() -> reservationService.createHold(99L, request))
                    .isInstanceOf(DropNotFoundException.class);
        }

        @Test
        @DisplayName("should throw DropNotOpenException when drop is not OPEN")
        void createHold_dropNotOpen() {
            Drop closedDrop = Drop.builder()
                    .id(1L)
                    .name("Closed Drop")
                    .totalUnits(50)
                    .availableUnits(50)
                    .opensAt(Instant.now().minus(2, ChronoUnit.DAYS))
                    .closesAt(Instant.now().minus(1, ChronoUnit.DAYS))
                    .status(DropStatus.CLOSED)
                    .version(0L)
                    .createdAt(Instant.now())
                    .updatedAt(Instant.now())
                    .build();

            when(dropCacheService.getIdempotencyKey(anyString())).thenReturn(Optional.empty());
            when(dropRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(closedDrop));

            CreateHoldRequest request = new CreateHoldRequest("customer-1", 1, null);

            assertThatThrownBy(() -> reservationService.createHold(1L, request))
                    .isInstanceOf(DropNotOpenException.class);
        }

        @Test
        @DisplayName("should throw InsufficientAvailabilityException when not enough units")
        void createHold_insufficientAvailability() {
            Drop drop = openDrop(5, 1);

            when(dropCacheService.getIdempotencyKey(anyString())).thenReturn(Optional.empty());
            when(dropRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(drop));

            CreateHoldRequest request = new CreateHoldRequest("customer-1", 3, null);

            assertThatThrownBy(() -> reservationService.createHold(1L, request))
                    .isInstanceOf(InsufficientAvailabilityException.class)
                    .hasMessageContaining("requested=3 available=1");
        }

        @Test
        @DisplayName("should throw IllegalArgumentException when units exceed max-units-per-hold")
        void createHold_exceedsMaxUnits() {
            CreateHoldRequest request = new CreateHoldRequest("customer-1", 11, null);

            assertThatThrownBy(() -> reservationService.createHold(1L, request))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("Cannot hold more than 10 units");
        }

        @Test
        @DisplayName("should return existing reservation on cache-hit idempotency key")
        void createHold_idempotentReturnFromCache() {
            Drop drop = openDrop(50, 50);
            Reservation existing = heldReservation(drop, 2);
            String idempotencyKey = "idem-key-123";

            when(dropCacheService.getIdempotencyKey(idempotencyKey))
                    .thenReturn(Optional.of(existing.getId()));
            when(reservationRepository.findById(existing.getId()))
                    .thenReturn(Optional.of(existing));

            CreateHoldRequest request = new CreateHoldRequest("customer-1", 2, idempotencyKey);
            ReservationResponse response = reservationService.createHold(1L, request);

            assertThat(response.id()).isEqualTo(existing.getId());
            // No new hold should be created
            verify(dropRepository, never()).findByIdForUpdate(any());
            verify(reservationRepository, never()).save(any());
        }

        @Test
        @DisplayName("should correctly decrement drop availability")
        void createHold_decrementsAvailability() {
            Drop drop = openDrop(10, 10);
            Reservation saved = heldReservation(drop, 3);

            when(dropCacheService.getIdempotencyKey(anyString())).thenReturn(Optional.empty());
            when(dropRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(drop));
            when(reservationRepository.save(any())).thenReturn(saved);

            reservationService.createHold(1L, new CreateHoldRequest("customer-1", 3, null));

            // The drop entity should have had 3 units deducted
            assertThat(drop.getAvailableUnits()).isEqualTo(7);
        }
    }

    // ================================================================== //
    //  confirmHold                                                        //
    // ================================================================== //

    @Nested
    @DisplayName("confirmHold")
    class ConfirmHold {

        @Test
        @DisplayName("should confirm a HELD reservation")
        void confirmHold_happyPath() {
            Drop drop = openDrop(50, 48);
            Reservation reservation = heldReservation(drop, 2);
            String resId = reservation.getId();

            when(reservationRepository.findByIdAndCustomerId(resId, "customer-1"))
                    .thenReturn(Optional.of(reservation));
            when(reservationRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

            ReservationResponse response = reservationService.confirmHold(resId, "customer-1");

            assertThat(response.status()).isEqualTo(ReservationStatus.CONFIRMED);
            verify(eventPublisher).publishHoldConfirmed(reservation);
        }

        @Test
        @DisplayName("should throw ReservationNotFoundException for unknown reservation")
        void confirmHold_notFound() {
            when(reservationRepository.findByIdAndCustomerId("bad-id", "customer-1"))
                    .thenReturn(Optional.empty());

            assertThatThrownBy(() -> reservationService.confirmHold("bad-id", "customer-1"))
                    .isInstanceOf(ReservationNotFoundException.class);
        }

        @Test
        @DisplayName("should throw IllegalStateException when confirming an already CONFIRMED reservation")
        void confirmHold_alreadyConfirmed() {
            Drop drop = openDrop(50, 48);
            Reservation reservation = Reservation.builder()
                    .id(UUID.randomUUID().toString())
                    .drop(drop)
                    .customerId("customer-1")
                    .units(2)
                    .totalPrice(new BigDecimal("399.98"))
                    .status(ReservationStatus.CONFIRMED)
                    .idempotencyKey(UUID.randomUUID().toString())
                    .expiresAt(Instant.now().plus(15, ChronoUnit.MINUTES))
                    .confirmedAt(Instant.now())
                    .createdAt(Instant.now())
                    .updatedAt(Instant.now())
                    .build();

            when(reservationRepository.findByIdAndCustomerId(reservation.getId(), "customer-1"))
                    .thenReturn(Optional.of(reservation));

            assertThatThrownBy(() -> reservationService.confirmHold(reservation.getId(), "customer-1"))
                    .isInstanceOf(IllegalStateException.class);
        }

        @Test
        @DisplayName("should throw IllegalStateException when confirming an expired hold")
        void confirmHold_expired() {
            Drop drop = openDrop(50, 48);
            Reservation expiredReservation = Reservation.builder()
                    .id(UUID.randomUUID().toString())
                    .drop(drop)
                    .customerId("customer-1")
                    .units(2)
                    .totalPrice(new BigDecimal("399.98"))
                    .status(ReservationStatus.HELD)
                    .idempotencyKey(UUID.randomUUID().toString())
                    .expiresAt(Instant.now().minus(1, ChronoUnit.MINUTES)) // already past
                    .createdAt(Instant.now())
                    .updatedAt(Instant.now())
                    .build();

            when(reservationRepository.findByIdAndCustomerId(expiredReservation.getId(), "customer-1"))
                    .thenReturn(Optional.of(expiredReservation));

            assertThatThrownBy(() -> reservationService.confirmHold(expiredReservation.getId(), "customer-1"))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("hold has already expired");
        }
    }

    // ================================================================== //
    //  cancelHold                                                         //
    // ================================================================== //

    @Nested
    @DisplayName("cancelHold")
    class CancelHold {

        @Test
        @DisplayName("should cancel a HELD reservation and return units to the pool")
        void cancelHold_happyPath() {
            Drop drop = openDrop(50, 48);
            Reservation reservation = heldReservation(drop, 2);
            String resId = reservation.getId();

            when(reservationRepository.findByIdAndCustomerId(resId, "customer-1"))
                    .thenReturn(Optional.of(reservation));
            when(dropRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(drop));
            when(dropRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
            when(reservationRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

            ReservationResponse response = reservationService.cancelHold(resId, "customer-1");

            assertThat(response.status()).isEqualTo(ReservationStatus.CANCELLED);
            assertThat(drop.getAvailableUnits()).isEqualTo(50); // 48 + 2 returned
            verify(eventPublisher).publishHoldCancelled(reservation);
        }

        @Test
        @DisplayName("should throw IllegalStateException when cancelling an already cancelled reservation")
        void cancelHold_alreadyCancelled() {
            Drop drop = openDrop(50, 50);
            Reservation reservation = Reservation.builder()
                    .id(UUID.randomUUID().toString())
                    .drop(drop)
                    .customerId("customer-1")
                    .units(2)
                    .totalPrice(new BigDecimal("399.98"))
                    .status(ReservationStatus.CANCELLED)
                    .idempotencyKey(UUID.randomUUID().toString())
                    .expiresAt(Instant.now().plus(15, ChronoUnit.MINUTES))
                    .cancelledAt(Instant.now())
                    .createdAt(Instant.now())
                    .updatedAt(Instant.now())
                    .build();

            when(reservationRepository.findByIdAndCustomerId(reservation.getId(), "customer-1"))
                    .thenReturn(Optional.of(reservation));

            assertThatThrownBy(() -> reservationService.cancelHold(reservation.getId(), "customer-1"))
                    .isInstanceOf(IllegalStateException.class);
        }
    }

    // ================================================================== //
    //  expireStaleHolds                                                   //
    // ================================================================== //

    @Nested
    @DisplayName("expireStaleHolds")
    class ExpireStaleHolds {

        @Test
        @DisplayName("should expire stale holds and return units to the drop")
        void expireStaleHolds_expiresStalestHolds() {
            Drop drop = openDrop(50, 45);
            Reservation r1 = Reservation.builder()
                    .id(UUID.randomUUID().toString())
                    .drop(drop)
                    .customerId("customer-2")
                    .units(3)
                    .totalPrice(drop.getUnitPrice().multiply(BigDecimal.valueOf(3)))
                    .status(ReservationStatus.HELD)
                    .idempotencyKey(UUID.randomUUID().toString())
                    .expiresAt(Instant.now().minus(5, ChronoUnit.MINUTES))
                    .createdAt(Instant.now())
                    .updatedAt(Instant.now())
                    .build();

            when(reservationRepository.findExpiredHolds(any())).thenReturn(List.of(r1));
            when(dropRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(drop));
            when(dropRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
            when(reservationRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

            reservationService.expireStaleHolds();

            assertThat(r1.getStatus()).isEqualTo(ReservationStatus.EXPIRED);
            assertThat(drop.getAvailableUnits()).isEqualTo(48); // 45 + 3
            verify(eventPublisher).publishHoldExpired(r1);
        }

        @Test
        @DisplayName("should do nothing when there are no expired holds")
        void expireStaleHolds_noExpiredHolds() {
            when(reservationRepository.findExpiredHolds(any())).thenReturn(List.of());

            reservationService.expireStaleHolds();

            verify(dropRepository, never()).findByIdForUpdate(any());
            verify(eventPublisher, never()).publishHoldExpired(any());
        }
    }

    // ================================================================== //
    //  getReservationsByCustomer                                          //
    // ================================================================== //

    @Nested
    @DisplayName("getReservationsByCustomer")
    class GetReservationsByCustomer {

        @Test
        @DisplayName("should return all reservations for a customer")
        void getReservationsByCustomer_returnsList() {
            Drop drop = openDrop(50, 48);
            List<Reservation> reservations = List.of(
                    heldReservation(drop, 1),
                    heldReservation(drop, 2)
            );
            when(reservationRepository.findByCustomerIdOrderByCreatedAtDesc("customer-1"))
                    .thenReturn(reservations);

            List<ReservationResponse> result = reservationService.getReservationsByCustomer("customer-1");

            assertThat(result).hasSize(2);
        }
    }
}
