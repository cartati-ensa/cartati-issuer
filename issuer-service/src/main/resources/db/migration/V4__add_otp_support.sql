-- CFL-48 : support OTP pour les paiements en ligne (ECOMMERCE).
-- La table authorization_records est gérée par Hibernate (ddl-auto=update) ; on ajoute ici
-- explicitement les colonnes OTP pour une base déjà peuplée, sans toucher aux données existantes.
-- La colonne outcome reste un VARCHAR(16) sans contrainte CHECK (vérifié : aucune contrainte sur
-- outcome dans le schéma) : la nouvelle valeur enum PENDING_OTP (11 caractères) y tient sans migration.

ALTER TABLE IF EXISTS authorization_records
    ADD COLUMN IF NOT EXISTS otp_required BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE IF EXISTS authorization_records
    ADD COLUMN IF NOT EXISTS otp_secret VARCHAR(512);

ALTER TABLE IF EXISTS authorization_records
    ADD COLUMN IF NOT EXISTS otp_expires_at TIMESTAMP WITH TIME ZONE;

ALTER TABLE IF EXISTS authorization_records
    ADD COLUMN IF NOT EXISTS otp_attempts INTEGER NOT NULL DEFAULT 0;

-- Les autorisations historiques (avant CFL-48) gardent otp_required=false et otp_attempts=0 :
-- elles sont traitées comme « OTP jamais applicable ».
