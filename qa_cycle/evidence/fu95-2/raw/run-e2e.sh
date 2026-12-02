#!/usr/bin/env bash
# FU-95-2 E2E gate: each suite on its own fresh stack built from this worktree (holds /tmp/kazi-heavy.lock).
set -u
ROOT="$(cd "$(dirname "$0")/../../../.." && pwd)"
OUT="$ROOT/qa_cycle/evidence/fu95-2/raw"
export PATH="$HOME/.nvm/versions/node/v20.11.1/bin:$PATH" SHELL=/bin/bash NODE_OPTIONS=""
for suite in ${SUITES:-legal-lifecycle legal-depth-ii exit-month two-accounts}; do
  echo "== $suite stack down/up $(date -u +%FT%TZ)" >> "$OUT/${SUMMARY:-e2e-summary.txt}"
  bash "$ROOT/compose/scripts/e2e-down.sh" > "$OUT/e2e-${TAG:-}$suite-down.log" 2>&1
  bash "$ROOT/compose/scripts/e2e-up.sh" > "$OUT/e2e-${TAG:-}$suite-up.log" 2>&1
  echo "   stack up exit=$? $(date -u +%FT%TZ)" >> "$OUT/${SUMMARY:-e2e-summary.txt}"
  (cd "$ROOT/frontend" && PLAYWRIGHT_BASE_URL=http://localhost:3001 /opt/homebrew/bin/pnpm "test:e2e:$suite" > "$OUT/e2e-${TAG:-}$suite.log" 2>&1)
  echo "   $suite exit=$? $(date -u +%FT%TZ) :: $(grep -E '^\s+[0-9]+ (passed|failed|skipped|flaky|did not run)' "$OUT/e2e-${TAG:-}$suite.log" | tr -s ' ' | tr '\n' ';')" >> "$OUT/${SUMMARY:-e2e-summary.txt}"
done
echo "DONE $(date -u +%FT%TZ)" >> "$OUT/${SUMMARY:-e2e-summary.txt}"
