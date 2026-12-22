# cardholder-front

Application porteur (Angular 18) : solde, cartes et plafonds, opérations, blocage (CFL-54). Cartes virtuelles : CFL-55.

```bash
npm ci
npm start          # http://localhost:4200, /api envoyé vers la Gateway (localhost:8080)
npm run test:ci    # tests sans interface (CHROME_BIN si Chrome n'est pas trouvé)
npm run build
```

- Appels backend **uniquement via la Gateway** : `/api/...`. Le JWT reste en mémoire, jamais dans le navigateur.
- Montants reçus en centimes, PAN toujours masqué.
- **Solde disponible = solde du compte − montant réservé** (paiements autorisés, pas encore débités).
- Le code de confirmation d'un paiement (CFL-48) s'affiche dans l'autre page : `/porteur/` (dossier `otp-demo`).

## Mise en ligne
Sur `main`, Jenkins construit l'image puis lance `deploy/cardholder-front.sh` : conteneur `cartati-cardholder-front` sur
`127.0.0.1:8092`. Une seule fois, le Nginx de la VM doit publier `/banque/` (dans le bloc `server` en 443) :

```nginx
    location = /banque { return 301 /banque/; }
    location /banque/ {
        proxy_pass http://127.0.0.1:8092/;
        proxy_set_header Host $host;
        proxy_set_header X-Forwarded-Proto $scheme;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
    }
```

## Version mobile (CFL-56)
Ionic + Capacitor, dans `cardholder-mobile/` à côté de ce dossier :
```bash
npm i -g @ionic/cli
ionic start cardholder-mobile blank --type=angular --capacitor
```
