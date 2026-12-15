ALTER TABLE IF EXISTS cards DROP COLUMN IF EXISTS cvv_hash;
ALTER TABLE IF EXISTS authorization_records DROP COLUMN IF EXISTS request_fingerprint;
