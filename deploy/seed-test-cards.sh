#!/usr/bin/env bash
# CFL-46 / CFL-48 / CFL-51 : jeu de données de démonstration sur l'environnement commun (VM).
#
# Crée, uniquement via les API (jamais en SQL) :
#   - un porteur CLIENT dans le socle (user-service), avec son mot de passe définitif ;
#   - 3 comptes émetteur rattachés à ce porteur : normal (5 000 MAD), solde faible (20 MAD), opposition (1 000 MAD) ;
#   - une carte DEBIT par compte créé ; la carte du 3e compte est mise en opposition par le porteur.
# Les numéros de carte et CVV ne sont affichés qu'une fois par l'émetteur : le script les recopie aussi dans
# ~/cartati-demo-cards.txt sur la VM (lisible par vous seul, chmod 600). Jamais dans le dépôt ni sur WhatsApp.
#
# Idempotent : un compte qui existe déjà est seulement rattaché au porteur, sans nouvelle carte.
#
# Usage (sur la VM, en tant qu'utilisateur membre du groupe docker) :
#   bash deploy/seed-test-cards.sh
# Variables facultatives (sinon le script les demande) :
#   ADMIN_PHONE, ADMIN_PASSWORD          administrateur du socle (voir ADMIN_PHONE / ADMIN_PASSWORD du .env)
#   DEMO_CLIENT_PHONE                    téléphone du porteur de démo (défaut 0611223344)
#   DEMO_CLIENT_PASSWORD                 mot de passe définitif du porteur (10+ caractères, majuscule, minuscule, chiffre)
#   GATEWAY_URL                          défaut http://127.0.0.1:8080
#   DOCKER_NETWORK                       défaut cartati_cartati-network
#   ISSUER_URL                           URL de l'émetteur DANS le réseau Docker, défaut http://cartati-issuer:8085
set -euo pipefail

GATEWAY_URL="${GATEWAY_URL:-http://127.0.0.1:8080}"
DOCKER_NETWORK="${DOCKER_NETWORK:-cartati_cartati-network}"
ISSUER_URL="${ISSUER_URL:-http://cartati-issuer:8085}"
DEMO_CLIENT_PHONE="${DEMO_CLIENT_PHONE:-0611223344}"

die() { echo "ERREUR : $*" >&2; exit 1; }
command -v python3 >/dev/null || die "python3 est requis"
command -v curl >/dev/null || die "curl est requis"
docker network inspect "$DOCKER_NETWORK" >/dev/null 2>&1 || die "réseau Docker introuvable : $DOCKER_NETWORK"

ask() { # ask VAR "question" [secret]
  local var="$1" prompt="$2" secret="${3:-}"
  if [ -z "${!var:-}" ]; then
    if [ -n "$secret" ]; then read -r -s -p "$prompt : " "$var"; echo; else read -r -p "$prompt : " "$var"; fi
  fi
  [ -n "${!var:-}" ] || die "$var est vide"
}

