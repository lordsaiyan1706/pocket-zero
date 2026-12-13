#!/usr/bin/env bash
# Runs the shared-splits migration and its tests on a throwaway local Postgres (16+). No Docker or Supabase CLI needed.
# Usage: supabase/tests-local/run.sh
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
bin="${PG_BIN:-$(ls -d /usr/lib/postgresql/*/bin 2>/dev/null | sort -V | tail -1)}"
work="$(mktemp -d)"
trap '"$bin/pg_ctl" -D "$work/data" -m immediate stop >/dev/null 2>&1 || true; rm -rf "$work"' EXIT

run() { if [ "$(id -u)" = 0 ]; then runuser -u postgres -- "$@"; else "$@"; fi; }
[ "$(id -u)" = 0 ] && chown postgres "$work"

run "$bin/initdb" -D "$work/data" -U postgres --auth=trust >/dev/null
run "$bin/pg_ctl" -D "$work/data" -o "-k $work -c listen_addresses=''" -l "$work/log" start >/dev/null
psql=(run "$bin/psql" -h "$work" -U postgres -d postgres -v ON_ERROR_STOP=1 -q -t -A)

"${psql[@]}" -f "$here/supabase_stub.sql"
for f in "$here"/../migrations/*.sql; do "${psql[@]}" -f "$f"; done
"${psql[@]}" -f "$here/shared_splits_test.sql" 2>&1 | sed 's/^psql:[^ ]* NOTICE:  //'
