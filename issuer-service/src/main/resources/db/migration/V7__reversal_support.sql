-- CFL-49: retain the reversal timestamp without replacing the original authorization outcome.
-- Existing rows remain unchanged; Flyway runs before Hibernate on both empty and existing databases.
ALTER TABLE IF EXISTS authorization_records
    ADD COLUMN IF NOT EXISTS cancelled_at TIMESTAMP WITH TIME ZONE;

-- OperationResponse.result includes NOTHING_TO_REVERSE (18 characters).
ALTER TABLE IF EXISTS payment_operations
    ALTER COLUMN result SET DATA TYPE VARCHAR(32);
