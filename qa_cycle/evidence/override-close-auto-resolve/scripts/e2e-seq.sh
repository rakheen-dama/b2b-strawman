#!/bin/bash
# override-close e2e gate: each suite on its own fresh stack built from this worktree.
# Usage: e2e-seq.sh <suite...>   suites: lifecycle depth-ii portal
set -u
W=/Users/rakheendama/Projects/2026/wt-override-close
export PATH=$HOME/.nvm/versions/node/v20.11.1/bin:$PATH NODE_OPTIONS="" SHELL=/bin/bash
PNPM=/opt/homebrew/bin/pnpm
SHA=$(git -C $W rev-parse HEAD)
TS=$(date +%Y%m%d-%H%M%S)
DIR=/tmp/override-close-e2e-$TS
mkdir -p $DIR
echo $DIR > /tmp/override-close-e2e-dir
for suite in "$@"; do
  H="# e2e $suite sha=$SHA branch=fix/override-close-auto-resolve $(date -u +%FT%TZ) fresh stack from $W"
  echo "$H" > $DIR/e2e-down-before-$suite.txt
  (cd $W && bash compose/scripts/e2e-down.sh) >> $DIR/e2e-down-before-$suite.txt 2>&1
  echo "$H" > $DIR/e2e-up-$suite.txt
  (cd $W && bash compose/scripts/e2e-up.sh) >> $DIR/e2e-up-$suite.txt 2>&1
  echo "UP_EXIT=$?" >> $DIR/e2e-up-$suite.txt
  echo "$H" > $DIR/e2e-$suite.txt
  case $suite in
    lifecycle) (cd $W/frontend && PLAYWRIGHT_BASE_URL=http://localhost:3001 $PNPM test:e2e:legal-lifecycle --reporter=line) >> $DIR/e2e-$suite.txt 2>&1 ;;
    depth-ii) (cd $W/frontend && PLAYWRIGHT_BASE_URL=http://localhost:3001 $PNPM test:e2e:legal-depth-ii --reporter=line) >> $DIR/e2e-$suite.txt 2>&1 ;;
    portal) (cd $W/portal && $PNPM test:e2e:portal --reporter=line) >> $DIR/e2e-$suite.txt 2>&1 ;;
  esac
  echo "SUITE_EXIT=$?" >> $DIR/e2e-$suite.txt
  docker compose -f $W/compose/docker-compose.e2e.yml logs backend > $DIR/backend-log-$suite.txt 2>&1
  grep -E "^\s+[0-9]+ (passed|failed|skipped|flaky|did not run)" $DIR/e2e-$suite.txt | sed "s/^/$suite: /" >> $DIR/e2e-summary.txt
done
echo "SEQ_DONE" >> $DIR/e2e-summary.txt
