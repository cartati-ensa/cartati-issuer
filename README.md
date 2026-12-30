# cartati-issuer

**Équipe C (Émetteur)** — Aya, Zakaria, Safia
Projet SOA CARTATI · Jira : clé **CFL** · board « CFL – Équipe C (Émetteur) »

## Modules
| Dossier | Port | Rôle |
|---------|------|------|
| `issuer-service/` | 8085 | Comptes, cartes, autorisation et OTP, avec lookup d'état, reversal (CFL-49), capture et remboursement (CFL-50). |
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

L'espace Agence (`/banque/agence`, CFL-72) s'en sert pour le personnel. La Gateway n'expose que ce dont il a
besoin ; les autres routes s'appellent depuis le réseau Docker :

| Méthode | Chemin | Accès | Rôle |
|---|---|---|---|
| `POST` | `/api/issuer/accounts` | JWT ADMIN ou AGENT | Ouvrir un compte (`initialBalanceCents`, `ownerUserId` facultatif, MAD ; numéro généré si `accountNumber` est absent) — via la Gateway |
| `GET` | `/api/issuer/accounts?ownerUserId={id}` | JWT ADMIN ou AGENT | Comptes d'un client et leurs cartes, numéros masqués — via la Gateway |
| `GET` | `/api/issuer/accounts/{numéro}` | JWT ADMIN ou AGENT | Consulter un compte (montants en centimes) |
| `PUT` | `/api/issuer/accounts/{numéro}/owner` | JWT ADMIN ou AGENT | Rattacher le compte à un porteur du socle |
| `POST` | `/api/issuer/cards` | JWT ADMIN ou AGENT | Émettre une carte : PAN et CVV renvoyés **une seule fois** — via la Gateway |
| `POST` | `/api/issuer/cards/{cardToken}/block` | JWT CLIENT propriétaire, ou ADMIN et AGENT (via la Gateway) | Opposition par le client (CFL-51) ou au guichet (CFL-72) |
| `PUT` | `/api/issuer/cards/{cardToken}/verify` | JWT ADMIN ou AGENT (via la Gateway) | Identité du porteur vérifiée (`ownerUserId`) : plafond d'une carte prépayée relevé (CFL-52, CFL-73) |
| `POST` | `/api/v1/cardholder/cards/{cardToken}/top-up` | JWT CLIENT propriétaire (via la Gateway) | Recharger une carte prépayée (`transactionId`, `amountCents`) depuis le compte lié (CFL-52) |
| `POST` | `/api/v1/cardholder/cards/{cardToken}/close` | JWT CLIENT propriétaire (via la Gateway) | Clôturer une carte prépayée et rendre son solde au compte (CFL-52) |
| `POST` | `/api/v1/cardholder/virtual-cards` | JWT CLIENT propriétaire (via la Gateway) | Créer une carte virtuelle de 2 h : numéro et CVV renvoyés **une seule fois** (CFL-53) |
| `POST` | `/api/v1/cardholder/cards/{cardToken}/wallet` | JWT CLIENT propriétaire (via la Gateway) | Ajouter la carte au téléphone : `pan` et `cvv`, vérifiés puis échangés contre un token (CFL-55) |
| `POST` | `/api/v1/cardholder/cards/{cardToken}/wallet/codes` | JWT CLIENT propriétaire (via la Gateway) | Un code pour un seul paiement, valable 2 min : `token`, `cryptogram`, `expiresAt` (CFL-55) |
| `GET` | `/api/v1/cardholder/notifications` | JWT CLIENT (via la Gateway) | Les 20 dernières nouvelles de ses paiements, reçues du switch par Kafka (CFL-30) |
| `GET` | `/api/v1/cardholder/authorizations/{transactionId}/otp` | JWT CLIENT propriétaire (via la Gateway) | Consulter l'OTP (CFL-48) |

Ne jamais créer de comptes ou de cartes en SQL : le PAN n'est stocké que sous forme d'empreinte HMAC, et
les colonnes techniques (`version`, `updated_at`) doivent être renseignées.

