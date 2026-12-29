# cardholder-front

**Atlas Banque**, application porteur (Angular 18) : solde, cartes et plafonds, paiements, blocage (CFL-54), et code de
confirmation des paiements en ligne (CFL-48). Cartes virtuelles et paiement par QR code : CFL-55.

```bash
npm ci
npm start          # http://localhost:4200, /api envoyé vers la Gateway (localhost:8080)
npm run test:ci    # tests sans interface (CHROME_BIN si Chrome n'est pas trouvé)
npm run build
```

- Appels backend **uniquement via la Gateway** : `/api/...`. Le JWT est gardé dans la session de
  l'onglet (`sessionStorage`) : il survit à un rechargement, pas à la fermeture de l'onglet.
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
- **Pannes** (administrateur, CFL-43) : déclencher et arrêter une panne simulée ; un bandeau la signale partout.
- **Écarts** (administrateur, CFL-62) : fichier du soir envoyé par le switch comparé aux comptes de la banque ; un
  carreau par paiement, un trou quand il manque d'un côté.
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
Même base de code que le web : une enveloppe **Capacitor** + une intégration minimale d'**Ionic** sont
ajoutées ici, avec une configuration de build mobile distincte. Pas d'application séparée, pas d'écran
Atlas dupliqué.

```bash
npm ci
npm run build:mobile     # build Angular « mobile » : base href ./, API = Gateway HTTPS (environment.mobile.ts)
npx cap sync             # copie dist/cardholder-mobile/browser vers la plateforme native + met à jour les plugins
```

- Plateforme : **Android** (`android/`). Pour créer l'APK, sans Android Studio, il faut **Java 17** (Gradle 8.2.1 ne
  démarre pas avec Java 21) et le SDK Android 34 (`platform-tools`, `platforms;android-34`, `build-tools;34.0.0`) :

  ```bash
  export JAVA_HOME=$(/usr/libexec/java_home -v 17)      # macOS
  export ANDROID_HOME=~/Library/Android/sdk
  cd android && ./gradlew assembleDebug                 # après build:mobile et cap sync
  ```

  Résultat : `android/app/build/outputs/apk/debug/app-debug.apk`. Cet APK de test n'est pas versionné.
- **Vérifié le 29/12/2026 sur un téléphone Android** : connexion à la Gateway de la VM, ajout d'une carte de test au
  téléphone, puis QR lu par le terminal du commerçant, paiement de 20 MAD accepté.
- **Configuration API centralisée** : `src/environments/environment.ts` (web, chemins relatifs `/api/...`
  routés par le Nginx de la VM) et `environment.mobile.ts` (Gateway HTTPS `https://cartati-ensa.duckdns.org`),
  injectée par le token `API_BASE_URL`. L'`auth/auth.interceptor` n'attache le JWT qu'aux appels de la
  Gateway, et renvoie à la connexion sur un 401 hors `/api/auth/`, que la base soit relative (web) ou
  absolue (mobile).
- Le build web `/banque/` et l'espace Agence (CFL-72) sont **inchangés** : Ionic n'existe que dans le
  chemin de build mobile (`main.mobile.ts` / `app.config.mobile.ts`), jamais dans le bundle web.
- **QR de paiement** (CFL-55) : `wallet/phone-dialog.component.ts` ajoute la carte au téléphone, puis affiche
  `CARTATI1:<token>:<cryptogram>` (format : `cartati-acquirer/docs/qr-portefeuille.md`). Jamais de numéro de carte dans
  le QR, et rien n'est gardé sur le téléphone. Un nouveau code est demandé à chaque affichage.
