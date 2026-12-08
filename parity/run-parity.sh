#!/usr/bin/env bash
# Kestrel Bank parity: legacy COBOL (GnuCOBOL harness) vs the Java 21 service.
#   parity/run-parity.sh [--db h2|postgres|both] [--program NAME]
# Exit 0 only when every ported case MATCHes on every selected database (NOT-PORTED is
# allowed, DIFF and ERROR are not). PostgreSQL: KESTREL_PARITY_PG_URL (default
# jdbc:postgresql://localhost:5434/kestrel; parity cleans its own kestrel_parity schema there,
# never KESTREL_DB_URL) with KESTREL_DB_USER / KESTREL_DB_PASSWORD.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/.." && pwd)"
export KESTREL_JAVA_HOME="${KESTREL_JAVA_HOME:-/usr/lib/jvm/java-21-openjdk-amd64}"
"$ROOT/legacy/ensure-build.sh"
( cd "$ROOT/src/kestrel-core-service" && JAVA_HOME="$KESTREL_JAVA_HOME" "${MVN:-mvn}" -q -B -DskipTests package )
exec python3 "$HERE/parity.py" "$@"
