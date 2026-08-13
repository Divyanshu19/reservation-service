# AI Usage

This document describes how Tabnine was used during implementation of the
Limited-Drop Reservation Service, which tools were invoked and why, and the
concrete accept/reject decisions made along the way.

---

## 1. Tools used and how context was given

### Tabnine Chat (in-IDE assistant)

The primary tool throughout the session. Context was provided in two layers:

**Structural context (supplied upfront)**  
Before generating any code, the full project requirements were pasted in one
prompt: language/framework constraints (Java 21, Spring Boot 3.2+), required
infrastructure (MySQL, Redis, RabbitMQ, Docker), test constraints (JUnit 5 +
Mockito, must run without live infra), and the four domain operations (hold,
confirm, expire, cancel). This front-loaded context prevented the AI from
making basic scope mistakes (e.g. suggesting Kafka instead of RabbitMQ, or
using `@SpringBootTest` with live infra).

**File-level context (incremental)**  
Before asking the AI to generate or modify any individual file, the current
state of its dependencies was read first — for example, `Drop.java` and
`Reservation.java` were read before asking for `ReservationService.java`, so
the AI generated method calls (`drop.reserveUnits(...)`,
`reservation.confirm()`, `drop.getUnitPrice()`) that matched the actual
entity API rather than hallucinated ones.

**Coding guidelines tool**  
`get_guidelines` was called with `language: java` before writing any
production code. The returned rules were used as an active checklist during
generation — the most relevant ones applied were:
- `TabnineDefaults::RabbitMq::DurableQueueDeliveryMode` → durable queues +
  persistent delivery mode in `RabbitMqConfig`
- `TabnineDefaults::Redis::JedisConnectionManagement` → verified Lettuce
  (not Jedis) is used, which handles pooling automatically
- `TabnineDefaults::WebFrameworks::ExceptionHandling` → `GlobalExceptionHandler`
  using `@RestControllerAdvice`
- `TabnineDefaults::WebFrameworks::InputValidationAnnotations` → `@Valid`,
  `@NotBlank`, `@Min`, `@Max` on `CreateHoldRequest`
- `TabnineDefaults::NoHardcodedSecrets` → all credentials via env vars in
  `application.yaml` and `docker-compose.yml`
- `TabnineDefaults::DependencyInjection::NoHiddenDeps` → constructor
  injection via `@RequiredArgsConstructor` everywhere, no field `@Autowired`

**`get_diagnostics` tool**  
Run on every generated file after creation to catch type errors before
moving to the next file. This was especially important after the `BigDecimal`
addition, where multiple builder call-sites in test files needed updating.

---

## 2. Accept / Reject decisions (≥ 3 concrete examples)

### Example 1 — REJECTED: optimistic locking for oversell prevention

**What the AI initially suggested**  
For the "never oversell" requirement, the AI's first suggestion was to use
JPA `@Version` optimistic locking on the `Drop` entity and retry the
transaction on `OptimisticLockException`. The generated code included a
retry loop in the service layer.

**Why it was rejected**  
Optimistic locking is the wrong tool for a thundering-herd drop opening.
When 500 users hit the endpoint simultaneously for a drop with 20 units,
optimistic locking means:
1. All 500 read the current `version`.
2. All 500 try to write back.
3. One succeeds; 499 get `OptimisticLockException` and must retry.
4. Of those 499, one succeeds; 498 retry again.
5. This degrades to serial execution *with* the overhead of repeated DB
   round-trips and exception handling.

Pessimistic write locking (`SELECT … FOR UPDATE`) serialises at the DB
level — only one transaction holds the row lock at a time, others block
and then proceed in order. No retries, no wasted round-trips. The
`@Version` field was kept on `Drop` as a secondary safety net for cache
write-back scenarios, but it is not the oversell guard.

**What was used instead**  
`@Lock(LockModeType.PESSIMISTIC_WRITE)` on `DropRepository.findByIdForUpdate`,
called from inside the `@Transactional` `createHold`, `cancelHold`, and
`expireSingleHold` methods:

```java
// DropRepository.java
@Lock(LockModeType.PESSIMISTIC_WRITE)
@Query("SELECT d FROM Drop d WHERE d.id = :id")
Optional<Drop> findByIdForUpdate(@Param("id") Long id);
```

```java
// ReservationService.java — holds the lock for the full unit-decrement + save
Drop drop = dropRepository.findByIdForUpdate(dropId)
        .orElseThrow(() -> new DropNotFoundException(dropId));
drop.reserveUnits(request.units());
dropRepository.save(drop);
```

