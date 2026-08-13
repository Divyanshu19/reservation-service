package com.dropstore.reservation;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * Smoke test — verifies the application entry-point exists and its
 * {@code main} method can be reflected without any live infrastructure.
 *
 * <p>Full Spring context tests would require MySQL, Redis, and RabbitMQ.
 * Business logic is covered by the Mockito-based unit tests.
 */
@DisplayName("Application smoke test")
class ReservationServiceApplicationTests {

	@Test
	@DisplayName("ReservationServiceApplication class should be present")
	void applicationClassExists() {
		assertThatCode(() ->
				Class.forName("com.dropstore.reservation.ReservationServiceApplication")
		).doesNotThrowAnyException();
	}
}
