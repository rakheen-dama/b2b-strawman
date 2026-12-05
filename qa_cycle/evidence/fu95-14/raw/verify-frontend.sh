#!/bin/bash
# FU-95-14 full frontend verify as ONE && chain. Run while holding /tmp/kazi-heavy.lock.
# Usage: verify-frontend.sh <raw-log>
set -u
WT="$(cd "$(dirname "$0")/../../../.." && pwd)"
cd "$WT/frontend" || exit 2
export PATH="$HOME/.nvm/versions/node/v20.11.1/bin:$PATH" NODE_OPTIONS="" SHELL=/bin/bash
PNPM=/opt/homebrew/bin/pnpm
{
  echo "node $(node -v)"
  echo "head $(git -C "$WT" rev-parse HEAD) (tree: $(git -C "$WT" status --porcelain | wc -l | tr -d ' ') changes)"
  echo "start $(date -u +%FT%TZ)"
  rm -rf .next && $PNPM install --frozen-lockfile && $PNPM lint && $PNPM typecheck && $PNPM format:check && $PNPM test && $PNPM build
  rc=$?
  echo "end $(date -u +%FT%TZ)"
  echo "exit $rc"
} > "$1" 2>&1
