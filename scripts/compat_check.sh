#!/usr/bin/env bash
# Real plugin <-> web API ingest compatibility check (no Docker, no services).
# Starts a temporary Flask API on a free localhost port with a temp SQLite DB,
# runs the guarded JUnit integration test, verifies rows via the API's models,
# then always stops the API and removes the scratch directory (incl. the key).
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
API_DIR="${REDSTAT_API_DIR:-/home/sparklee/Desktop/Projects/redstats/web/api}"
VENV_PY="$API_DIR/.venv/bin/python"

if [[ ! -x "$VENV_PY" ]]; then
  echo "Missing API virtualenv python: $VENV_PY" >&2
  exit 1
fi

WORK="$(mktemp -d /tmp/opencode/redstat-compat.XXXXXX)"
HELPER_PID=""

cleanup() {
  if [[ -n "$HELPER_PID" ]]; then
    kill -TERM "$HELPER_PID" 2>/dev/null || true
    wait "$HELPER_PID" 2>/dev/null || true
  fi
  rm -rf "$WORK"
}
trap cleanup EXIT

"$VENV_PY" "$ROOT/scripts/compat_api.py" start \
  --api-dir "$API_DIR" --work-dir "$WORK" > "$WORK/helper.log" 2>&1 &
HELPER_PID=$!

# Bounded readiness wait (≤60s; first import + db.create_all() can be slow).
# Do not echo the key file.
for _ in $(seq 1 600); do
  [[ -f "$WORK/env.sh" ]] && break
  if ! kill -0 "$HELPER_PID" 2>/dev/null; then
    cat "$WORK/helper.log" >&2
    echo "Compatibility API helper exited before readiness" >&2
    exit 1
  fi
  sleep 0.1
done
if [[ ! -f "$WORK/env.sh" ]]; then
  cat "$WORK/helper.log" >&2
  echo "Compatibility API helper did not become ready" >&2
  exit 1
fi

set -a
# shellcheck disable=SC1090
source "$WORK/env.sh"
set +a
REDSTAT_COMPAT_KEY="$(cat "$WORK/key.txt")"
export REDSTAT_COMPAT_KEY

echo "Compat API ready at $REDSTAT_COMPAT_BASE_URL (key kept in $WORK/key.txt, mode 0600)"
"$ROOT/gradlew" -p "$ROOT" test --offline --no-daemon --rerun-tasks \
  --tests 'com.redstat.plugin.ingest.ApiCompatibilityIT'

echo "--- Java compatibility report (no secrets) ---"
cat "$REDSTAT_COMPAT_REPORT"
echo "--- API model verification ---"
"$VENV_PY" "$ROOT/scripts/compat_api.py" verify \
  --api-dir "$API_DIR" --work-dir "$WORK"

echo "Compatibility check PASSED"
