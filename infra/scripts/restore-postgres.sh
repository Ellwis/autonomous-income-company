#!/usr/bin/env bash
set -euo pipefail

if [[ $# -ne 1 || ! -f "$1" ]]; then
  echo "Usage: $0 /absolute/path/to/backup.dump" >&2
  exit 2
fi

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$ROOT_DIR"

if [[ ! -f .env ]]; then
  echo "ERROR: .env not found." >&2
  exit 1
fi

set -a
# shellcheck disable=SC1091
source .env
set +a

: "${POSTGRES_DB:?POSTGRES_DB is required}"
: "${POSTGRES_USER:?POSTGRES_USER is required}"

echo "WARNING: This will overwrite data in database '$POSTGRES_DB'."
read -r -p "Type the database name to continue: " confirmation
if [[ "$confirmation" != "$POSTGRES_DB" ]]; then
  echo "Restore cancelled."
  exit 1
fi

docker compose exec -T postgres pg_restore \
  --clean --if-exists --no-owner \
  --username="$POSTGRES_USER" \
  --dbname="$POSTGRES_DB" < "$1"

echo "Restore completed. Verify application data and service health."
