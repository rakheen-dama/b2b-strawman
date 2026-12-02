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

## Not run here (the QA agent's scope, 684.6)

legal-lifecycle, legal-depth-ii, portal e2e, navigation. Shared files they load that this PR
touches: `frontend/e2e/helpers/trust-balanced-month.ts` (`FirmUser` gains `"carol"`, type only),
`frontend/e2e/helpers/seed.ts` (a comment and the new `TWO_ACCOUNTS` constant),
`frontend/e2e/helpers/legal-lifecycle.ts` (one comment), `frontend/e2e/playwright.legal-lifecycle.config.ts`
(a new project; `chromium` gains one `testIgnore` entry). No behaviour of a helper changed.
