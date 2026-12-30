#!/usr/bin/env bash
# Puts the server on this PC online for a test with a real iPhone, at a temporary address
# from Cloudflare. In Git Bash: backend/online-test.sh. Ctrl+C takes it offline again.
set -euo pipefail
cd "$(dirname "$0")"
PATH="$PATH:/c/Program Files (x86)/cloudflared"

docker compose up -d --wait
cargo build --release

# Our own secrets, such as GEOAPIFY_KEY for searching places and roads. Git ignores this file.
if [ -f .env ]; then
    set -a
    . ./.env
    set +a
fi

# The key in .cargo/config.toml is public, so with it anyone could log in as anyone.
AUTH_SECRET=$(openssl rand -hex 32)
export AUTH_SECRET
# Cloudflare puts the visitor's address here, for the limit on failed logins.
export CLIENT_ADDRESS_HEADER=cf-connecting-ip

cloudflared tunnel --no-autoupdate --url http://127.0.0.1:8080 2>&1 |
    grep --line-buffered -E "trycloudflare.com|ERR" &
trap 'kill $(jobs -p) 2>/dev/null' EXIT
# The settings in .cargo/config.toml don't replace the ones above.
cargo run --release
