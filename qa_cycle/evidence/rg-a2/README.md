# RG-a2 — record bank lines on a closed trust account inside its final-reconciliation window (evidence)

Founder ruling 2026-12-05, "Allow, next PR" (`tasks/handover-2026-12-05b-attorney-pack-batch.md` §1b), after #1947 (RG-a).
Branch `fix/rg-a2-closed-account-bank-lines`; code head `da900a8e7`. Backend only; the frontend is unchanged.

## Files

| File | What it is |
|---|---|
| `01-red.txt` | Red: the new/changed backend tests on main code (5 failures; the main story's record-from-line returns 400 "Trust account is closed") |
| `02-green-targeted.txt` | Green, targeted: trustaccounting + every package importing a changed class — 3388 tests / 0 failures / 29 skipped |
| `verify-backend-excerpt.txt` | Full `bash scripts/verify.sh` on the code head: start/end UTC, `<testcase>` count from the surefire XML (8871 / 0 / 0 / 55), BUILD SUCCESS |
| `obs/obs.mjs` | Browser OBS script (Playwright library, resolved from `frontend/`), built on `rg-a/obs/obs.mjs`; exits 1 on any failed check; closes its contexts in `finally` |
| `obs/obs.txt` | The OBS run's checks: 9/9 PASS (fresh stack, exit 0 — `raw/obs.time`, console `raw/obs-console.txt`) |
| `obs/statement.csv` | The Standard Bank CSV uploaded for November (deposit, payment, R12,50 service fee on 30 November) |
| `obs/01-fee-line-unmatched.png` | Closed account's final reconciliation of November: 2 lines auto-matched, the fee line Unmatched, not balanced |
| `obs/02-fee-recorded.png` | The fee recorded from its line as a bank charge ("Recorded: Bank charge"); balanced at −R 12,50; integrity warnings: Fund ledger in debit, cashbook in debit, charges to refund |
| `obs/03-fee-unmatched-reversed.png` | The recorded fee unmatched: reversed, the line back to Unmatched |
| `obs/04-balanced.png` | Recorded again: "Reconciliation is balanced" |
| `obs/05-completed-list-locked.png` | Completed: "November 2026 list locked — -R 12,50 agrees with the cashbook and the adjusted bank balance." |
| `obs/06-all-accounts-stored.png` | Trust creditors, all accounts — November 2026: firm-wide list stored ("Locked 05 Dec 2026") |
| `obs/07-transactions-still-read-only.png` | Other writes unchanged: the closed account's Transactions page is read-only, no Record button |
| `raw/e2e-summary.txt` | Every test line and the result line of each e2e run, with start / exit / end (also in `raw/e2e-*.time`) |
| `raw/e2e-progress.txt` | Stack-up and suite exit markers of the detached e2e/OBS runs, in order |
| `raw/docker-stats-after-ll2.txt` | Container resource snapshot after legal-lifecycle run 2 |
| `raw/red.*`, `raw/targeted.*`, `raw/verify.*`, `raw/targeted-pattern.txt` | Start / end / exit markers of the red, targeted and full-verify runs, the verified head, and the targeted test pattern |
| `raw/*.log` (not committed) | `*.log` is gitignored; the full logs stay in the builder worktree; their summary lines are in the files above |

## E2E (each on a fresh stack built from this worktree, `PLAYWRIGHT_BASE_URL=http://localhost:3001`)

| Suite | Result | Wall clock (UTC) |
|---|---|---|
| `test:e2e:exit-month` (portal on :3002, `PORTAL_BASE_URL=http://localhost:3002`) | 16 passed | 15:06:11 – 15:07:34 |
| `test:e2e:two-accounts` | 13 passed | 15:08:13 – 15:09:08 |
| `test:e2e:legal-lifecycle` run 1 | **not a pass**: 93 passed, then the run stalled in test 94 (`day-90-review.spec.ts:361` "Sipho's diary shows the POSTPONED motion…"); the 600 s global timeout and the 600 s teardown timeout fired; 12 did not run | 15:09:46 – 15:28:36 |
| `test:e2e:legal-lifecycle` run 2 (new fresh stack) | 105 passed (3.0 min) | 15:30:29 – 15:33:31 |

Run 1's stall is not explained: its Playwright artefacts were overwritten when run 2 started, and the test that hung
(the diary page) does not touch trust accounting. Run 2 on a fresh stack passed all 105. It is reported here; it
is not counted as a pass.

## OBS — what the browser showed, and what it could not

The e2e stack's clock is real (no clock override), so the account closes today and its closing month (December)
cannot be reconciled before its last day. The run uses November, the month before the closing month, which is inside
the window: an account opened on 1 November with R100 in and out in November, closed on 5 December with a nil Kazi
cashbook; its November statement also carries a R12,50 service fee dated 30 November that Kazi had not recorded. In
the final-reconciliation wizard the fee is recorded from its line as a (non-recoverable) bank charge, unmatched
(reversed), and recorded again; November balances at −R 12,50, completes and locks; the firm-wide November list is
stored. **Not observed in the browser:** a charge dated after the close date in the closing month — covered by
`ClosedAccountBankLinesIntegrationTest` (fixed SA clocks: close 15 March, fee 31 March, reconciled 5 April).

## What the books say after a bank charge recorded after the close

From `ClosedAccountBankLinesIntegrationTest` and the OBS:

- The reconciliation balances and completes: the bank shows −R12,50 and so does the cashbook. Integrity flags are
  **warnings only**: `FUND_LEDGER_IN_DEBIT`, `CASHBOOK_IN_DEBIT` (the rule 54.14.8 / 54.14.10 prompt) and, for a
  non-recoverable charge, `CHARGES_TO_REFUND`. The month's list locks with a −R12,50 creditor total (Fund ledger line).
- The firm-wide integrity check stays balanced (no blocking flag); the closed account keeps its −R12,50 and its three
  warnings in every later month (checked at 30 April).
- The close check is not run again on a closed account (400 "Account is already closed"); nothing re-tests the
  "cashbook must be zero" close rule.
- Once the closing month is locked, the account cannot record the business account's refund of the charge
  (`CHARGE_REFUND`) any more: a line after the closing month, or in a locked month, is refused. A refund that lands in
  the closing month (before it is locked) can be recorded.

## Fix round 1 (founder option A, carry forward), code head e79f96fd1

| File | What |
|---|---|
| `03-fixround-stop.txt` | The reproduction that stopped the first attempt (kept) |
| `03-fixround-red.txt` | Red on da900a8e7 + the new tests: 3 failures (C missing from the April scope and the R&P blocks) |
| `04-fixround-green.txt` | Targeted green: 3523 / 0 / 29 skipped, goldens unchanged |
| `verify-backend-excerpt.txt` (second section) | Full verify on e79f96fd1: 8874 / 0 / 0 / 55 skipped, 1009 files |
| `raw/fixA-e2e-summary.txt` | exit-month 16 passed (run 3), two-accounts 13 passed; runs 1–2 of exit-month failed only step 19 because the harness started the portal without `NEXT_PUBLIC_PORTAL_API_URL=http://localhost:8081` (it called :8080) — screenshots in `raw/fixA-exit-month-2-test-results/` |
| `raw/fixA-*.start/.done/.time`, `raw/fixA-e2e-progress.txt` | Start / end / exit of every run |