---

### Example 2 — REJECTED: `@SpringBootTest` for the main context test

**What the AI initially suggested**  
The original `ReservationServiceApplicationTests.java` used `@SpringBootTest`,
which loads the full Spring application context. The AI's first instinct when
regenerating tests was to keep this and add `@ActiveProfiles("test")` with a
test `application-test.yaml` that wired in Testcontainers for MySQL, Redis,
and RabbitMQ.

**Why it was rejected**  
The requirement states explicitly: *"Tests — JUnit 5 + Mockito — must run
without any live infrastructure."* A `@SpringBootTest` that depends on
Testcontainers requires Docker to be running and adds 30–90 seconds to the
test suite. It violates the stated constraint and makes CI brittle (Docker
unavailable in some runner environments).

All business-logic coverage is already provided by the Mockito-based unit
tests in `ReservationServiceTest`, `DropServiceTest`, `DropCacheServiceTest`,
`DropTest`, and `ReservationTest`. The `@SpringBootTest` class was therefore
replaced with a minimal infrastructure-free smoke test:

```java
// ReservationServiceApplicationTests.java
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
```

This verifies the entry-point class exists without starting the context,
satisfying the "no live infra" constraint.

---

### Example 3 — REJECTED: `new BigDecimal(199.99)` for monetary test fixtures

**What the AI suggested**  
When the `BigDecimal` requirement was introduced, the AI populated test
builder calls using the `double`-argument `BigDecimal` constructor:

```java
// AI suggestion — WRONG
.unitPrice(new BigDecimal(199.99))
.totalPrice(new BigDecimal(399.98))
```

**Why it was rejected**  
`new BigDecimal(double)` captures the IEEE 754 binary approximation of the
double literal, not the decimal value. `new BigDecimal(199.99)` produces
`199.98999999999999488409229696005582809448242187500` — it defeats the entire
point of using `BigDecimal` for exact monetary arithmetic. The same bug
would cause `isEqualByComparingTo` assertions to fail spuriously once
arithmetic is applied, because the starting value is already imprecise.

The correct constructors are:
- `new BigDecimal("199.99")` — parses the exact decimal string
- `BigDecimal.valueOf(int)` — converts through the integer's string
  representation, safe for whole-number unit counts

**What was used instead**  
All monetary literals in tests use the `String` constructor, and
`BigDecimal.valueOf(int)` for integer-to-decimal conversions:

```java
// ReservationServiceTest.java — helper method
private Drop openDrop(int totalUnits, int availableUnits) {
    return Drop.builder()
            ...
            .unitPrice(new BigDecimal("199.99"))   // String constructor — exact
            .currency("USD")
            ...
}

private Reservation heldReservation(Drop drop, int units) {
    return Reservation.builder()
            ...
            // BigDecimal.valueOf(int) — safe integer conversion, not double cast
            .totalPrice(drop.getUnitPrice().multiply(BigDecimal.valueOf(units)))
            ...
}
```

And in `ReservationService.java`:

```java
// BigDecimal.valueOf(int) converts via string, never through double
BigDecimal totalPrice = drop.getUnitPrice()
        .multiply(BigDecimal.valueOf(request.units()));
```

---

### Example 4 — ACCEPTED (with modification): async event publishing

**What the AI suggested**  
Publishing RabbitMQ events with `@Async` on the publisher methods, catching
`AmqpException` and logging rather than propagating:

```java
@Async
public void publishHoldCreated(Reservation reservation) {
    publish(RabbitMqConfig.RK_HOLD_CREATED, buildEvent(reservation, ReservationStatus.HELD));
}
```

**Why it was accepted (with one modification)**  
The `@Async` design is correct — a slow or temporarily unavailable broker
must not block the HTTP response thread or roll back a committed transaction.
The catch-and-log failure handling is also correct for this use case: the
domain transaction has already committed so the only safe action is to log
and continue (an outbox pattern would be the production upgrade path).

The one modification made: the AI originally caught the generic `Exception`.
This was narrowed to `AmqpException` specifically — it is the contract type
from `RabbitTemplate.convertAndSend` and catching `Exception` would swallow
unexpected programming errors that should surface as failures. The comment
also makes the intent explicit so future maintainers don't widen it back:

```java
} catch (AmqpException ex) {
    // Log and continue — do not let a broker hiccup roll back or fail the API call
    log.error("Failed to publish event: routingKey={} reservationId={} error={}",
            routingKey, event.reservationId(), ex.getMessage(), ex);
}
```

