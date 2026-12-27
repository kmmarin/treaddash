#!/bin/bash
# certbot deploy hook: copy a renewed certificate to /etc/treaddash/certs (readable by the treaddash group only)
# and restart the dashboard. Install:
#   sudo install -m 0755 bridge/certbot-deploy-hook.sh /etc/letsencrypt/renewal-hooks/deploy/treaddash.sh
# It only copies files on this machine. Use the DNS challenge (docs/https.md): no port has to be opened or forwarded.
# certbot sets RENEWED_LINEAGE (e.g. /etc/letsencrypt/live/treaddash.example.com).
set -euo pipefail
[ -n "${RENEWED_LINEAGE:-}" ] || { echo "RENEWED_LINEAGE not set (run by certbot)" >&2; exit 1; }
D=/etc/treaddash/certs
install -d -m 0750 -o root -g treaddash "$D"
install -m 0644 -o root -g treaddash "$RENEWED_LINEAGE/fullchain.pem" "$D/fullchain.pem"
install -m 0640 -o root -g treaddash "$RENEWED_LINEAGE/privkey.pem" "$D/privkey.pem"
systemctl restart treaddash-web.service
