#!/usr/bin/env bash
# CFL-54 : met en ligne l'application porteur sur la VM. Appelé par Jenkins (branche main) :
#   bash deploy/cardholder-front.sh <image:tag>
# Conteneur autonome (fichiers statiques, aucun secret), écoute sur 127.0.0.1:8092 seulement ; le Nginx de la VM
# le publie sous /banque/. Si la nouvelle version ne répond pas, la précédente est remise en service.
set -euo pipefail

IMAGE="${1:?usage : cardholder-front.sh <image:tag>}"
NAME=cartati-cardholder-front
PORT=8092

start() {
  docker rm -f "$NAME" >/dev/null 2>&1 || true
  docker run -d --name "$NAME" --restart unless-stopped \
    -p "127.0.0.1:$PORT:8080" --memory 64m --cap-drop ALL --security-opt no-new-privileges \
    --health-cmd 'wget -q -O /dev/null http://127.0.0.1:8080/ || exit 1' --health-interval 3s --health-retries 5 \
    "$1" >/dev/null || return 1
  for _ in $(seq 1 20); do
    [ "$(docker inspect -f '{{.State.Health.Status}}' "$NAME" 2>/dev/null)" = healthy ] && return 0
    sleep 2
  done
  docker logs --tail 30 "$NAME" || true
  return 1
}

PREVIOUS="$(docker inspect -f '{{.Config.Image}}' "$NAME" 2>/dev/null || true)"
if start "$IMAGE"; then
  echo "Application porteur en ligne : $IMAGE"
  exit 0
fi
echo "Échec de $IMAGE"
if [ -n "$PREVIOUS" ] && [ "$PREVIOUS" != "$IMAGE" ]; then
  start "$PREVIOUS" && echo "Version précédente remise en service : $PREVIOUS"
fi
exit 1
