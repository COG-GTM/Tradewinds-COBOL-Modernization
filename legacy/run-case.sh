#!/usr/bin/env bash
# Run one legacy program on a persistent SQLite database and print COMMAREA out,
# abend, db delta and trace as JSON (see baseline/README.md "Single-case entry point").
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
"$HERE/ensure-build.sh" >&2
exec python3 "$HERE/tools/harness.py" run-one "$@"