# Lit un champ JSON (chemin pointé, ex. user.id) sur l'entrée standard ; vide si absent.
json() { python3 -c '
import json, sys
try:
    data = json.load(sys.stdin)
except Exception:
    sys.exit(0)
for key in sys.argv[1].split("."):
    data = data.get(key) if isinstance(data, dict) else None
print("" if data is None else data)' "$1"; }

# Appels HTTP : le corps puis, sur la dernière ligne, le code HTTP.
gw() { # gw METHOD PATH TOKEN [BODY]
  local args=(-s -X "$1" "$GATEWAY_URL$2" -H "Content-Type: application/json" -w $'\n%{http_code}')
  [ -n "$3" ] && args+=(-H "Authorization: Bearer $3")
  [ -n "${4:-}" ] && args+=(-d "$4")
  curl "${args[@]}"
}
issuer() { # issuer METHOD PATH TOKEN [BODY] — l'émetteur n'est pas exposé : appel depuis le réseau Docker
  local args=(-s -X "$1" "$ISSUER_URL$2" -H "Content-Type: application/json" -H "Authorization: Bearer $3" -w $'\n%{http_code}')
  [ -n "${4:-}" ] && args+=(-d "$4")
  docker run --rm --network "$DOCKER_NETWORK" curlimages/curl "${args[@]}"
}
body() { sed '$d' <<<"$1"; }
code() { tail -n1 <<<"$1"; }

login() { # login PHONE PASSWORD → réponse brute
  gw POST /api/auth/login "" "$(python3 -c 'import json,sys; print(json.dumps({"phoneNumber":sys.argv[1],"password":sys.argv[2]}))' "$1" "$2")"
}
change_password() { # change_password TOKEN OLD NEW
  gw POST /api/auth/change-password "$1" "$(python3 -c 'import json,sys; print(json.dumps({"currentPassword":sys.argv[1],"newPassword":sys.argv[2]}))' "$2" "$3")"
}

echo "== 1/5 Connexion administrateur"
ask ADMIN_PHONE "Téléphone de l'administrateur (ADMIN_PHONE)"
ask ADMIN_PASSWORD "Mot de passe administrateur" secret
r=$(login "$ADMIN_PHONE" "$ADMIN_PASSWORD")
[ "$(code "$r")" = 200 ] || die "connexion administrateur refusée (HTTP $(code "$r")) : $(body "$r")"
ADMIN_TOKEN=$(body "$r" | json token)
if [ "$(body "$r" | json passwordChangeRequired)" = "True" ]; then
  echo "Mot de passe provisoire : il faut le changer une fois."
  ask ADMIN_NEW_PASSWORD "Nouveau mot de passe administrateur (10+ car., majuscule, minuscule, chiffre)" secret
  r=$(change_password "$ADMIN_TOKEN" "$ADMIN_PASSWORD" "$ADMIN_NEW_PASSWORD")
  [[ "$(code "$r")" =~ ^20 ]] || die "changement du mot de passe administrateur refusé : $(body "$r")"
  r=$(login "$ADMIN_PHONE" "$ADMIN_NEW_PASSWORD")
  ADMIN_TOKEN=$(body "$r" | json token)
  echo "Mot de passe administrateur changé : mettez à jour votre gestionnaire de mots de passe."
fi
[ -n "$ADMIN_TOKEN" ] || die "jeton administrateur absent"

echo "== 2/5 Porteur de démonstration ($DEMO_CLIENT_PHONE)"
ask DEMO_CLIENT_PASSWORD "Mot de passe définitif du porteur (10+ car., majuscule, minuscule, chiffre)" secret
r=$(gw POST /api/users "$ADMIN_TOKEN" "$(python3 -c 'import json,sys; print(json.dumps({"phoneNumber":sys.argv[1],"firstName":"Porteur","lastName":"Demo","nationalId":"DEMO-0001","role":"CLIENT"}))' "$DEMO_CLIENT_PHONE")")
if [ "$(code "$r")" = 201 ]; then
  CLIENT_ID=$(body "$r" | json user.id)
  TEMP_PASSWORD=$(body "$r" | json temporaryPassword)
  t=$(login "$DEMO_CLIENT_PHONE" "$TEMP_PASSWORD")
  r2=$(change_password "$(body "$t" | json token)" "$TEMP_PASSWORD" "$DEMO_CLIENT_PASSWORD")
  [[ "$(code "$r2")" =~ ^20 ]] || die "changement du mot de passe porteur refusé : $(body "$r2")"
  echo "Porteur créé (id $CLIENT_ID)."
else
  echo "Porteur non créé (HTTP $(code "$r")) : on suppose qu'il existe déjà et on se connecte avec le mot de passe fourni."
fi
r=$(login "$DEMO_CLIENT_PHONE" "$DEMO_CLIENT_PASSWORD")
[ "$(code "$r")" = 200 ] || die "connexion du porteur refusée (HTTP $(code "$r")) : $(body "$r")"
[ "$(body "$r" | json passwordChangeRequired)" != "True" ] || die "le porteur a encore un mot de passe provisoire"
CLIENT_TOKEN=$(body "$r" | json token)
CLIENT_ID=$(body "$r" | json userId)

echo "== 3/5 Comptes émetteur"
CARDS_OUT=""
BLOCK_TOKEN=""
create_account() { # create_account NUMERO LIBELLE SOLDE_CENTIMES BLOQUER(0/1)
  local number="$1" label="$2" cents="$3" block="$4"
  local payload
  payload=$(python3 -c 'import json,sys; print(json.dumps({"accountNumber":sys.argv[1],"accountHolderName":sys.argv[2],"ownerUserId":sys.argv[3],"initialBalanceCents":int(sys.argv[4]),"currency":"MAD"}))' "$number" "$label" "$CLIENT_ID" "$cents")
  local r
  r=$(issuer POST /api/issuer/accounts "$ADMIN_TOKEN" "$payload")
  case "$(code "$r")" in
    201) echo "  $number créé ($label)";;
    409) issuer PUT "/api/issuer/accounts/$number/owner" "$ADMIN_TOKEN" "{\"ownerUserId\":\"$CLIENT_ID\"}" >/dev/null
         echo "  $number existe déjà : rattaché au porteur, aucune nouvelle carte"; return 0;;
    *)   die "création du compte $number refusée (HTTP $(code "$r")) : $(body "$r")";;
  esac
  r=$(issuer POST /api/issuer/cards "$ADMIN_TOKEN" "{\"accountNumber\":\"$number\",\"cardType\":\"DEBIT\",\"dailyLimitCents\":500000,\"monthlyLimitCents\":2000000}")
  [ "$(code "$r")" = 201 ] || die "émission de la carte pour $number refusée (HTTP $(code "$r")) : $(body "$r")"
  local b; b=$(body "$r")
  local pan; pan=$(json pan <<<"$b")
  CARDS_OUT+=$(printf '%-26s %s %s %s  %02d/%02d  CVV %s\n' "$label" "${pan:0:4}" "${pan:4:4}" "${pan:8:4} ${pan:12:4}" "$(json expiryMonth <<<"$b")" "$(( $(json expiryYear <<<"$b") % 100 ))" "$(json cvv <<<"$b")")$'\n'
  [ "$block" = 1 ] && BLOCK_TOKEN=$(json cardToken <<<"$b")
  return 0
}
create_account ACC-DEMO-001 "Normal (5 000 MAD)" 500000 0
create_account ACC-DEMO-002 "Solde faible (20 MAD)" 2000 0
create_account ACC-DEMO-003 "Opposition (1 000 MAD)" 100000 1

