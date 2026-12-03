#!/usr/bin/env bash
# FU-95-5 E2E gate + OBS: the OBS and each suite on its own fresh stack built from this worktree
# (the caller holds /tmp/kazi-heavy.lock). The exit-month suite needs the portal outside the compose
# stack on :3002 (PORTAL_BASE_URL). Adapted from fu95-2c/raw/run-e2e.sh.
set -u
ROOT="$(cd "$(dirname "$0")/../../../.." && pwd)"
OUT="$ROOT/qa_cycle/evidence/fu95-5/raw"
OBS="$ROOT/qa_cycle/evidence/fu95-5/obs"
SUM="$OUT/e2e-summary.txt"
export PATH="$HOME/.nvm/versions/node/v20.11.1/bin:$PATH" SHELL=/bin/bash NODE_OPTIONS=""
echo "head $(git -C "$ROOT" rev-parse HEAD) node $(node -v)" >> "$SUM"
FAILED=0
for suite in ${SUITES:-obs legal-lifecycle exit-month two-accounts}; do
  echo "== $suite stack down/up $(date -u +%FT%TZ)" >> "$SUM"
  bash "$ROOT/compose/scripts/e2e-down.sh" > "$OUT/e2e-$suite-down.txt" 2>&1
  bash "$ROOT/compose/scripts/e2e-up.sh" > "$OUT/e2e-$suite-up.txt" 2>&1
  echo "   stack up exit=$? $(date -u +%FT%TZ)" >> "$SUM"
  if [ "$suite" = "obs" ]; then
    (cd "$OBS" && node 01-back-during-complete.mjs > 01-back-during-complete.stdout.txt 2>&1)
    rc=$?
    echo "   OBS exit=$rc $(date -u +%FT%TZ) :: $(grep -E '^TOTAL' "$OBS/01-back-during-complete.txt")" >> "$SUM"
    [ $rc -ne 0 ] && FAILED=1
    continue
  fi
  PORTAL_PID=""
  EXTRA=""
  if [ "$suite" = "exit-month" ]; then
    (cd "$ROOT/portal" && NEXT_PUBLIC_PORTAL_API_URL=http://localhost:8081 /opt/homebrew/bin/pnpm dev > "$OUT/portal-dev.txt" 2>&1) &
    PORTAL_PID=$!
    for _ in $(seq 1 90); do curl -sf -o /dev/null http://localhost:3002/ && break; sleep 2; done
    echo "   portal :3002 $(curl -s -o /dev/null -w '%{http_code}' http://localhost:3002/) $(date -u +%FT%TZ)" >> "$SUM"
    EXTRA="PORTAL_BASE_URL=http://localhost:3002"
  fi
  (cd "$ROOT/frontend" && env PLAYWRIGHT_BASE_URL=http://localhost:3001 $EXTRA /opt/homebrew/bin/pnpm "test:e2e:$suite" > "$OUT/e2e-$suite.txt" 2>&1)
  rc=$?
  echo "   $suite exit=$rc $(date -u +%FT%TZ) :: $(grep -E '^\s+[0-9]+ (passed|failed|skipped|flaky|did not run)' "$OUT/e2e-$suite.txt" | tr -s ' ' | tr '\n' ';')" >> "$SUM"
  [ $rc -ne 0 ] && FAILED=1
  if [ -n "$PORTAL_PID" ]; then
    pkill -P "$PORTAL_PID" 2>/dev/null; kill "$PORTAL_PID" 2>/dev/null
    lsof -ti tcp:3002 | xargs kill 2>/dev/null
  fi
done
echo "DONE $(date -u +%FT%TZ) failed=$FAILED" >> "$SUM"
exit $FAILED
