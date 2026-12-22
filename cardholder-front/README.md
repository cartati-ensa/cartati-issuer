# cardholder-front

**Atlas Banque**, application porteur (Angular 18) : solde, cartes et plafonds, paiements, blocage (CFL-54), et code de
confirmation des paiements en ligne (CFL-48). Cartes virtuelles : CFL-55.

```bash
npm ci
npm start          # http://localhost:4200, /api envoyé vers la Gateway (localhost:8080)
npm run test:ci    # tests sans interface (CHROME_BIN si Chrome n'est pas trouvé)
npm run build
```

- Appels backend **uniquement via la Gateway** : `/api/...`. Le JWT reste en mémoire, jamais dans le navigateur.
- Montants reçus en centimes, PAN toujours masqué, sauf au personnel qui vient d'émettre une carte.
- **Solde disponible = solde du compte − montant réservé** (paiements autorisés, pas encore débités).
- L'ancienne page de codes `/porteur/` (dossier `otp-demo`) reste en ligne tant que la boutique y renvoie.

## Le paysage
- `shared/sky.ts` : le ciel (aube, jour, couchant, nuit) suit l'heure du Maroc.
- `shared/ridge.ts` : dessin des montagnes, déterministe. Sur l'accueil, chaque sommet est un des 9 derniers paiements
  réussis : plus le montant est grand, plus il est haut.
- `cards/bank-card` : le paysage d'une carte est tiré de ses quatre derniers chiffres, donc toujours le même.
- `codes/payment-codes` : le soleil descend derrière l'Atlas pendant les 5 minutes de validité du code.
- Police Schibsted Grotesk (licence OFL) servie par l'application, aucune ressource externe.

## L'espace Agence (CFL-72)
Même adresse, même connexion : un agent ou un administrateur arrive sur `/banque/agence`, un client sur son espace. Les
écrans du personnel sont chargés à la demande, et chaque droit est revérifié par les services.
- **Guichet** (agent, administrateur) : retrouver ou créer un client, ouvrir un compte, émettre une carte, bloquer une
  carte perdue.
- **Accès** (administrateur) : lister, bloquer, débloquer, redonner un mot de passe, créer agents, commerçants et administrateurs.
- `agency/handover` : numéro complet, CVV et mot de passe provisoire, affichés une seule fois jusqu'à « C'est remis ».
- `shared/portrait` : la fenêtre d'une personne, tirée de son identifiant, donc toujours la même.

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
