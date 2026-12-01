# 679A fan-out (task 679.1), counted at e9d1e30d5 (code as merged by 678A, 05a070919)

Shorthands: `$B` main java root, `$T` = `$B/verticals/legal/trustaccounting`, `$BT` test java root, `$TT` = `$BT/verticals/legal/trustaccounting`, `$FA` = `frontend/app/(app)/org/[slug]`, `$CT` = `frontend/components/trust`, `$FL` = `frontend/lib`, `$FX` = `frontend/__tests__`.

Commands (run from the repo root, `/usr/bin/grep -rnE … --exclude-dir={node_modules,.next,target}`):

| What | Command (pattern · where) | Count |
|---|---|---|
| Account ref, main | `TrustAccountRef\b` · `backend/src/main/java` | 7 lines, 3 files: `dashboard/dto/TrustPositionResponse` (record :37), `dto/TrustBalanceTrendResponse`, `DashboardService:32, :647-650` |
| Constructors of the ref / responses | `new (TrustPositionResponse\|TrustBalanceTrendResponse\|TrustAccountRef)\(` · `backend/src` | 3, all in `DashboardService` (:537, :611, :649); none in tests |
| `new DashboardService(` | `backend/src` | 1: `$BT/dashboard/DashboardActivityCacheTest:66` (19 arguments) — unchanged when no constructor argument is added |
| Endpoint callers, tests | `/api/dashboard/trust-(position\|balance-trend)` · `backend/src/test/java` | 17 lines, 4 files: `TrustPositionIntegrationTest`, `TrustBalanceTrendIntegrationTest`, `ClosePrimaryIntegrationTest:147`, `InvestmentClientLedgerReadSurfacesIntegrationTest:261-262` (explicit id: no edit) |
| Old 404 detail pinned | `No trust account has been configured` · `backend/src` | 1 main (`DashboardService`), 4 asserts in 3 tests: `TrustPositionIntegrationTest` (1), `TrustBalanceTrendIntegrationTest` (2), `ClosePrimaryIntegrationTest` (1; not in the task list) |
| Wire pin | `TrustAccountRef` · `wire/trust-contract.json` | 2 (element type of `accounts`, :912, :1096); the record itself is NOT pinned today |
| Ref on the frontend | `TrustAccountRef\b` · `frontend` | 3 lines, 1 file (`$FL/dashboard-types.ts:182`) |
| Frontend fixtures of the ref | `accounts: \[\{ id: "(acc-1\|ta1)"` · `$FX` | 5 lines, 4 files: `trust-dashboard.test.tsx:184, :207`, `dashboard/trust-position-widget.test.tsx:43` (+ `ta2` in the "more than one" case), `dashboard/home-matrix.test.tsx:167`, `trust/trust-balance-trend-chart.test.tsx:72` (two are typed: typecheck fails without the new fields) |
| `fetchInvestments` | `fetchInvestments\b` · `frontend/{app,components,hooks,lib,__tests__}` | 8 lines, 6 files (one call: `investments/page.tsx:82`) |
| Investments page renders in tests | `renderInvestmentsPage\(` · `$FX` | 12 lines, 2 files: `trust-investments-reports` (4 calls), `trust-investment-basis` (6 calls; task 679.7 does not name this file, it is in 679B's 679.13) |
| Dashboard page renders in tests | `renderPage\(` · `$FX/trust-dashboard.test.tsx` | 28 (1 helper: the only call of `TrustAccountingPage(...)`, :73) |
| Integrity hrefs | `integrity(SubjectHref\|FlagLink)\(` · `frontend` | 4 lines, 2 files (`$FL/trust-integrity.ts`, `$CT/TrustIntegrityCard.tsx`; the card's only page is the dashboard) |
| §20.8.4 regexes over whole files (node script, three JS regexes) | five directories | **12 files**, not ten: the ten of AC-4 plus `$CT/AddTrustAccountButton.tsx` (`accounts?.some((a) => a.isPrimary) ?? false`) and `$CT/TrustAccountsList.tsx` (`accounts.find((a) => a.isPrimary) ?? null`), both added by 678A and both legitimate. After 679A (dashboard and Investments converted): 10 |

Not edited, checked: `$FX/trust-coexistence.test.tsx` renders `TrustBalanceCard` (SWR), not the dashboard page; `$FX/dashboard/dashboard-actions.test.ts` asserts URLs only; `trust-reconciliation.test.tsx:107` mocks the investments actions for `useInterestEligibleInvestments` only; `e2e` (no `Primary of`, no `No Trust Accounts`); portal and packages: no hit.

## Characterisation on `main` (read from the code; the builder runs it, see red-679.1.txt)
- **SECTION_86 primary**: already the default on `main`. `resolveTrustAccount` finds no primary GENERAL and takes the first of `listTrustAccounts()`, which since 678A (D-3) is ordered primary first. The "ignored" behaviour of the architecture is gone by side effect; the case is a green characterisation test.
- **INVESTMENT-only firm**: still red. The first ACTIVE account of any type is the investment account (200 instead of 404).
- Frontend dashboard: `accounts.find(isPrimary) ?? accounts[0]` has the same second defect.

## Files planned
Main backend (5): `DashboardService`, `dto/TrustPositionResponse`, `investment/{TrustInvestmentController,TrustInvestmentService,TrustInvestmentRepository}` (+ Javadoc only: `DashboardController`, `dto/TrustBalanceTrendResponse`).
Backend tests (6): `TrustPositionIntegrationTest`, `TrustBalanceTrendIntegrationTest`, `ClosePrimaryIntegrationTest`, `TrustWireContractTest` + `wire/trust-contract.json`, NEW `investment/FirmInvestmentsIntegrationTest`.
Frontend new (8 + 5 tests) and modified (≈ 10 + 10 tests): see the brief's file plan.