**Données de démonstration** sur l'environnement commun : `bash deploy/seed-test-cards.sh` (sur la VM).
Le script crée un porteur, trois comptes (normal, solde faible, opposition), une carte par compte, met la
troisième en opposition et affiche les cartes une seule fois. Procédure complète :
`cartati-acquirer/docs/demo.md`.

**Portefeuille mobile (CFL-55)** : la banque ne garde que l'empreinte du numéro. Le token est donc demandé à
`token-service` quand le client recopie sa carte, et pas à l'émission : les cartes déjà émises peuvent aussi être
ajoutées. `token-service` est trouvé par Eureka, sans réglage à ajouter. S'il est arrêté : 503, les autres paiements
continuent. Une carte virtuelle ne s'ajoute pas au téléphone : elle sert aux achats en ligne.

**Migration V5** : recrée la contrainte `authorization_records_outcome_check` avec `PENDING_OTP` (créée par
Hibernate avant l'OTP, elle faisait échouer tout paiement avec OTP) et donne des valeurs par défaut à
`accounts.version`, `created_at` et `updated_at`.

## CFL-47/49/50 — portée actuelle et suivis

- Le PAN n'est jamais persisté en clair; il est masqué pour l'affichage et indexé par empreinte HMAC. Le CVV n'est pas stocké ni journalisé, et l'empreinte de requête persistée ne contient pas le CVV.
- **Écart à résoudre avant d'affirmer la conformité CVV :** le code actuel accepte les requêtes contenant un CVV et le vérifie via `CardHasher`, alors que la décision CFL-47 approuvée impose le fail-closed jusqu'à l'intégration d'un mécanisme approuvé. L'empreinte d'idempotence exclut le CVV; deux corps ne différant que par ce champ peuvent donc être traités comme identiques. CFL-49 ne modifie pas ce comportement; une décision/fix distinct est nécessaire.
- L'idempotence d'autorisation persiste une empreinte HMAC à clé dédiée; les opérations settlement stockent leur réponse et ont une contrainte unique par type/clé. Les données CVV ne sont pas conservées dans ces empreintes.
- Les limites nulles sont illimitées; les autorisations approuvées sont comptées par jour/mois calendaires UTC et les refus ne le sont pas. CFL-49 libère une réservation une seule fois sans débiter le compte; la capture et le remboursement sont des opérations distinctes de CFL-50.
- L'OTP est pris en charge pour le parcours ECOMMERCE. Une carte PREPAID paie avec son propre solde (CFL-52); son plafond (`PREPAID_ANONYMOUS_MAX_CENTS`, `PREPAID_VERIFIED_MAX_CENTS`) limite les recharges, pas les remboursements (CFL-73), et un remboursement reçu après la clôture va sur le compte lié (CFL-74); une carte CREDIT échoue fermée à l'autorisation faute de modèle de financement pris en charge.
- Les motifs carte inconnue, carte annulée et compte inactif sont mappés à `CARTE_BLOQUEE`; CVV invalide à `SUSPICION_FRAUDE`. Devise incompatible et modèle de financement non pris en charge restent des erreurs techniques `SERVICE_UNAVAILABLE`, sans réservation.
- Les règles de limites au-delà de la réservation initiale nécessitent un suivi dédié.

## CFL-62 — réconciliation

C compare chaque fichier de compensation reçu du switch à ses propres captures et remboursements, puis garde les
écarts : absent chez C, absent du fichier, montant différent, statut différent.

La lecture de Kafka est **désactivée par défaut**. Pour l'activer sur la VM, ajouter à `issuer-service` :

```yaml
RECONCILIATION_KAFKA_ENABLED: "true"
KAFKA_BOOTSTRAP_SERVERS: kafka:19092
```

Résultats : onglet « Écarts » de l'espace Agence, ou `GET /api/v1/reconciliation/files` (jeton AGENT ou ADMIN).
Essai sans Kafka : `POST` sur la même route avec `filename` et `csvContent` ; la Gateway n'expose que le `GET`.
