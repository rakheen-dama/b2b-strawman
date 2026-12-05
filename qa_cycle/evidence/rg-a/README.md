# RG-a — final reconciliation of a closed trust account (evidence)

Founder ruling 2026-12-05, **Option 1** (`tasks/handover-2026-12-05b-attorney-pack-batch.md` §1). Supersedes D-45
(and D-73) for the reconciliation of a closed account only. Gap first shown by draft PR #1946
(`qa_cycle/evidence/rg-a-closing-month/README.md`, cherry-picked into this branch with its characterisation test).
Branch `fix/rg-a-closed-account-final-reconciliation`; code head `e83a430ef`.

## Files

| File | What it is |
|---|---|
| `01-red.txt` | Red: the new/changed backend tests on main code (3 failures), and the new vitest cases on main frontend code (5 failures) |
| `02-green-targeted.txt` | Green, targeted: trustaccounting + every importing package, 3320 tests / 0 failures / 29 skipped (run 2); run 1's one extra failure explained |
| `verify-backend-excerpt.txt` | Full `bash scripts/verify.sh` on the code head: start/end UTC, `<testcase>` count from the surefire XML, failures/errors/skipped, BUILD line |
| `verify-frontend-excerpt.txt` | Frontend gate, one `&&` chain: lint 0/74, typecheck, prettier, vitest 6488 + 2 skipped, build |
| `obs/obs.mjs` | The browser OBS script (Playwright library, resolved from `frontend/`); exits 1 on any failed check; closes its contexts in `finally` |
| `obs/obs.txt` | The OBS run's checks (9/9 PASS), run 2 (fresh stack, exit code 0 observed; run 1 on its own fresh stack also 9/9) |
| `obs/01-close-dialog-warning.png` | Close dialog: no blocker; warning "2 months are not reconciled: November 2026 and December 2026. You can still reconcile them after the account closes, December 2026 from 31 December 2026." |
| `obs/02-reconciliation-final-entry.png` | Closed account's Reconciliation page: "Final reconciliation" entry and its notice; no "New Reconciliation" |
| `obs/03-wizard-months.png` | Wizard "Final Reconciliation": a month select offering only November 2026 and December 2026 (the latter disabled, "— from 31 Dec 2026") |
| `obs/04-wizard-balanced.png` | November reconciled against the bank statement: balanced |
| `obs/05-completed-list-locked.png` | Completed: "November 2026 list locked — R 0,00 agrees with the cashbook and the adjusted bank balance." |
| `obs/06-all-accounts-stored.png` | Trust creditors, all accounts — November 2026: firm-wide list stored ("Locked 05 Dec 2026") |
| `obs/07-after-only-closing-month.png` | Afterwards: entry still shown for December 2026 only; the wizard offers only December (not choosable yet) |
| `obs/08-transactions-still-read-only.png` | Other writes unchanged: the closed account's Transactions page shows the read-only notice and no Record button |
| `obs/statement.csv` | The Standard Bank CSV uploaded for November |
| `raw/e2e-summary.txt` | Every test line and the result line of the three e2e suites, with each suite's start / exit / end (also in `raw/e2e-*.time`) |
| `raw/obs-run2-console.txt` | Console of the OBS run 2 (exit 0) |
| `raw/*.start`, `raw/*.done`, `raw/targeted-pattern.txt` | Start / end / exit markers of the detached runs (targeted, frontend gate, full verify) and the targeted test pattern |
| `03-fixround-red.txt` | Fix round 1 (CodeRabbit Major: the window ignored the take-on cutover): the new tests on code head `e83a430ef` — 3 failures (import 201, create 201, lock reached the insert) |
| `04-fixround-green.txt` | Fix round 1, green, targeted (same pattern as `02-green-targeted.txt`): 3325 / 0 / 29 skipped |
| `raw/fixround-*.start`, `raw/fixround-*.done` | Start / end / exit markers of the fix round's runs (red, targeted, full verify, e2e) |
| `raw/*.log` (not committed) | `*.log` is gitignored. The full logs (red/green runs, targeted runs, frontend gate, e2e suites, stack up/down, full verify) stay in the builder worktree; their summary lines are in `01-red.txt`, `02-green-targeted.txt`, the two excerpts and `raw/e2e-summary.txt` |

## E2E (each on a fresh stack built from this worktree, `PLAYWRIGHT_BASE_URL=http://localhost:3001`)

| Suite | Result | Wall clock (UTC) |
|---|---|---|
| `test:e2e:exit-month` (portal on :3002, `PORTAL_BASE_URL=http://localhost:3002`) | 16 passed | 09:46:03 – 09:47:27 (1.4 min) |
| `test:e2e:two-accounts` | 13 passed | 09:48:34 – 09:49:30 (55 s) |
| `test:e2e:legal-lifecycle` | 105 passed | 09:50:23 – 09:53:24 (3.0 min) |

No spec asserted the old read-only reconciliation behaviour of a closed account; none was changed.

Fix round 1 (code head `6106d1f1e`), each on a fresh stack from this worktree (`raw/e2e-summary.txt`, `raw/fixround-e2e-*.time`):

| Suite | Result | Wall clock (UTC) |
|---|---|---|
| `test:e2e:take-on` | 17 passed | 13:22:33 – 13:25:18 (2.7 min) |
| `test:e2e:exit-month` (portal on :3002) | 16 passed | 13:26:21 – 13:27:44 (1.4 min) |

## OBS — what the browser showed, and what it could not

The e2e stack's clock is real and there is **no clock override in the e2e profile** (`BackendApplication.clock()` is
`Clock.system(SA)`; nothing in `compose/` or `application-e2e*` changes it). Closing stamps today, so the closing
month is always the current month, which cannot be reconciled before its last day. The run therefore shows the
rule on **the month before the closing month** (an account opened on 1 November with money in and out in November,
closed on 5 December): the close warning, the "Final reconciliation" entry and notice, the wizard offering only the
unlocked months up to the closing month (December listed but not choosable), November reconciled, completed and
locked through the wizard, the firm-wide November list stored, and afterwards only December offered.

**Not observed in the browser:** reconciling and locking the closing month itself after it ends. That needs the
clock to pass a month end. It is covered by `ClosedAccountFinalReconciliationIntegrationTest` (fixed SA clocks:
close on 15 March, March refused on 20 March as the future, March reconciled, completed and locked on 5 April, the
firm-wide March list stored). Adding a controllable clock to the e2e stack was not done (see the PR body for the
options).
