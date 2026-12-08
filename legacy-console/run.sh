#!/usr/bin/env bash
# Kestrel Bank - Legacy Core console: build the GnuCOBOL harness if needed, then serve on :8090.
#   legacy-console/run.sh [--port 8090] [--reset]
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
"$HERE/../legacy/ensure-build.sh"
exec python3 "$HERE/server.py" "$@"
