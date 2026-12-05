#!/bin/bash
# Usage: run-targeted.sh <label> <out-file>
# Runs the report detail page vitest file and writes a colour-free log.
set -u
WT="$(cd "$(dirname "$0")/../../../.." && pwd)"
cd "$WT/frontend" || exit 2
export PATH="$HOME/.nvm/versions/node/v20.11.1/bin:$PATH" NODE_OPTIONS="" SHELL=/bin/bash
{
  echo "# FU-95-14 $1 — head $(git -C "$WT" rev-parse --short HEAD); node $(node -v); $(date -u +%FT%TZ)"
  /opt/homebrew/bin/pnpm exec vitest run __tests__/reports/report-detail-page.test.tsx 2>&1
  echo "exit $?"
} | sed 's/\x1b\[[0-9;]*m//g' > "$2"
