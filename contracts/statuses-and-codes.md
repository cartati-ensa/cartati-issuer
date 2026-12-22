# Statuts, transitions et codes de refus communs (CFL-23)

> Source de vérité pour les 3 équipes. Toute modification = PR relue par une personne de **chaque** équipe.

## Statuts de transaction
| Statut | Définition métier |
|--------|-------------------|
| `EN_ATTENTE` | Transaction en attente d'une décision finale, notamment lorsqu'un OTP est requis ou qu'aucune réponse définitive n'a encore été reçue. |
| `AUTORISEE` | Montant réservé chez l'émetteur, pas encore débité. |
| `REFUSEE` | Paiement refusé pour un motif métier (porte un `declineCode`). |
| `ANNULEE` | Transaction annulée avant capture. Toute réservation éventuellement effectuée est libérée. |
| `CAPTUREE` | Paiement confirmé et débité (entre dans la compensation). |
| `REMBOURSEE` | Montant capturé intégralement remboursé. |

## Transitions autorisées
| De | Vers |
|----|------|
| EN_ATTENTE | AUTORISEE, REFUSEE, ANNULEE |
| AUTORISEE | CAPTUREE, ANNULEE |
| CAPTUREE | REMBOURSEE |

- **Remboursement partiel** : un remboursement partiel **conserve** le statut `CAPTUREE`. Le passage à
  `REMBOURSEE` a lieu **uniquement** quand le cumul des remboursements = montant capturé.
- **États terminaux** (aucune transition sortante) : `REFUSEE`, `ANNULEE`, `REMBOURSEE`.

## Codes de refus
Ces codes accompagnent un **refus métier** (`status: REFUSEE`, voir la section
« Refus métier vs erreur technique »). Cas particulier : `BANQUE_INDISPONIBLE` peut aussi apparaître
sur `ANNULEE`, décrit dans la section « Usage du `declineCode` » ci-dessous.

| Code | Signification |
|------|---------------|
| `SOLDE_INSUFFISANT` | Solde ou provision insuffisant |
| `CARTE_BLOQUEE` | Carte en opposition ou bloquée |
| `CARTE_EXPIREE` | Carte (ou carte virtuelle) expirée |
| `PLAFOND_DEPASSE` | Plafond journalier, mensuel ou de carte virtuelle dépassé |
| `OTP_INVALIDE` | OTP faux, expiré ou nombre d'essais dépassé |
| `SUSPICION_FRAUDE` | Refus anti-fraude, ou token/cryptogramme rejoué ou invalide |
| `BANQUE_INDISPONIBLE` | Émetteur injoignable (timeout, circuit ouvert, mode panne), ou aucun émetteur connu pour ce BIN |

### Usage du `declineCode`
Comportements constatés dans les contrats actuels (sans modification de ces contrats) :
- `REFUSEE` : un `declineCode` métier est **toujours** attendu.
- A→B (CFL-21) : une transaction `ANNULEE` peut porter `BANQUE_INDISPONIBLE` après un timeout B→C ou
  une indisponibilité émetteur (HTTP 503) suivie d'un reversal.
- B→C (CFL-22) : `declineCode` est restreint à `REFUSEE` dans `AuthorizationResponse` ; les opérations
  (reversal/capture/refund) utilisent le schéma distinct `OperationResponse`.
- Cas **annulation volontaire** (marchand/client) : les contrats actuels ne définissent pas
  explicitement la présence ou l'absence d'un `declineCode` — **à confirmer collectivement**.
- ⚠️ La présence d'un `declineCode` sur `ANNULEE` diffère entre A→B et B→C : point à **valider par les
  trois équipes**, non tranché ici.

## Refus métier vs erreur technique
- **Refus métier** : `status: REFUSEE` + `declineCode`, renvoyé en **HTTP 200** (c'est une réponse, pas
  une erreur).
- **Erreur technique** : **HTTP 4xx/5xx**, format RFC 7807 (`ApiError` / `Problem`), p. ex.
  `VALIDATION_ERROR` (400) ou `SERVICE_UNAVAILABLE` (503). La liste complète des codes techniques est
  définie dans les contrats OpenAPI (B→C et A→B) et n'est pas recopiée ici pour éviter toute divergence.

## Règles communes
- Montants en **centimes** (`long`) côté API, `BigDecimal` en calcul, jamais `double`
- `transactionId` (UUID généré par A) propagé partout et présent dans chaque log
- PAN toujours masqué hors du service de tokenisation
- Dates ISO 8601 en UTC
