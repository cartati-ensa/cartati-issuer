-- CFL-55 : token de la carte dans le portefeuille mobile. NULL tant que le client ne l'a pas ajoutée à son téléphone.
-- Comme pour V8 : cards est créée par Hibernate, la commande tolère donc une base vide.
ALTER TABLE IF EXISTS cards
    ADD COLUMN IF NOT EXISTS wallet_token VARCHAR(64);
