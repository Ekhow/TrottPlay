#!/usr/bin/env bash
# Exécuté SUR LE VPS par GitHub Actions (workflow « Déployer le serveur »).
# Installe Docker si besoin, met en place le nouveau graphe et relance les services.
# Variables attendues : DOMAIN, API_KEY.
set -euo pipefail

if ! command -v docker > /dev/null; then
  echo "Installation de Docker..."
  curl -fsSL https://get.docker.com | sh
fi

cd /opt/trottplay
mkdir -p app   # APK de mise à jour, déposé par le workflow « APK Android »
# Le nouveau graphe arrive dans graph-new/ : on le bascule à la place de l'ancien.
if [ -d graph-new ]; then
  docker compose -f deploy/docker-compose.yml stop routage 2>/dev/null || true
  rm -rf graph-cache-old
  [ -d graph-cache ] && mv graph-cache graph-cache-old
  mv graph-new graph-cache
fi

cat > deploy/.env <<ENV
DOMAIN=${DOMAIN}
API_KEY=${API_KEY}
ENV
chmod 600 deploy/.env

docker compose -f deploy/docker-compose.yml --env-file deploy/.env up -d
# Recharge Caddy au cas où son fichier de config a changé
docker compose -f deploy/docker-compose.yml --env-file deploy/.env restart caddy
rm -rf graph-cache-old
echo "Serveur TrottPlay en ligne : https://${DOMAIN}"
