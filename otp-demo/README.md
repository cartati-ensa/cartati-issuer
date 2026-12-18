# otp-demo — écran porteur minimal (CFL-48)

Démo **isolée** pour montrer la consultation de l'OTP par le porteur authentifié. Ne remplace pas
`cardholder-front` (CFL-54/55/56) : page statique + petit proxy local, uniquement pour la démo.

## Ce que ça fait
1. Connexion via le login du socle (`POST /api/auth/login`, `{phoneNumber, password}`) → JWT.
2. Saisie de la référence du paiement (`transactionId`).
3. Consultation du code via `GET /api/v1/cardholder/authorizations/{transactionId}/otp`
   (en-tête `Authorization: Bearer <JWT>`), qui n'aboutit que pour le **propriétaire** du compte,
   pendant une attente OTP non expirée.
4. Déconnexion : le JWT (gardé **en mémoire** uniquement) et le code affiché sont effacés.

Le code n'est **jamais** transmis automatiquement au marchand : le porteur le lit ici puis le saisit
dans le parcours de paiement de la boutique.

## Lancer en local
Prérequis : la Gateway du socle tourne (ex. `http://localhost:8080`) et route `/api/v1/cardholder/**`
vers `issuer-service` (ajout CFL-48 côté acquirer/Gateway), ainsi que `/api/auth/**`.

```bash
cd cartati-issuer/otp-demo
OTP_DEMO_GATEWAY=http://localhost:8080 python3 serve.py 8090
# puis ouvrir http://127.0.0.1:8090/
```

Le proxy `serve.py` :
- écoute sur `127.0.0.1` uniquement ;
- sert les fichiers statiques et relaie `/api/**` vers la Gateway configurée (même origine → pas de CORS) ;
- ne modifie pas la Gateway, n'ouvre aucune autre destination, ne journalise rien.

Données de test exclusivement fictives. Aucun secret n'est stocké côté navigateur.
