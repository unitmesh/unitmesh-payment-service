--liquibase formatted sql

--changeset unitmesh:002-default-minting-policies context:required
-- Finite default platform minting policies so no environment is accidentally unlimited.
INSERT INTO minting_policies (id, currency_id, user_id, scope, limit_type, limit_amount, window_seconds, status)
VALUES
    ('00000000-0000-4000-a000-000000000001', NULL, NULL, 'PLATFORM', 'PER_TRANSACTION', 100000.000000000000000000, NULL, 'ACTIVE'),
    ('00000000-0000-4000-a000-000000000002', NULL, NULL, 'PLATFORM', 'DAILY', 500000.000000000000000000, 86400, 'ACTIVE');
