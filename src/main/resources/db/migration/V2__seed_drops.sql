-- ============================================================
-- V2 – Seed a few drops so the service is usable immediately
-- ============================================================

-- unit_price uses DECIMAL literals (never FLOAT) to avoid rounding errors.
INSERT INTO drops (name, description, total_units, available_units, unit_price, currency, opens_at, closes_at, status)
VALUES
    (
        'Air-Max "Obsidian" – Limited Release',
        'Only 50 pairs of the Air-Max Obsidian colourway. US sizes 7-13.',
        50,
        50,
        199.9900,
        'USD',
        DATE_ADD(NOW(), INTERVAL 2 MINUTE),
        DATE_ADD(NOW(), INTERVAL 1 DAY),
        'SCHEDULED'
    ),
    (
        'Primavera Sound – VIP Lounge Tickets',
        '20 VIP lounge passes for the Saturday headline set.',
        20,
        20,
        85.0000,
        'GBP',
        DATE_ADD(NOW(), INTERVAL 1 MINUTE),
        DATE_ADD(NOW(), INTERVAL 7 DAY),
        'SCHEDULED'
    ),
    (
        'Chef\'s Table at Noma – March Sitting',
        '8 covers available for the exclusive March tasting menu sitting.',
        8,
        8,
        350.0000,
        'EUR',
        NOW(),
        DATE_ADD(NOW(), INTERVAL 30 DAY),
        'OPEN'
    ),
    (
        'Retro GameBoy Micro – Anniversary Edition',
        '100-unit anniversary reissue. One per customer.',
        100,
        100,
        49.9900,
        'USD',
        DATE_ADD(NOW(), INTERVAL 5 MINUTE),
        DATE_ADD(NOW(), INTERVAL 2 DAY),
        'SCHEDULED'
    );
