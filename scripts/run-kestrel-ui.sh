#!/usr/bin/env bash
# Start the Kestrel Bank UI + REST API (kestrel-core-service) on H2 or PostgreSQL.
#   scripts/run-kestrel-ui.sh [h2|postgres] [--reset]
# Then open http://127.0.0.1:${KESTREL_UI_PORT:-8080}/ (REST API on the same port, OpenAPI at /v3/api-docs).
# h2:       in-memory database, loaded from baseline/seed/seed.sql on every start.
# postgres: local demo container kestrel-pg (created if missing, port 5434, local-only demo password);
#           seeded when its tables are empty; --reset empties them first so the canonical seed is reloaded.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
DB="${1:-h2}"
PORT="${KESTREL_UI_PORT:-8080}"
export JAVA_HOME="${KESTREL_JAVA_HOME:-/usr/lib/jvm/java-21-openjdk-amd64}"
JAR="$ROOT/src/kestrel-core-service/target/kestrel-core-service.jar"

( cd "$ROOT/src/kestrel-core-service" && "${MVN:-mvn}" -q -B -DskipTests package )

case "$DB" in
  h2)
    unset KESTREL_DB_URL KESTREL_DB_USER KESTREL_DB_PASSWORD
    exec "$JAVA_HOME/bin/java" -jar "$JAR" --spring.profiles.active=h2 --server.port="$PORT" --server.address=127.0.0.1
    ;;
  postgres)
    export KESTREL_DB_URL="${KESTREL_DB_URL:-jdbc:postgresql://localhost:5434/kestrel}"
    export KESTREL_DB_USER="${KESTREL_DB_USER:-postgres}"
    export KESTREL_DB_PASSWORD="${KESTREL_DB_PASSWORD:-kestrel}"
    if [[ "$KESTREL_DB_URL" == jdbc:postgresql://localhost:5434/kestrel ]]; then
      if ! docker ps --format '{{.Names}}' | grep -qx kestrel-pg; then
        docker start kestrel-pg 2>/dev/null || POSTGRES_PASSWORD="$KESTREL_DB_PASSWORD" docker run -d --name kestrel-pg -e POSTGRES_PASSWORD \
          -e POSTGRES_DB=kestrel -p 127.0.0.1:5434:5432 postgres:16 >/dev/null
        until docker exec kestrel-pg pg_isready -U postgres -d kestrel >/dev/null 2>&1; do sleep 1; done
      fi
      if [[ "${2:-}" == "--reset" ]]; then
        docker exec kestrel-pg psql -q -U postgres -d kestrel -c \
          "DO \$\$ BEGIN IF to_regclass('public.customer') IS NOT NULL THEN
             TRUNCATE public.proctran, public.account, public.customer, public.control; END IF; END \$\$;"
      fi
    fi
    exec "$JAVA_HOME/bin/java" -jar "$JAR" --spring.profiles.active=postgres --server.port="$PORT" --server.address=127.0.0.1
    ;;
  *)
    echo "usage: $0 [h2|postgres] [--reset]" >&2
    exit 2
    ;;
esac
