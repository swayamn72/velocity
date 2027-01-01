#!/usr/bin/env bash
# Puts the newest version of the backend on the live server. In Git Bash, with Docker running:
#   backend/deploy/update.sh
set -euo pipefail
cd "$(dirname "$0")"

address=54-253-238-124.sslip.io
key=~/.ssh/velocity
server=ubuntu@$address

docker build --platform linux/amd64 -t velocity-backend ..
echo "Sending it to the server..."
docker save velocity-backend | gzip | ssh -i "$key" "$server" 'gunzip | docker load'
scp -q -i "$key" compose.yaml Caddyfile "$server:velocity/"
# Riders on a live map connect again by themselves after the short restart.
ssh -i "$key" "$server" 'cd velocity && docker compose up -d --wait && docker image prune -f >/dev/null'

curl --fail --silent --show-error --retry 10 --retry-delay 3 --retry-all-errors "https://$address/health"
echo " - the new version is live at https://$address"
