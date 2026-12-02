# 683A files, recounted against the estimate

Estimate (task file): ≈ 6 main · 10 test · 10 FE = ≈ 26.
Built (`git diff --name-only origin/main`, evidence and decisions not counted): **5 main · 5 test (4 classes + 1 resource) · 16 FE (11 main + 5 test) = 26**.

| Area | Files | Of which new |
|---|---|---|
| Backend main | `TrustAccountRepository` (+ `findInScopeForMonth`), `report/ClientTrustBalancesQuery` (scope fix, `assembleFirmWide`, `FirmWideList`, `AccountPart`), `books/FirmCreditorListResponse`, `books/FirmCreditorListService`, `books/FirmCreditorListController` | 3 |
| Backend test | `report/ClientTrustBalancesScopeIntegrationTest` (red first), `books/FirmCreditorListIntegrationTest` (new); `report/Section35FirmLevelTest` (P-10 re-pin: Javadoc + one closed-account case, own firm), `TrustWireContractTest` (+5 records) | 2 |
| Test resources | `wire/trust-contract.json` (regenerated: +5 records, no enum change) | 0 |
| Frontend main | `reconciliation/all-accounts/page.tsx`, `components/trust/FirmCreditorList{StatusStrip,Comparison,Table,AfterLockTable,MonthPicker}.tsx`, `lib/trust/month-end.ts` (new); `reconciliation/actions.ts`, `reconciliation/page.tsx`, `lib/types/trust.ts`, `components/breadcrumbs.tsx` | 7 |
| Frontend test | `__tests__/trust/firm-creditor-list-page.test.tsx`, `__tests__/trust/month-end.test.ts` (new); `__tests__/trust-wire-shapes.test.ts`, `__tests__/trust/reconciliation-accounts.test.tsx`, `components/__tests__/breadcrumbs.test.tsx` | 2 |
| e2e, migration | none (M-6: E2E at 683B; no migration in 683A) | — |

T0 re-grep (`grep -rln -e ClientTrustBalancesQuery -e client-trust-balances backend/src`): **14 files** (the brief said 12; the two extra are `TrustReportsV3` / `TrustReportsV4`, test copies of the report definitions — definitions only, untouched).

Checked, unchanged (green unedited): `Section35DataPackContentIntegrationTest` (every call passes `trust_account_id`: per-account, byte-identical witness), `Section35FirmLevelTest#withAnAccount_outputUnchanged`, `ReceiptsPaymentsAllAccountsTest#withAnAccount_outputUnchanged` (goldens), `TrustReportQueryIntegrationTest` (incl. `clientTrustBalances_live_firmWide_…`: no account closed or opened after its date, did not move), `TrustReportPackSeederIntegrationTest`, ledger callers (`ClientLedgerTotalsIntegrationTest`, `InvestmentClientLedgerReadSurfacesIntegrationTest`, `DerivedLedgerBalanceIntegrationTest`, `TrustSnapshotReadsIntegrationTest`), `TrustMonthlyListIntegrationTest`.

Not touched (FROZEN / HB-3): `TrustPostingService`, `TrustTransactionType`, `TrustLedgerQueryRepository`, `transaction/**`, `TrustMonthlyListService`, `TrustReportAccounts`, migrations, `qa/testplan/**`, portal, MCP.
