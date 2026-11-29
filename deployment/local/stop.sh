#!/usr/bin/env bash
# Stops the local stack. --reset also deletes its data (PostgreSQL + DynamoDB volumes); the next start reseeds.
set -euo pipefail
cd "$(dirname "$0")"
if [[ "${1:-}" == "--reset" ]]; then docker compose down -v; else docker compose stop; fi
