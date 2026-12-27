-- CFL-52 : support des cartes prépayées rechargeables

ALTER TABLE IF EXISTS cards
    ADD COLUMN IF NOT EXISTS prepaid_balance NUMERIC(19, 2);

ALTER TABLE IF EXISTS cards
    ADD COLUMN IF NOT EXISTS prepaid_reserved_balance NUMERIC(19, 2);

ALTER TABLE IF EXISTS cards
    ADD COLUMN IF NOT EXISTS prepaid_level VARCHAR(16);

-- Contrôle de cohérence des soldes et du niveau d'identification
DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = current_schema()
          AND table_name = 'cards'
          AND column_name = 'card_type'
    ) THEN
ALTER TABLE cards
    ADD CONSTRAINT ck_card_prepaid_balance
        CHECK (
            (
                card_type = 'PREPAID'
                    AND prepaid_balance IS NOT NULL
                    AND prepaid_reserved_balance IS NOT NULL
                    AND prepaid_level IS NOT NULL
                    AND prepaid_balance >= 0
                    AND prepaid_reserved_balance >= 0
                    AND prepaid_reserved_balance <= prepaid_balance
                    AND prepaid_level IN ('ANONYMOUS', 'VERIFIED')
                )
                OR
            (
                card_type <> 'PREPAID'
                    AND prepaid_balance IS NULL
                    AND prepaid_reserved_balance IS NULL
                    AND prepaid_level IS NULL
                )
            );
END IF;
END $$;