echo "== 4/5 Opposition de la 3e carte (par le porteur, via la Gateway)"
if [ -n "$BLOCK_TOKEN" ]; then
  r=$(gw POST "/api/issuer/cards/$BLOCK_TOKEN/block" "$CLIENT_TOKEN")
  [ "$(code "$r")" = 200 ] || die "opposition refusée (HTTP $(code "$r")) : $(body "$r")"
  echo "  carte mise en opposition"
else
  echo "  rien à faire (compte déjà existant)"
fi

echo "== 5/5 Résumé"
CARDS_FILE="$HOME/cartati-demo-cards.txt"
if [ -n "$CARDS_OUT" ]; then
  printf '%s' "$CARDS_OUT"
  ( umask 077
    { echo "# Cartes de démonstration CARTATI — créées le $(date '+%Y-%m-%d %H:%M') — porteur $DEMO_CLIENT_PHONE"
      printf '%s' "$CARDS_OUT"; } >> "$CARDS_FILE" )
  chmod 600 "$CARDS_FILE"
  echo "Copie gardée dans $CARDS_FILE (lisible par vous seul)."
else
  echo "  aucune nouvelle carte (comptes déjà créés) ; les cartes précédentes sont dans $CARDS_FILE"
fi
cat <<EOF

OTP : le porteur se connecte sur https://cartati-ensa.duckdns.org/porteur/ (téléphone $DEMO_CLIENT_PHONE et
son mot de passe) ; ses paiements en attente et leurs codes s'y affichent automatiquement.
EOF
