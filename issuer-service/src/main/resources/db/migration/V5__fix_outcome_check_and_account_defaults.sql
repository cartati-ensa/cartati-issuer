-- CFL-47 / CFL-48 : correctifs de schéma constatés sur l'environnement commun.
--
-- 1. Hibernate (ddl-auto=update) a créé authorization_records AVANT l'ajout de PENDING_OTP, avec une
--    contrainte CHECK limitée à PROCESSING, AUTHORIZED et REFUSED (contrairement à ce qu'indiquait V4).
--    ddl-auto=update ne met jamais à jour une contrainte existante : chaque paiement avec OTP échouait
--    (500 côté émetteur, 503 renvoyé au switch). On recrée la contrainte avec toutes les valeurs de
--    AuthorizationOutcome.
-- 2. accounts.version (verrou optimiste) et created_at / updated_at n'ont pas de valeur par défaut :
--    un compte inséré hors application (script, SQL) avait version = NULL et faisait planter le premier
--    débit (NullPointerException dans Hibernate). On complète les lignes existantes et on pose des défauts.
--
-- Toutes les instructions tolèrent une base vide (tables encore à créer par Hibernate) : Flyway
-- s'exécute avant Hibernate au démarrage.

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM information_schema.columns
               WHERE table_schema = current_schema() AND table_name = 'authorization_records' AND column_name = 'outcome') THEN
        ALTER TABLE authorization_records DROP CONSTRAINT IF EXISTS authorization_records_outcome_check;
        ALTER TABLE authorization_records ADD CONSTRAINT authorization_records_outcome_check
            CHECK (outcome IN ('PROCESSING', 'PENDING_OTP', 'AUTHORIZED', 'REFUSED'));
    END IF;

    IF to_regclass('accounts') IS NOT NULL THEN
        ALTER TABLE accounts ADD COLUMN IF NOT EXISTS version BIGINT;
        UPDATE accounts SET version = 0 WHERE version IS NULL;
        ALTER TABLE accounts ALTER COLUMN version SET DEFAULT 0;

        IF EXISTS (SELECT 1 FROM information_schema.columns
                   WHERE table_schema = current_schema() AND table_name = 'accounts' AND column_name = 'created_at') THEN
            ALTER TABLE accounts ALTER COLUMN created_at SET DEFAULT now();
        END IF;
        IF EXISTS (SELECT 1 FROM information_schema.columns
                   WHERE table_schema = current_schema() AND table_name = 'accounts' AND column_name = 'updated_at') THEN
            UPDATE accounts SET updated_at = now() WHERE updated_at IS NULL;
            ALTER TABLE accounts ALTER COLUMN updated_at SET DEFAULT now();
        END IF;
    END IF;
END $$;
