#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$ROOT_DIR"

if [[ ! -f .env ]]; then
  echo "ERROR: .env not found. Copy .env.example and configure it first." >&2
  exit 1
fi

set -a
# shellcheck disable=SC1091
source .env
set +a

: "${POSTGRES_DB:?POSTGRES_DB is required}"
: "${POSTGRES_USER:?POSTGRES_USER is required}"
: "${BACKUP_DIRECTORY:?Set BACKUP_DIRECTORY to a secure path outside this VPS}"

mkdir -p "$BACKUP_DIRECTORY"
chmod 700 "$BACKUP_DIRECTORY"
timestamp="$(date -u +%Y%m%dT%H%M%SZ)"
output="$BACKUP_DIRECTORY/aic-${POSTGRES_DB}-${timestamp}.dump"

docker compose exec -T postgres pg_dump \
  --format=custom \
  --no-owner \
  --username="$POSTGRES_USER" \
  "$POSTGRES_DB" > "$output"

chmod 600 "$output"
echo "Backup created: $output"
