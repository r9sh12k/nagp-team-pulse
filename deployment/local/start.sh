#!/usr/bin/env bash
# One-command local setup: builds everything from source, starts the stack, seeds the demo organisation.
#   ./deployment/local/start.sh            first run takes ~10-15 min (downloads + build); later ~1-2 min
set -euo pipefail
cd "$(dirname "$0")"
command -v docker >/dev/null || { echo "Docker is required: https://docs.docker.com/get-docker/"; exit 1; }

docker compose up -d --build
echo "Waiting for the demo data (first start: a few minutes)..."
code=$(docker wait "$(docker compose ps -aq seed)")
if [[ "$code" != "0" ]]; then
  docker compose logs --no-log-prefix seed | tail -n 30
  echo "Seeding failed (exit $code). Service status: docker compose -f deployment/local/docker-compose.yml ps" >&2
  exit 1
fi
docker compose logs --no-log-prefix seed | tail -n 1
cat <<MSG

  TeamPulse is running:   http://localhost:5173
  Sign in:                admin@teampulse.local / TeamPulse@2026   (all demo users: README.md)
  Emails (Mailpit):       http://localhost:8025

  Stop:   ./deployment/local/stop.sh          Reset all data:  ./deployment/local/stop.sh --reset
MSG
