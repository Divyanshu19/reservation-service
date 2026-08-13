-- ============================================================
-- V3 – Add monetary columns to drops and reservations.
--
-- Why DECIMAL(19,4)?
--   DECIMAL is an exact numeric type in MySQL — no floating-point
--   rounding errors.  19 digits of precision covers all real-world
--   currency amounts; 4 decimal places satisfies the most granular
--   ISO-4217 currencies (e.g. Kuwaiti Dinar, 3 d.p.) with room to spare.
--
-- Why NOT FLOAT/DOUBLE?
--   IEEE 754 binary floating-point cannot represent decimal fractions
--   exactly.  0.1 + 0.2 != 0.3 in binary, causing silent rounding
--   errors that accumulate across arithmetic operations on prices.
-- ============================================================

ALTER TABLE drops
    ADD COLUMN unit_price DECIMAL(19, 4) NOT NULL DEFAULT 0.0000
        COMMENT 'Per-unit price; ISO-4217 currency in the currency column',
    ADD COLUMN currency   VARCHAR(3)     NOT NULL DEFAULT 'USD'
        COMMENT 'ISO-4217 currency code, e.g. USD, EUR, GBP',
    ADD CONSTRAINT chk_drops_unit_price CHECK (unit_price >= 0);

ALTER TABLE reservations
    ADD COLUMN total_price DECIMAL(19, 4) NOT NULL DEFAULT 0.0000
        COMMENT 'Snapshot of unit_price × units at hold-creation time',
    ADD CONSTRAINT chk_reservations_total_price CHECK (total_price >= 0);

-- Back-fill the seed rows inserted by V2 with real prices
-- (DEFAULT 0.0000 satisfies the NOT NULL constraint for any existing rows,
--  but we want meaningful values for the seeded demo drops)
UPDATE drops SET unit_price = 199.9900, currency = 'USD' WHERE name LIKE '%Air-Max%';
UPDATE drops SET unit_price =  85.0000, currency = 'GBP' WHERE name LIKE '%Primavera%';
UPDATE drops SET unit_price = 350.0000, currency = 'EUR' WHERE name LIKE '%Noma%';
UPDATE drops SET unit_price =  49.9900, currency = 'USD' WHERE name LIKE '%GameBoy%';
