# otp-demo — application porteur de démonstration (CFL-48)

Page statique « Atlas Banque » : le porteur se connecte et voit ses paiements en ligne en attente de
confirmation, avec le code à 6 chiffres à recopier dans la boutique (équivalent d'une notification de sa
banque). Elle ne remplace pas `cardholder-front` (CFL-54/55/56).

## Ce que ça fait
1. Connexion via le login du socle (`POST /api/auth/login`, `{phoneNumber, password}`) → JWT gardé
   **en mémoire uniquement**.
2. Toutes les 3 secondes : `GET /api/v1/cardholder/authorizations/pending-otp` (en-tête `Authorization`)
   → paiements du porteur **propriétaire** du compte, non expirés, avec montant, carte masquée, code et
   compte à rebours.
3. Secours : recherche par référence de paiement (`GET /api/v1/cardholder/authorizations/{id}/otp`).
4. Déconnexion : jeton et codes effacés.
5. Première connexion : si le mot de passe est provisoire, la page fait choisir le définitif
   (`POST /api/auth/change-password`) puis ouvre l'espace.

Le soleil qui descend derrière l'Atlas montre le temps restant ; le compte à rebours suit l'heure du serveur
(en-tête `Date`), pour rester juste sur un téléphone mal réglé. Police Schibsted Grotesk (licence OFL) servie
depuis ce dossier : aucune ressource externe, conforme à la CSP stricte.

Le code n'est **jamais** transmis au marchand : le porteur le lit ici puis le saisit dans la boutique.

## Sur la VM (démonstration)
Servie par le Nginx de l'hôte sous `https://cartati-ensa.duckdns.org/porteur/`, même origine que `/api/`
(bloc `location /porteur/` dans `cartati-acquirer/deploy/nginx/cartati.conf`, avec une CSP stricte) :

```bash
sudo mkdir -p /var/www/cartati-porteur
sudo cp otp-demo/{index.html,app.js,style.css,favicon.svg,atlas.woff2,atlas-font-LICENSE.txt} /var/www/cartati-porteur/
sudo chmod 644 /var/www/cartati-porteur/*
```

Le porteur de démonstration et ses cartes sont créés par `deploy/seed-test-cards.sh`.

## En local
Prérequis : la Gateway du socle tourne et route `/api/v1/cardholder/**` vers `issuer-service`, ainsi que
`/api/auth/**`.

```bash
cd cartati-issuer/otp-demo
OTP_DEMO_GATEWAY=http://localhost:8080 python3 serve.py 8090
# puis ouvrir http://127.0.0.1:8090/
```

Le proxy `serve.py` écoute sur `127.0.0.1` uniquement, sert les fichiers statiques et relaie `/api/**`
vers la Gateway configurée (même origine → pas de CORS). Il ne journalise rien.