---

### Example 5 — ACCEPTED: write-through cache with try/catch resilience

**What the AI suggested**  
Wrapping every Redis operation in `DropCacheService` in a try/catch with a
`log.warn` rather than propagating, and returning `Optional.empty()` on
failure:

```java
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
```

**Why it was accepted unchanged**  
This is exactly the correct design for a cache that is an optimisation layer,
not a correctness layer. Redis going down must never take the reservation
service down with it — the DB pessimistic lock is the authoritative oversell
guard. A cache miss simply falls through to MySQL. The `Number` branch handles
the reality that Jackson deserialises JSON integers as `Integer` on some
paths and as `Long` on others depending on the serialiser configuration,
which the `instanceof Integer` branch alone would miss.

The `DropCacheServiceTest` test class verifies this explicitly:

```java
@Test
@DisplayName("getCachedAvailability: should return empty and not throw on Redis exception")
void getCachedAvailability_resilientToRedisFailure() {
    when(valueOps.get("drop:availability:1")).thenThrow(new RuntimeException("Redis down"));
    assertThatCode(() -> dropCacheService.getCachedAvailability(1L))
            .doesNotThrowAnyException();
    assertThat(dropCacheService.getCachedAvailability(1L)).isEmpty();
}
```

---

## 3. How correctness was verified

**Static analysis — `get_diagnostics` after every file**  
The diagnostics tool was run on all production and test files after creation.
Zero errors were reported across all 37 files before any manual testing was
attempted. This was especially important after the `BigDecimal` addition, where
the tool immediately surfaced the 9 builder call-sites in test files that were
missing the new required fields (`unitPrice`, `currency`, `totalPrice`).

**Structural trace-through for the oversell guarantee**  
The key correctness property — "never sell more units than exist" — was traced
manually through the code path:

1. `POST /api/v1/drops/{id}/reservations` → `ReservationService.createHold`
2. `dropRepository.findByIdForUpdate(dropId)` issues `SELECT … FOR UPDATE`,
   acquiring an exclusive row lock; all other transactions block on this row.
3. `drop.reserveUnits(units)` decrements `availableUnits` in memory and
   throws `IllegalArgumentException` if `availableUnits < units`.
4. `dropRepository.save(drop)` writes the decremented count inside the same
   transaction that holds the lock.
5. `reservationRepository.save(reservation)` creates the hold record.
6. Transaction commits → lock released.

Because MySQL's `SELECT … FOR UPDATE` serialises at the row level, step 2
ensures that no two concurrent `createHold` calls can both pass the check in
step 3 for the same drop if it would result in overselling. The DB-level
`CHECK (available_units >= 0)` constraint in `V1__create_schema.sql` is a
final hard backstop.

**Idempotency path trace**  
The two-layer idempotency system was traced to verify correctness under race:

- Layer 1 (Redis `setIfAbsent`): fast path, atomic at Redis level.
- Layer 2 (DB unique index on `idempotency_key`): two concurrent requests
  with the same key that both miss the Redis check will race at the DB
  `INSERT`. Only one succeeds; the other gets `DataIntegrityViolationException`,
  which is caught and resolved by reading back the winning row.

```java
// ReservationService.java
try {
    reservation = reservationRepository.save(reservation);
} catch (DataIntegrityViolationException ex) {
    // Race: another request with the same idempotency key committed first
    return reservationRepository.findByIdempotencyKey(idempotencyKey)
            .filter(r -> r.getStatus() == ReservationStatus.HELD)
            .map(ReservationResponse::from)
            .orElseThrow(() -> new DuplicateHoldException(idempotencyKey));
}
```

**BigDecimal arithmetic verification**  
The price computation `199.99 × 2 = 399.98` was verified manually and in
the test assertion using `isEqualByComparingTo` (which ignores scale
differences, e.g. `399.98` vs `399.9800`) rather than `isEqualTo` (which
would fail on scale mismatch):

```java
// ReservationServiceTest.java
assertThat(response.totalPrice()).isEqualByComparingTo(new BigDecimal("399.98"));
```

**Test isolation verification**  
The test configuration (`application-test.yaml`) sets `flyway.enabled: false`
and `ddl-auto: create-drop`, and uses H2 in MySQL compatibility mode. The
`@SpringBootTest` was removed entirely (see reject example 2), so all tests
use only `@ExtendWith(MockitoExtension.class)` — no Spring context, no Docker,
no network calls. This was verified by checking that all test classes have
zero Spring annotations.
