-- ============================================================
-- V1 – Initial schema for the Limited-Drop Reservation Service
-- ============================================================

CREATE TABLE IF NOT EXISTS drops (
    id             BIGINT          NOT NULL AUTO_INCREMENT,
    name           VARCHAR(255)    NOT NULL,
    description    TEXT,
    total_units    INT             NOT NULL,
    available_units INT            NOT NULL,
    opens_at       DATETIME(6)     NOT NULL,
    closes_at      DATETIME(6),
    status         VARCHAR(32)     NOT NULL  DEFAULT 'SCHEDULED',
    version        BIGINT          NOT NULL  DEFAULT 0,
    created_at     DATETIME(6)     NOT NULL  DEFAULT CURRENT_TIMESTAMP(6),
    updated_at     DATETIME(6)     NOT NULL  DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),

    CONSTRAINT pk_drops          PRIMARY KEY (id),
    CONSTRAINT chk_drops_units   CHECK (available_units >= 0 AND available_units <= total_units),
    CONSTRAINT chk_drops_total   CHECK (total_units > 0)
);

CREATE INDEX idx_drops_status_opens ON drops (status, opens_at);

-- ============================================================

CREATE TABLE IF NOT EXISTS reservations (
    id              VARCHAR(36)     NOT NULL,   -- UUID
    drop_id         BIGINT          NOT NULL,
    customer_id     VARCHAR(255)    NOT NULL,
    units           INT             NOT NULL,
    status          VARCHAR(32)     NOT NULL  DEFAULT 'HELD',
    idempotency_key VARCHAR(255),
    expires_at      DATETIME(6)     NOT NULL,
    confirmed_at    DATETIME(6),
    cancelled_at    DATETIME(6),
    created_at      DATETIME(6)     NOT NULL  DEFAULT CURRENT_TIMESTAMP(6),
    updated_at      DATETIME(6)     NOT NULL  DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),

    CONSTRAINT pk_reservations          PRIMARY KEY (id),
    CONSTRAINT fk_reservations_drop     FOREIGN KEY (drop_id) REFERENCES drops (id),
    CONSTRAINT chk_reservations_units   CHECK (units > 0)
);

CREATE INDEX idx_reservations_drop_status  ON reservations (drop_id, status);
CREATE INDEX idx_reservations_customer     ON reservations (customer_id);
CREATE INDEX idx_reservations_expires_at   ON reservations (expires_at, status);
CREATE UNIQUE INDEX uidx_reservations_idempotency ON reservations (idempotency_key);
