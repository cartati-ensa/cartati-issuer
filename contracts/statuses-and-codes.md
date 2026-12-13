# Statuts, transitions et codes de refus communs (CFL-23)

> Source de vérité pour les 3 équipes. Toute modification = PR relue par une personne de **chaque** équipe.

## Statuts de transaction
`EN_ATTENTE` · `AUTORISEE` · `REFUSEE` · `ANNULEE` · `CAPTUREE` · `REMBOURSEE`

## Transitions autorisées
| De | Vers |
|----|------|
| EN_ATTENTE | AUTORISEE, REFUSEE |
| AUTORISEE | CAPTUREE, ANNULEE |
| CAPTUREE | REMBOURSEE |

## Codes de refus
| Code | Signification |
|------|---------------|
| TODO | à compléter dans CFL-23 |

## Règles communes
- Montants en **centimes** (`long`) côté API, `BigDecimal` en calcul, jamais `double`
- `transactionId` (UUID généré par A) propagé partout et présent dans chaque log
- PAN toujours masqué hors du service de tokenisation
- Dates ISO 8601 en UTC
