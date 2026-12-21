-- CFL-53 : carte virtuelle temporaire (métadonnées sur la table cards).
--
-- ⚠️ NUMÉRO À CONFIRMER SUR LA BASE CIBLE AVANT PUBLICATION / FUSION / DÉPLOIEMENT. Au dernier
--    contrôle local, origin/main va jusqu'à V7 (CFL-49 reversal) ; V8 est le prochain numéro libre.
--    Vérifier flyway_schema_history sur la base avant d'appliquer ; renuméroter sans jamais réécrire
--    V1–V7 si un autre ticket occupe déjà V8.
--
-- Comme pour V4–V7 : cards est gérée par Hibernate (ddl-auto=update) et Flyway s'exécute avant
-- Hibernate. Les instructions tolèrent une base vide (table créée ensuite par Hibernate) ; sur base
-- existante elles complètent le schéma sans toucher aux données. Toutes les colonnes sont NULLABLE :
-- une carte ordinaire n'en porte aucune valeur ; leur présence marque une carte virtuelle.

-- 1. Instant d'expiration de la carte virtuelle (UTC). NULL pour une carte ordinaire.
ALTER TABLE IF EXISTS cards
    ADD COLUMN IF NOT EXISTS virtual_expires_at TIMESTAMP WITH TIME ZONE;

-- 2. Enveloppe cumulée des montants autorisés (AUTORISEE + EN_ATTENTE) d'une carte virtuelle.
ALTER TABLE IF EXISTS cards
    ADD COLUMN IF NOT EXISTS max_amount NUMERIC(19, 2);

-- 3. Restriction facultative à un seul commerçant (merchantId du contrat d'autorisation).
ALTER TABLE IF EXISTS cards
    ADD COLUMN IF NOT EXISTS merchant_restriction VARCHAR(32);
