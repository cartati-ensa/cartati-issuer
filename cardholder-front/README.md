# cardholder-front

Application porteur (Angular) : solde, opérations, blocage CFL-54 · cartes virtuelles CFL-55.

Pas encore généré : la première personne qui commence le front lance, **depuis la racine du dépôt** :
```bash
npx @angular/cli@18 new cardholder-front --routing --style=scss --skip-git
```
puis supprime ce README (Angular en crée un) et ouvre une PR.

- Appels backend **uniquement via la Gateway** : `http://localhost:8080/api/...`
- Montants affichés depuis des centimes, PAN toujours masqué (`**** **** **** 1234`)

## Version mobile (CFL-56)
Ionic + Capacitor, dans `cardholder-mobile/` à côté de ce dossier :
```bash
npm i -g @ionic/cli
ionic start cardholder-mobile blank --type=angular --capacitor
```

