package com.dropstore.reservation.messaging;

import com.dropstore.reservation.config.RabbitMqConfig;
import com.dropstore.reservation.domain.Reservation;
import com.dropstore.reservation.domain.ReservationStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * Publishes reservation lifecycle events to the RabbitMQ topic exchange.
 *
 * <p>Publishing is fire-and-forget from the caller's perspective.  Failures
 * are logged rather than propagated — the domain transaction has already
 * committed, and event delivery is best-effort at this layer (a robust
 * production system would add an outbox pattern for guaranteed delivery,
 * but that is explicitly out of scope here).
 *
 * <p>The method is {@code @Async} so that a slow broker never blocks the
 * HTTP response thread.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReservationEventPublisher {

    private final RabbitTemplate rabbitTemplate;

    @Async
    public void publishHoldCreated(Reservation reservation) {
        publish(RabbitMqConfig.RK_HOLD_CREATED, buildEvent(reservation, ReservationStatus.HELD));
    }

    @Async
    public void publishHoldConfirmed(Reservation reservation) {
        publish(RabbitMqConfig.RK_HOLD_CONFIRMED, buildEvent(reservation, ReservationStatus.CONFIRMED));
    }

    @Async
    public void publishHoldExpired(Reservation reservation) {
        publish(RabbitMqConfig.RK_HOLD_EXPIRED, buildEvent(reservation, ReservationStatus.EXPIRED));
    }

    @Async
    public void publishHoldCancelled(Reservation reservation) {
        publish(RabbitMqConfig.RK_HOLD_CANCELLED, buildEvent(reservation, ReservationStatus.CANCELLED));
    }

    // ------------------------------------------------------------------ //

    private void publish(String routingKey, ReservationEvent event) {
        try {
            rabbitTemplate.convertAndSend(
                    RabbitMqConfig.RESERVATION_EXCHANGE,
                    routingKey,
                    event
            );
            log.info("Published event: routingKey={} reservationId={} status={}",
                    routingKey, event.reservationId(), event.status());
        } catch (AmqpException ex) {
            // Log and continue — do not let a broker hiccup roll back or fail the API call
            log.error("Failed to publish event: routingKey={} reservationId={} error={}",
                    routingKey, event.reservationId(), ex.getMessage(), ex);
        }
    }

    private ReservationEvent buildEvent(Reservation reservation, ReservationStatus status) {
        return ReservationEvent.builder()
                .reservationId(reservation.getId())
                .dropId(reservation.getDrop().getId())
                .dropName(reservation.getDrop().getName())
                .customerId(reservation.getCustomerId())
                .units(reservation.getUnits())
                .status(status)
                .occurredAt(Instant.now())
                .build();
    }
}
