# cartati-issuer

**Équipe C (Émetteur)** — Aya, Zakaria, Safia
Projet SOA CARTATI · Jira : clé **CFL** · board « CFL – Équipe C (Émetteur) »

## Modules
| Dossier | Port | Rôle |
|---------|------|------|
| `issuer-service/` | 8085 | Comptes, cartes et autorisation. OTP, lookup de transaction, reversal, capture, remboursement et réconciliation restent des suivis hors CFL-47. |
| `cardholder-front/` | 4201 | Angular (+ Ionic) : application porteur |
| `contracts/` | — | Contrat B→C + statuts/codes communs (propriété de C) |
| `contract-tests/` | — | Tests de contrat (CFL-25) |



## Lancer en local
```bash
cp .env.example .env          # puis remplir les mots de passe
docker compose up -d          # Postgres
mvn clean install
mvn -pl <module> spring-boot:run
```
Eureka (dépôt `cartati-acquirer/socle`) doit tourner sur 8761.

## Règles de travail
- Branche : `feature/CFL-xx-description` · commit : `CFL-xx message` · PR : `CFL-xx titre`
- Pas de push sur `main` : PR + 1 approbation d'un autre membre
- Aucun secret dans Git (`.env` est ignoré)

## Comptes, cartes et données de démo (CFL-46, CFL-51)

API internes de l'émetteur (non exposées par la Gateway, appelées depuis le réseau Docker) :

| Méthode | Chemin | Accès | Rôle |
|---|---|---|---|
| `POST` | `/api/issuer/accounts` | JWT ADMIN ou AGENT | Ouvrir un compte (`initialBalanceCents`, `ownerUserId` facultatif, MAD) |
| `GET` | `/api/issuer/accounts/{numéro}` | JWT ADMIN ou AGENT | Consulter un compte (montants en centimes) |
| `PUT` | `/api/issuer/accounts/{numéro}/owner` | JWT ADMIN ou AGENT | Rattacher le compte à un porteur du socle |
| `POST` | `/api/issuer/cards` | JWT ADMIN ou AGENT | Émettre une carte : PAN et CVV renvoyés **une seule fois** |
| `POST` | `/api/issuer/cards/{cardToken}/block` | JWT CLIENT propriétaire (via la Gateway) | Opposition (CFL-51) |
| `GET` | `/api/v1/cardholder/authorizations/{transactionId}/otp` | JWT CLIENT propriétaire (via la Gateway) | Consulter l'OTP (CFL-48) |

Ne jamais créer de comptes ou de cartes en SQL : le PAN n'est stocké que sous forme d'empreinte HMAC, et
les colonnes techniques (`version`, `updated_at`) doivent être renseignées.

**Données de démonstration** sur l'environnement commun : `bash deploy/seed-test-cards.sh` (sur la VM).
Le script crée un porteur, trois comptes (normal, solde faible, opposition), une carte par compte, met la
troisième en opposition et affiche les cartes une seule fois. Procédure complète :
`cartati-acquirer/docs/demo.md`.

**Migration V5** : recrée la contrainte `authorization_records_outcome_check` avec `PENDING_OTP` (créée par
Hibernate avant l'OTP, elle faisait échouer tout paiement avec OTP) et donne des valeurs par défaut à
`accounts.version`, `created_at` et `updated_at`.

## CFL-47 — portée et suivis

> **État actuel (après CFL-48)** : le CVV est vérifié et l'OTP est en place pour les paiements ECOMMERCE. Les paragraphes ci-dessous décrivent la portée initiale de CFL-47 et sont conservés pour l'historique.

- Conformément à la décision approuvée, aucune requête d'autorisation contenant un CVV n'est prise en charge tant qu'un vérificateur approuvé n'est pas intégré. Elle échoue en HTTP 503 avant empreinte, persistance ou réservation; les demandes ECOMMERCE sont donc indisponibles pour l'instant, car CFL-22 y exige un CVV. Le CVV généré à l'émission est retourné une fois au demandeur, mais n'est jamais persisté ni journalisé.
- L'idempotence s'applique aux requêtes prises en charge sans CVV : même `transactionId` et même payload rejouent la réponse enregistrée; un payload différent produit HTTP 409. L'empreinte HMAC persistée utilise une clé dédiée et ne contient aucun champ CVV. Les anciennes empreintes ont été supprimées par `V1__remove_cvv_derived_data.sql`; un enregistrement historique sans empreinte retourne un conflit plutôt que de rejouer aveuglément une réservation.
- Les données de carte stockent le PAN masqué et une empreinte HMAC à clé du PAN pour la recherche, jamais le PAN en clair. Ni le PAN en clair, ni le CVV, ni aucune donnée dérivée du CVV ne sont journalisés.
- Les limites nulles sont illimitées; les autorisations approuvées sont comptées par jour/mois calendaires UTC et les refus ne le sont pas. La libération/réconciliation des réservations et limites après reversal, capture partielle et remboursement relève des opérations de cycle de vie, hors CFL-47.
- OTP et règles spécifiques aux cartes virtuelles ne sont pas implémentés. Aucune vérification ni challenge OTP n'est effectué et la réponse indique actuellement `otpRequired=false`; cette réponse respecte la portée approuvée, mais ne doit pas être interprétée comme une vérification OTP. Les suivis de vérification CVV/ECOMMERCE, OTP, règles de carte virtuelle, funding CREDIT/PREPAID, lookup d'état, reversal, capture, remboursement et réconciliation nécessitent des tickets dédiés; aucun identifiant de ticket de suivi n'a été communiqué. Les cartes PREPAID sont refusées à l'émission et les cartes CREDIT/PREPAID échouent fermées à l'autorisation, faute de modèle de financement pris en charge.
- Carte inconnue/annulée, compte inactif et devise incompatible restent sans code de refus CFL-23 convenu; ces cas échouent en RFC 7807 `SERVICE_UNAVAILABLE` sans réservation. Un CVV invalide n'est pas vérifié car les requêtes contenant un CVV sont rejetées avant traitement.
