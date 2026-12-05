#!/usr/bin/env bash
# Retire complètement TrottPlay du VPS (les autres sites ne sont pas touchés).
set -euo pipefail
systemctl disable --now trottplay 2>/dev/null || true
systemctl disable --now trottplay-depot 2>/dev/null || true
rm -f /etc/systemd/system/trottplay-depot.service
rm -f /etc/systemd/system/trottplay.service && systemctl daemon-reload
rm -f /etc/nginx/sites-enabled/trottplay /etc/nginx/sites-available/trottplay
nginx -t && systemctl reload nginx
rm -rf /opt/trottplay /var/www/trottplay-acme
userdel trottplay 2>/dev/null || true
echo "TrottPlay retiré."
