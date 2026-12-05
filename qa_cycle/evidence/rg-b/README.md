# RG-b — store the firm-wide monthly list with the late entries beside it (evidence)

Founder ruling 2026-12-05 (`tasks/handover-2026-12-05b-attorney-pack-batch.md` §2, P-1 reversed; display rule after RG-e).
Branch `fix/rg-b-store-firm-list-with-late-entries`; code head `d8e3839b8`. Backend + frontend; tenant migration `V42`.

## Files

| File | What it is |
|---|---|
| `01-red.txt` | Red: the new and flipped tests on main's production code (`8bd2f33fe`, tests only changed) — backend 10 failing (5 failures, 5 errors; V42 missing), frontend 2 failing |
| `02-green-targeted.txt` | Green, targeted on `a102462ad`: trustaccounting/** (books + report) + architecture/** + AuditEventTypeRegistryTest + WireVocabularyContractTest — 1448 tests / 0 failures / 29 skipped (145 classes); page + wire-shape vitest 107/107 |
| `verify-backend-excerpt.txt` | Full `bash scripts/verify.sh` on the code head: start/end UTC, `<testcase>` count from the surefire XML (8888 / 0 / 55), BUILD SUCCESS; and run 1's one failure (a random-id flake in an assertion kept from main, fixed in `d8e3839b8`) |
| `verify-frontend-excerpt.txt` | The frontend `&&` chain (lint 0 errors / 74 warnings, typecheck, prettier, vitest 6491 + 2 skipped, build), exit 0 |
| `obs/obs.mjs` | Browser OBS script (Playwright library, resolved from `frontend/`), built on `rg-a/obs/obs.mjs`; exits 1 on any failed check; closes its contexts in `finally` |
| `obs/obs.txt` | The OBS run's checks: 11/11 PASS (run 2, fresh stack, exit 0 — `raw/obs.time`, console `raw/obs-console.txt`) |
| `obs/statement-7711.csv`, `obs/statement-7722.csv` | The Standard Bank CSVs uploaded for last month on accounts One and Two |
| `obs/01-one-locked.png` | Account One's last month completed and locked through the wizard |
| `obs/02-all-accounts-one-locked.png` | Trust creditors, all accounts: One locked, Two not locked, nothing stored |
| `obs/03-late-deposit-locked-month-warning.png` | The late R 50 deposit into One dated last month: the locked-month warning, recorded |
| `obs/04-two-locked.png` | Account Two's last month completed and locked (the completion succeeds, HB-12) |
| `obs/05-all-accounts-stored-with-late-entry.png` | The stored list: "Locked {date}", the locked figures, "With the late entries counted", the timing sentence, the late entry marked "Stored with the list" |
| `raw/e2e-progress.txt` | Stack-up and suite exit markers of the detached e2e/OBS runs, in order |
| `raw/e2e-*.time`, `raw/obs.time` | Start / exit / end of each e2e run and of the OBS |
| `raw/e2e-summary.txt` | The result lines of each e2e run |
| `raw/obs-console.txt` | The OBS console output (run 2) |
| `raw/obs-run1.txt`, `raw/obs-run1-console.txt`, `raw/obs-run1.time` | OBS run 1 (fresh stack, exit 1, 8/11): the product showed the right figures and sentence, but the script compared "300,00" with "30000" (E2, E3) and counted Next.js's own `role="alert"` route announcer (E4). The script was fixed (expected strings; the alert check scoped to the page) and run 2 ran on a new fresh stack |

## E2E (each on a fresh stack built from this worktree, `PLAYWRIGHT_BASE_URL=http://localhost:3001`)

| Suite | Result | Wall clock (UTC) |
|---|---|---|
| `test:e2e:two-accounts` | 13 passed (54.9 s) | 21:39:09 – 21:40:05 |
| `test:e2e:exit-month` (portal on :3002 started with `NEXT_PUBLIC_PORTAL_API_URL=http://localhost:8081`; `PORTAL_BASE_URL=http://localhost:3002`) | 16 passed (1.3 min) | 21:40:46 – 21:42:04 |
| `test:e2e:legal-lifecycle` | 105 passed (3.0 min) | 21:42:43 – 21:45:46 |

The legal-lifecycle run writes screenshots into `documentation/screenshots/legal-vertical/`; they were removed, not committed.

## OBS

UI only, on a fresh stack: two new accounts opened on the 1st of last month (the seeded account opens on the stack date,
so it is not in last month's scope), a deposit on each, One reconciled and locked, a late deposit on One dated last month,
Two reconciled and locked. The all-accounts page then shows the stored list (before RG-b: "Not stored: …"), the late
entry beside it, the position with it counted (it ties) and the timing sentence. The shortfall-warning branch cannot be
produced through the product — every posting moves the money and the trust creditors alike — so it is covered by
`FirmMonthlyListLockIntegrationTest.aStoredListWhosePositionWithTheLateEntriesIsADeficit_showsTheShortfallWarning`,
`FirmMonthlyListServiceStoreTest` and the page's vitest.
