# cartati-issuer

**Équipe C (Émetteur)** — Aya, Zakaria, Safia
Projet SOA CARTATI · Jira : clé **CFL** · board « CFL – Équipe C (Émetteur) »

## Modules
| Dossier | Port | Rôle |
|---------|------|------|
| `issuer-service/` | 8085 | Comptes, cartes, autorisation, OTP, reversal, capture, réconciliation |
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
