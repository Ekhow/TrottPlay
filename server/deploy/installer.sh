#!/usr/bin/env bash
# Exécuté SUR LE VPS par GitHub Actions (workflow « Déployer le serveur »).
# Le VPS héberge aussi d'autres sites (nginx) : ce script n'ajoute QUE des éléments TrottPlay
#   - un utilisateur système « trottplay » et le service systemd « trottplay »
#   - un fichier nginx séparé /etc/nginx/sites-available/trottplay (adresse sslip.io dédiée)
# Il ne modifie aucun autre fichier nginx, et ne recharge nginx que si « nginx -t » est OK.
# Variables attendues : DOMAIN, API_KEY, FRIENDS_PATH (adresse secrète de la page pour les amis).
set -euo pipefail
cd /opt/trottplay

command -v java > /dev/null || { apt-get update -qq; apt-get install -y -qq openjdk-21-jre-headless; }
command -v certbot > /dev/null || apt-get install -y -qq certbot
id trottplay > /dev/null 2>&1 || useradd --system --home /opt/trottplay --shell /usr/sbin/nologin trottplay
mkdir -p app amis /var/www/trottplay-acme
# Page d'installation pour les amis (copiée à chaque déploiement)
if [ -d deploy/page-amis ]; then rm -rf amis && cp -r deploy/page-amis amis; fi

# Nouveau graphe calculé par GitHub : on le bascule à la place de l'ancien
if [ -d graph-new ]; then
  systemctl stop trottplay 2>/dev/null || true
  rm -rf graph-cache-old
  [ -d graph-cache ] && mv graph-cache graph-cache-old
  mv graph-new graph-cache
  rm -rf graph-cache-old
fi
chown -R trottplay:trottplay /opt/trottplay

cp deploy/trottplay.service /etc/systemd/system/trottplay.service
systemctl daemon-reload
systemctl enable --now trottplay
systemctl restart trottplay

# TEMPORAIRE : dépôt des enregistrements de balade (127.0.0.1:8991, voir depot.py)
mkdir -p enregistrements && chown trottplay:trottplay enregistrements
cp deploy/trottplay-depot.service /etc/systemd/system/trottplay-depot.service
systemctl daemon-reload
systemctl enable --now trottplay-depot
systemctl restart trottplay-depot
# Le routage a pu démarrer avant que le dépôt libère l'ancien port : on le relance
systemctl restart trottplay

# --- nginx : uniquement notre fichier, testé avant chaque rechargement ---
SITE=/etc/nginx/sites-available/trottplay
recharger_nginx() {
  if nginx -t 2>/dev/null; then
    systemctl reload nginx
  else
    echo "Config nginx refusée : on retire le fichier TrottPlay, les autres sites ne sont pas touchés."
    rm -f /etc/nginx/sites-enabled/trottplay "$SITE"
    nginx -t && systemctl reload nginx
    exit 1
  fi
}
if [ ! -f "/etc/letsencrypt/live/$DOMAIN/fullchain.pem" ]; then
  sed "s#__DOMAIN__#$DOMAIN#g" deploy/nginx-http.conf > "$SITE"
  ln -sf "$SITE" /etc/nginx/sites-enabled/trottplay
  recharger_nginx
  # Un autre certbot (renouvellement automatique des sites clients) peut tourner en même
  # temps : on attend qu'il ait fini, jusqu'à 10 minutes.
  for i in $(seq 1 40); do pgrep -x certbot > /dev/null || break; echo "certbot occupé, on attend..."; sleep 15; done
  certbot certonly --webroot -w /var/www/trottplay-acme -d "$DOMAIN" \
    --non-interactive --agree-tos --register-unsafely-without-email \
    --deploy-hook "systemctl reload nginx"
fi
sed -e "s#__DOMAIN__#$DOMAIN#g" -e "s#__API_KEY__#$API_KEY#g" -e "s#__FRIENDS_PATH__#$FRIENDS_PATH#g" deploy/nginx-https.conf > "$SITE"
chmod 600 "$SITE"
ln -sf "$SITE" /etc/nginx/sites-enabled/trottplay
recharger_nginx
echo "Serveur TrottPlay en ligne : https://${DOMAIN}"

# Contrôle : les autres sites du VPS répondent toujours (pour info, ne bloque pas)
echo "== Sites du VPS (code HTTP)"
for f in /etc/nginx/sites-enabled/*; do
  [ "$(basename "$f")" = trottplay ] && continue
  for d in $(grep -ho 'server_name[^;]*' "$f" | sed 's/server_name//' | tr ' ' '\n' | grep '\.' | sort -u); do
    code=$(curl -sk -o /dev/null -w '%{http_code}' --max-time 10 --resolve "$d:443:127.0.0.1" "https://$d/" || echo "erreur")
    echo "$d : $code"
  done
done
