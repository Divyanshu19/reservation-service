package com.dropstore.reservation.config;

import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * RabbitMQ topology configuration.
 *
 * <p>Design decisions:
 * <ul>
 *   <li><strong>Topic exchange</strong> – allows subscribers to pattern-match on routing
 *       keys (e.g. {@code reservation.#}) for flexible downstream fanout without
 *       changing this service.
 *   <li><strong>Durable queues, persistent messages</strong> – events must survive a
 *       broker restart; no data loss on infra hiccup.
 *       (Guideline: TabnineDefaults::RabbitMq::DurableQueueDeliveryMode)
 *   <li><strong>Dead-letter queue</strong> – messages that fail processing are parked
 *       rather than silently dropped, enabling retry and inspection.
 *   <li><strong>JSON serialisation</strong> – schema-portable across polyglot consumers.
 * </ul>
 */
@Configuration
public class RabbitMqConfig {

    // ── Exchange ──────────────────────────────────────────────────────── //

    public static final String RESERVATION_EXCHANGE = "reservation.events";

    // ── Routing keys ──────────────────────────────────────────────────── //

    public static final String RK_HOLD_CREATED   = "reservation.hold.created";
    public static final String RK_HOLD_CONFIRMED = "reservation.hold.confirmed";
    public static final String RK_HOLD_EXPIRED   = "reservation.hold.expired";
    public static final String RK_HOLD_CANCELLED = "reservation.hold.cancelled";

    // ── Queue names ───────────────────────────────────────────────────── //

    public static final String Q_HOLD_CREATED   = "q.reservation.hold.created";
    public static final String Q_HOLD_CONFIRMED = "q.reservation.hold.confirmed";
    public static final String Q_HOLD_EXPIRED   = "q.reservation.hold.expired";
    public static final String Q_HOLD_CANCELLED = "q.reservation.hold.cancelled";

    public static final String Q_DEAD_LETTER = "q.reservation.dead-letter";
    private static final String DLX_HEADER   = "x-dead-letter-exchange";
    private static final String DLQ_HEADER   = "x-dead-letter-routing-key";

    // ── Exchange bean ─────────────────────────────────────────────────── //

    @Bean
    public TopicExchange reservationExchange() {
        return ExchangeBuilder.topicExchange(RESERVATION_EXCHANGE)
                .durable(true)
                .build();
    }

    // ── Dead-letter infrastructure ────────────────────────────────────── //

    @Bean
    public Queue deadLetterQueue() {
        return QueueBuilder.durable(Q_DEAD_LETTER).build();
    }

    // ── Per-event queues (durable + DLQ-routed) ───────────────────────── //

    @Bean
    public Queue holdCreatedQueue() {
        return buildDurableQueue(Q_HOLD_CREATED);
    }

    @Bean
    public Queue holdConfirmedQueue() {
        return buildDurableQueue(Q_HOLD_CONFIRMED);
    }

    @Bean
    public Queue holdExpiredQueue() {
        return buildDurableQueue(Q_HOLD_EXPIRED);
    }

    @Bean
    public Queue holdCancelledQueue() {
        return buildDurableQueue(Q_HOLD_CANCELLED);
    }

    // ── Bindings ──────────────────────────────────────────────────────── //

    @Bean
    public Binding holdCreatedBinding(Queue holdCreatedQueue, TopicExchange reservationExchange) {
        return BindingBuilder.bind(holdCreatedQueue).to(reservationExchange).with(RK_HOLD_CREATED);
    }

    @Bean
    public Binding holdConfirmedBinding(Queue holdConfirmedQueue, TopicExchange reservationExchange) {
        return BindingBuilder.bind(holdConfirmedQueue).to(reservationExchange).with(RK_HOLD_CONFIRMED);
    }

    @Bean
    public Binding holdExpiredBinding(Queue holdExpiredQueue, TopicExchange reservationExchange) {
        return BindingBuilder.bind(holdExpiredQueue).to(reservationExchange).with(RK_HOLD_EXPIRED);
    }

    @Bean
    public Binding holdCancelledBinding(Queue holdCancelledQueue, TopicExchange reservationExchange) {
        return BindingBuilder.bind(holdCancelledQueue).to(reservationExchange).with(RK_HOLD_CANCELLED);
    }

    // ── Message converter & template ─────────────────────────────────── //

    @Bean
    public MessageConverter jackson2JsonMessageConverter() {
        return new Jackson2JsonMessageConverter();
    }

    @Bean
    public RabbitTemplate rabbitTemplate(ConnectionFactory connectionFactory,
                                         MessageConverter jackson2JsonMessageConverter) {
        RabbitTemplate template = new RabbitTemplate(connectionFactory);
        template.setMessageConverter(jackson2JsonMessageConverter);
        // Mandatory flag ensures unroutable messages are returned, not silently dropped
        template.setMandatory(true);
        return template;
    }

    @Bean
    public SimpleRabbitListenerContainerFactory rabbitListenerContainerFactory(
            ConnectionFactory connectionFactory,
            MessageConverter jackson2JsonMessageConverter) {
        SimpleRabbitListenerContainerFactory factory = new SimpleRabbitListenerContainerFactory();
        factory.setConnectionFactory(connectionFactory);
        factory.setMessageConverter(jackson2JsonMessageConverter);
        factory.setDefaultRequeueRejected(false); // send to DLQ on failure
        return factory;
    }

    // ── Helpers ───────────────────────────────────────────────────────── //

    private Queue buildDurableQueue(String name) {
        return QueueBuilder.durable(name)
                .withArgument(DLX_HEADER, "")          // default exchange
                .withArgument(DLQ_HEADER, Q_DEAD_LETTER)
                .build();
    }
}
