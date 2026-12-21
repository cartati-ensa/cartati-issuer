# CFL-53 — Carte virtuelle temporaire (émetteur / équipe C)

Document de revue métier et d'intégration (préalable à CFL-55, interface porteur). Montants en
centimes entiers dans l'API, `BigDecimal` dans le code, dates ISO 8601 UTC, horloge injectée.

## 1. Endpoint porteur

`POST /api/v1/cardholder/virtual-cards` — réservé au rôle **CLIENT** (JWT du socle). Préfixe
`/api/v1/cardholder` déjà routé vers l'émetteur dans la Gateway : **aucune modification A/B**. Distinct
de l'émission ordinaire `POST /api/issuer/cards` (réservée au personnel ADMIN/AGENT).

**Requête** (`CreateVirtualCardRequest`) :

| champ            | type   | règle                                                     |
|------------------|--------|-----------------------------------------------------------|
| `accountNumber`  | string | obligatoire ; compte existant, **actif**, **MAD**, **appartenant au porteur authentifié** |
| `maxAmountCents` | entier | obligatoire, **strictement positif** (`@NotNull @Positive`) |
| `merchantId`     | string | facultatif ; restreint l'usage à ce seul commerçant       |

**Réponse** `201 Created`, `Cache-Control: no-store` (`VirtualCardResponse`) : `cardToken`, `pan`,
`cvv`, `maskedPan`, `expiryMonth`, `expiryYear`, `maxAmountCents`, `merchantId`, `virtualExpiresAt`,
`accountNumber`. **PAN/CVV renvoyés une seule fois** ; jamais stockés en clair (PAN haché HMAC, CVV
recalculé), jamais journalisés.

**Codes d'erreur** : `401` sans jeton, `403` rôle ≠ CLIENT (un ADMIN seul ne remplace pas le
porteur), `404` compte inconnu **ou appartenant à autrui** (masqué pour ne pas révéler son existence,
cohérent CFL-51), `409` compte inactif, `422` compte non MAD, `400` validation (`maxAmountCents`).

## 2. Choix métier proposés

1. **Variante durée courte, pas d'usage unique.** Durée serveur configurable
   (`cartati.issuer.virtual-card.validity`, défaut **2 h**), validée **strictement positive** au
   démarrage. L'usage unique n'est **pas** livré.
2. **Pas de solde propre, aucune réservation à la création.** La carte est liée à un compte MAD et
   débite ce compte comme une carte **DEBIT** (financement inchangé ; pas de `CardType.VIRTUAL` qui
   serait rejeté). Les métadonnées virtuelles sont portées par des colonnes nullables sur `cards`
   (`virtual_expires_at`, `max_amount`, `merchant_restriction`, migration **V8**).
3. **Plafond = enveloppe cumulée.** `maxAmountCents` borne la somme, **sur toute la vie de la carte**,
   des montants qui tiennent une réservation : autorisations **AUTORISEE** + attentes **EN_ATTENTE**
   (OTP). Captures et remboursements **ne restituent pas** l'enveloppe (ils ne changent pas la
   décision d'autorisation). Un **reversal** (annulation) la restitue. Le **rejeu** d'une même
   transaction ne consomme rien de plus. Dépassement → refus `PLAFOND_DEPASSE`. Réutilise et prolonge
   le mécanisme de plafond journalier/mensuel existant.
4. **Restriction commerçant.** Si `merchantId` est fixé, une autorisation présentant un `merchantId`
   différent est refusée. **Code public retenu : `SUSPICION_FRAUDE`** (aucun code « commerçant
   interdit » dans le contrat B→C ; à valider en revue métier).
5. **Codes de refus** (déjà au contrat, aucun code public nouveau) : expiration → `CARTE_EXPIREE`,
   dépassement → `PLAFOND_DEPASSE`, commerçant interdit → `SUSPICION_FRAUDE`.

## 3. Expiration — cas documentés

- **Avant une nouvelle autorisation.** Carte virtuelle expirée ⇒ refus `CARTE_EXPIREE` **sans
  réservation**. L'expiration est effective **à l'instant exact** (`now >= virtualExpiresAt`, borne
  incluse).
- **Pendant une attente OTP.** La prochaine opération pertinente — **soumission**, **lecture d'état
  (GET)** ou **balayage** planifié — refuse et **libère l'unique réservation exactement une fois**.
  Règle de priorité, **identique sur les trois chemins** : la **première échéance dépassée**
  détermine le refus (`virtualExpiresAt < otpExpiresAt` ⇒ `CARTE_EXPIREE` ;
  `otpExpiresAt < virtualExpiresAt` ⇒ `OTP_INVALIDE`) ; **à échéances égales, `CARTE_EXPIREE`
  l'emporte**. Le balayage existant (CFL-48) est étendu pour couvrir aussi les cartes virtuelles
  expirées.
- **Autorisation déjà accordée.** Elle n'est **pas** annulée automatiquement par l'expiration
  ultérieure de la carte : sa **capture** ou son **reversal** suit son cycle normal.
- **Remboursement après expiration.** Il **recrédite le compte lié**, avec les mêmes garanties
  d'idempotence que CFL-50. La carte n'est **ni recréée ni réactivée**.

## 4. Concurrence

Deux autorisations concurrentes sur la même carte sont sérialisées par le verrou pessimiste existant
sur la ligne `cards` (`findByPanHashForUpdate`) : l'enveloppe est recalculée sous verrou, deux
paiements ne peuvent donc jamais dépasser ensemble le maximum (vérifié sur PostgreSQL/Testcontainers).

## 5. Limites

Pas d'usage unique. Pas de frontend (CFL-55). `virtualExpiresAt` est un instant serveur ; les mois /
année techniques restent ceux de l'émission ordinaire (≈ 4 ans) et ne reflètent pas l'expiration
courte. Numéro de migration **V8** à reconfirmer sur la base cible avant publication.
