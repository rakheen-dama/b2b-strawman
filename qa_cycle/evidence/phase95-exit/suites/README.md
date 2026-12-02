# Phase 95 exit (684A) — suites run by the builder (684.1–684.3)

Each suite ran **alone on its own fresh e2e stack** (`bash compose/scripts/e2e-down.sh && bash
compose/scripts/e2e-up.sh`), from the worktree, holding `/tmp/kazi-heavy.lock`, never overlapping a
Maven verify. The code that ran is this PR's commit: `shasum -a 256 -c
qa_cycle/evidence/phase95-exit/suites/files-sha256.txt` (taken after the last run) checks every
changed spec, helper, config and `package.json`.

## Results

| Suite (command) | Result | Run window (UTC) | Tail | Full log |
|---|---|---|---|---|
| two-accounts (`pnpm test:e2e:two-accounts`) — **new** | **13 passed**, 0 failed, 0 skipped (51.9 s) | 2026-12-02 11:01:38 → 11:02:40 | `two-accounts.txt` | `runs/two-accounts-run-of-record.txt` |
| exit-month (`pnpm test:e2e:exit-month`, production portal on :3002) — D-1 rewritten | **16 passed** (1.2 min) | 11:04:05 → 11:05:22 | `exit-month.txt` | `runs/exit-month.txt` |
| take-on (`pnpm test:e2e:take-on`) — B-1 removed | **17 passed** (2.6 min; its 2 DEFERRED annotations unchanged) | 11:11:33 → 11:14:20 | `take-on.txt` | `runs/take-on.txt` |
| FE-GATE (`lint`, `typecheck`, `format:check`, full vitest, `build`; node v20.11.1) | **green**: 591 files, **6410 passed + 2 skipped** | 11:18 | `fe-gate.txt` | — |

Against the baseline (`qa_cycle/evidence/phase95/baseline/README.md`, latest floors 683B / 679B):
exit-month 16 = 16; take-on 17 = 17 (the client deposit and payment went inside step 15, D-235);
vitest 591 / 6410 + 2 = the 683B floor (no unit test changed); two-accounts is new.

## Earlier attempts (each on its own fresh stack; every failure a spec selector or a spec
expectation, fixed before the next stack — `../found.md` N-1…N-5)

| Attempt | Suite | Result | Cause | Log |
|---|---|---|---|---|
| 1 | two-accounts | 9 passed, 1 failed (10), 3 not run | SoA activity rows also carry the account label (two `tr` matched) | `runs/ta-attempt1.txt` |
| 2 | two-accounts | 9 / 1 / 3 | the `has:` locator was rooted at `body` (matched nothing) | `runs/ta-attempt2.txt` |
| 3 | two-accounts | 9 / 1 / 3 | CTS row text runs cells together; asserted cell by cell instead | `runs/ta-attempt3.txt` |
| 4 | two-accounts | 0 / 1 / 12 | stack never came up: Docker VM disk full (`e2e-postgres` initdb) — pruned, not a code issue | `runs/ta-attempt4-stack-disk-full.txt` |
| 5 | two-accounts | 10 / 1 / 2 | close blocked by **two** blockers (client ledger + cashbook), not one | `runs/ta-attempt5.txt` |
| 6 | two-accounts | 10 / 1 / 2 | `evidenceShot` scroll wait never settled (F-684A-1); plain screenshot used | `runs/ta-attempt6.txt` |
| 7 | two-accounts | 12 / 1 / 0 | member Settings shows the settings-family "no access" notice | `runs/ta-attempt7.txt` |
| 8 | two-accounts | 12 / 1 / 0 | member's Fees group has no sub-tab menu | `runs/ta-attempt8.txt` |
| 1 | take-on | 14 passed, 1 failed (15), 2 not run — every step-15 figure passed; Mailpit +2 | the two client postings email the client (D-238) | `runs/take-on-attempt1.txt` |

## QA agent's runs (684.6) — each on its own fresh stack

`e2e-down.sh && e2e-up.sh` from this worktree before each (volumes removed, seed re-run; containers
in `runs/*-stack-containers.txt`), one stack at a time, `/tmp/kazi-heavy.lock` held from 11:31 to
11:55 UTC and released after the last `e2e-down.sh`; no Maven ran. Stacks L used head `0637bc8d0`;
D, P and N used `071a0e390`, which adds evidence files only (`git diff 0637bc8d0..071a0e390 --stat`
touches `qa_cycle/` alone), so every run exercised the PR's code. Node v20.11.1; no `--` before flags;
env vars scoped per command (no `PLAYWRIGHT_BASE_URL` in the portal run); the tree restored after
each run (`git status` clean apart from evidence).

| Stack | Suite (command) | Baseline (678.1 / latest floor) | Result | Window (UTC) | Tail | Full log |
|---|---|---|---|---|---|---|
| O | two-accounts (`pnpm test:e2e:two-accounts`), re-run before the OBS | — (new) | **13 passed** (53.1 s) | 11:33 → 11:34 | `../run-of-record/two-accounts-run.txt` | same |
| L | legal-lifecycle (`pnpm test:e2e:legal-lifecycle`) | 105 / 105 | **105 passed** (2.9 min) | 11:46:07 → 11:49:03 | `legal-lifecycle.txt` | `runs/legal-lifecycle.txt` |
| D | legal-depth-ii (`pnpm test:e2e:legal-depth-ii`) | 40 + 4 skipped / 40 + 4 | **40 passed, 4 skipped** (1.8 min) — the known `test.fixme` (`day-30-45-soa-writeoff.spec.ts`, SoA download on the e2e stack) + 3 opt-in `null-prefetch-probe.spec.ts` | 11:50:03 → 11:51:54 | `legal-depth-ii.txt` | `runs/legal-depth-ii.txt` |
| P | portal e2e (`cd portal && pnpm test:e2e:portal`; production portal on :3002 built with `NEXT_PUBLIC_PORTAL_API_URL=http://localhost:8081`) | 34 / 34 | **34 passed** (14.3 s) | 11:53:13 → 11:53:29 | `portal-e2e.txt` | `runs/portal-e2e.txt` |
| N | navigation (D-151; `pnpm test:e2e:navigation`) | — / 17 | **17 passed** (6.8 s) | 11:54:50 → 11:54:58 | `navigation.txt` | `runs/navigation.txt` |
| — | HB-1 `no-primary-fallback` (`pnpm exec vitest run __tests__/no-primary-fallback.test.ts` + grep) | allow-list empty since 681A | **allow-list `[]`** (`no-primary-fallback.test.ts:38`), **28 passed** | 11:49 | `no-primary-fallback.txt` | same |

Every count equals its baseline: lifecycle 105 = 105, depth-ii 40 + 4 = 40 + 4, portal 34 = 34,
navigation 17 = 17 (the default seed is still single-account, so these suites prove a one-account
firm sees no change — 684.1's assertion). With the builder's exit-month 16 = 16 and take-on 17 = 17
above, every suite of 684.6 is at its floor; two-accounts (13) is new.

**BE-VERIFY (exit regression) was run by the orchestrator on `main` @ `79ec8cb8b`**, not on this
branch and not by the QA agent: `cd backend && ./mvnw clean -q && bash scripts/verify.sh -q` → exit
0, 990 report files, **8 720 `<testcase>` / 0 failures / 0 errors / 55 skipped**, finished
2026-12-02 12:25 SAST — equal to the 683B floor (8 720 / 0 / 0 / 55 @ `f41c16cef`). This PR touches
nothing under `backend/`, so the run on `main` is the backend state this PR ships with.
