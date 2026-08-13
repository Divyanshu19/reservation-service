# Limited-Drop Reservation Service

A backend service for managing limited-availability "drop" releases — concert tickets,
sneaker launches, restaurant tables, appointment slots, etc.

## Quick Start

```bash
docker-compose up --build
```

The service starts on **http://localhost:8080** with four seeded drops ready to use.

---

## Architecture

### Domain Model

| Entity | Description |
|--------|-------------|
| `Drop` | A scarce-unit release event with `opensAt` / `closesAt` window and `availableUnits` |
| `Reservation` | A temporary hold (`HELD → CONFIRMED \| EXPIRED \| CANCELLED`) |

### Oversell Prevention

Concurrent hold requests on the same drop are serialised with a **pessimistic write lock**
(`SELECT … FOR UPDATE`) on the `drops` row.  A single DB transaction decrements
`availableUnits` and creates the `Reservation` atomically — it is **impossible** to sell
more units than exist, regardless of how many concurrent requests arrive.

### Redis Usage

| Key pattern | TTL | Purpose |
|---|---|---|
| `drop:availability:{id}` | 60 s (configurable) | Cache `availableUnits` for read-heavy availability checks |
| `idem:{key}` | 24 h (configurable) | Idempotency key → reservationId mapping for duplicate-request deflection |

**Cache failure is non-fatal** — all Redis operations are wrapped in try/catch. The DB
pessimistic lock and unique index are the authoritative correctness guards; Redis is an
optimisation layer only.

### RabbitMQ Topology

```
Topic Exchange: reservation.events
  reservation.hold.created   → q.reservation.hold.created
  reservation.hold.confirmed → q.reservation.hold.confirmed
  reservation.hold.expired   → q.reservation.hold.expired
  reservation.hold.cancelled → q.reservation.hold.cancelled
  (all failures)             → q.reservation.dead-letter
```

- All queues and messages are **durable / persistent** (survive broker restart)
- Events are published **asynchronously** (`@Async`) so a slow broker never blocks API responses
- Publishing failures are **logged, not propagated** — the domain transaction has already committed

### Expiry Sweep

A scheduled task runs every 30 s (configurable via `EXPIRY_SWEEP_SECONDS`):
1. Queries all `HELD` reservations whose `expires_at <= NOW()`
2. Transitions each to `EXPIRED`
3. Returns their units to the drop via a pessimistic-lock transaction
4. Publishes `reservation.hold.expired` events

Fixed-delay scheduling prevents sweep runs from overlapping if processing takes longer than the interval.

---

## API Reference

### Drops

| Method | Path | Description |
|--------|------|-------------|
| `GET` | `/api/v1/drops` | List all drops (optional `?status=OPEN`) |
| `GET` | `/api/v1/drops/{dropId}` | Get a single drop with current availability |

### Reservations

| Method | Path | Description |
|--------|------|-------------|
| `POST` | `/api/v1/drops/{dropId}/reservations` | Place a hold |
| `POST` | `/api/v1/drops/{dropId}/reservations/{id}/confirm?customerId=X` | Confirm a hold |
| `DELETE` | `/api/v1/drops/{dropId}/reservations/{id}?customerId=X` | Cancel a hold |
| `GET` | `/api/v1/drops/{dropId}/reservations/{id}?customerId=X` | Get a reservation |
| `GET` | `/api/v1/customers/{customerId}/reservations` | List a customer's reservations |

### Create Hold — Request Body

```json
{
  "customerId": "user-abc",
  "units": 2,
  "idempotencyKey": "client-generated-uuid-optional"
}
```

**Idempotency:** If you supply an `idempotencyKey`, re-submitting the same key returns the
original reservation rather than creating a duplicate — safe for network retries.

### Error Responses

All errors return a structured JSON body:

```json
{
  "status": 409,
  "error": "Conflict",
  "message": "Drop 3 has insufficient availability: requested=5 available=2",
  "timestamp": "2024-01-15T10:30:00Z",
  "details": []
}
```

---

## Configuration

All values are externalised via environment variables. See [`.env.example`](.env.example).

| Variable | Default | Description |
|---|---|---|
| `DB_HOST` | `localhost` | MySQL host |
| `DB_NAME` | `dropstore` | Database name |
| `DB_USER` | `dropstore` | Database user |
| `DB_PASSWORD` | `dropstore` | Database password |
| `REDIS_HOST` | `localhost` | Redis host |
| `REDIS_PASSWORD` | _(empty)_ | Redis password |
| `RABBITMQ_HOST` | `localhost` | RabbitMQ host |
| `RABBITMQ_USER` | `guest` | RabbitMQ user |
| `RABBITMQ_PASSWORD` | `guest` | RabbitMQ password |
| `HOLD_TTL_MINUTES` | `15` | How long a hold lasts before expiry |
| `EXPIRY_SWEEP_SECONDS` | `30` | How often the expiry sweep runs |
| `MAX_UNITS_PER_HOLD` | `10` | Maximum units a single hold may request |
| `DROP_CACHE_TTL_SECONDS` | `60` | Redis TTL for availability cache entries |

---

## Running Tests

Tests run **without any live infrastructure** (H2 in-memory DB, Mockito for Redis/RabbitMQ):

```bash
./mvnw test
```

---

## Seeded Drops

On startup, Flyway's `V2__seed_drops.sql` inserts four sample drops:

1. **Air-Max "Obsidian"** — 50 units, opens in 2 minutes
2. **Primavera Sound VIP** — 20 units, opens in 1 minute
3. **Chef's Table at Noma** — 8 units, already **OPEN**
4. **GameBoy Micro Anniversary** — 100 units, opens in 5 minutes

---

## RabbitMQ Management UI

Available at **http://localhost:15672** (guest/guest by default) when running via docker-compose.
