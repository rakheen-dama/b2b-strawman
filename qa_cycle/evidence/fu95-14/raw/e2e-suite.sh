#!/bin/bash
# FU-95-14: fresh e2e stack from this worktree, then one browser suite. Hold /tmp/kazi-heavy.lock.
# Usage: e2e-suite.sh <lifecycle|depth-ii|navigation|none> <log>
#   none = fresh stack only (for OBS)
set -u
WT="$(cd "$(dirname "$0")/../../../.." && pwd)"
LOG="$2"
export PATH="$HOME/.nvm/versions/node/v20.11.1/bin:$PATH" NODE_OPTIONS="" SHELL=/bin/bash
PNPM=/opt/homebrew/bin/pnpm
{
  echo "head $(git -C "$WT" rev-parse HEAD) suite $1"
  echo "stack-start $(date -u +%FT%TZ)"
  cd "$WT" && bash compose/scripts/e2e-down.sh && bash compose/scripts/e2e-up.sh
  rc=$?
  echo "stack-ready $(date -u +%FT%TZ) rc=$rc"
  [ $rc -ne 0 ] && { echo "end $(date -u +%FT%TZ) exit=$rc"; exit $rc; }
  cd "$WT/frontend" || exit 2
  export PLAYWRIGHT_BASE_URL=http://localhost:3001
  echo "start $(date -u +%FT%TZ)"
  case "$1" in
    lifecycle) $PNPM exec playwright test --config e2e/playwright.legal-lifecycle.config.ts --project chromium ;;
    depth-ii) $PNPM exec playwright test --config e2e/playwright.legal-depth-ii.config.ts ;;
    navigation) $PNPM exec playwright test --config e2e/playwright.config.ts e2e/tests/navigation/ ;;
    none) true ;;
  esac
  rc=$?
  echo "end $(date -u +%FT%TZ) exit=$rc"
} > "$LOG" 2>&1
