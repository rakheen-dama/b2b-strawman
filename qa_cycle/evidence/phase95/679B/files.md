# 679B files, recounted against the estimate

Estimate in the task file: ≈ 58 frontend files (P-14, stop line ≈ 75). Brief's recount: ≈ 67. Built: **67** (`git diff --name-only origin/main`, evidence and decisions not counted).

| | Built | Of which new |
|---|---|---|
| main (`frontend/app`, `components`, `lib`) | 36 | 2 (`DialogAccountLine`, `ReconciliationWizard` — moved out of `reconciliation/new/page.tsx`) |
| vitest | 26 | 6 (`no-primary-fallback`, `trust/dialog-account-line`, four `trust/*-accounts`) |
| e2e | 5 | 0 |

After the PR #1916 fixes: **69** (38 / 26 / 5); the fixes touch 13 main and 8 vitest files, of which `lib/trust/account-switch-event.ts` (new) and `components/trust/TrustAccountSwitcher.tsx` are new to the PR (OBS G-1).

Over 58 because the wizard split adds a file, the Withdraw line pulls in the investments table, and the carried F-679A items add four (`resolve-trust-account`, `trust-integrity`, `trust-position-widget`, `TrustAccountChip`).

| Commit | main | vitest | e2e |
|---|---|---|---|
| 1 pages, header, tables, links | 19 | 17 | 0 |
| 2 ten dialogs, contract test | 21 (5 of them touched again) | 10 (3 again) | 0 |
| 3 scan, e2e selectors, docs | 0 | 1 | 5 |

Read the wizard as a move: `git diff -C --find-copies-harder origin/main -- "frontend/app/(app)/org/[slug]/trust-accounting/reconciliation/new"`.

No `actions.ts` change: every posting and fetch action already takes the account id (or a record id) as an argument; none derives one.

## Beyond P-15's selector list
`trust-balanced-month.spec.ts:726` read the locked list's id with a regex anchored at the end of the href; the link now carries `?account=`, so it also accepts a query. Found by grepping the e2e tree for parsed hrefs; the only one.
