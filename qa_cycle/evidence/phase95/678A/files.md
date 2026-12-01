# 678A fan-out (task 678.2), re-grepped at f8e66c00c

Shorthands: `$B` main java root, `$T` = `$B/verticals/legal/trustaccounting`, `$BT` test java root, `$TT` = `$BT/verticals/legal/trustaccounting`, `$FA` = `frontend/app/(app)/org/[slug]`, `$CT` = `frontend/components/trust`, `$FL` = `frontend/lib`, `$FX` = `frontend/__tests__`.

## Numbers found
- Tenant migration latest on disk: V39 -> **V40 is free**. Global latest V7, no global migration.
- Audit registry: 102 entries (three pins: `AuditEventTypeRegistryTest:297, :419, :420`) -> 103. There is no `trust_account.*` entry today; created/updated/closed resolve through the synthesised default label.
- `.setPrimary(`: 0 callers (main and test). `getPrimaryAccount()`: 0 callers; one Javadoc mention `DashboardService:627`.
- `findByAccountTypeAndPrimaryTrue`: callers `TrustAccountService:406` (deleted with `getPrimaryAccount`), `ClientTrustStatementContext:210` (stays until 681B).
- `new TrustAccount(` in main: `TrustAccountService:210`, `LegalDemoDataSeeder:221` (SECTION_86, primary true: valid under the new CHECK).
- `new TrustAccount(` in tests: 14 files, one GENERAL primary or an INVESTMENT non-primary per tenant: no edit.
- Raw `INSERT INTO .. trust_accounts` in tests: 18 files, every one names `is_primary`; none inserts a CLOSED or INVESTMENT primary or a second primary: no edit.
- Raw `UPDATE .. trust_accounts SET status`: `$TT/investment/TrustInvestmentServiceIntegrationTest:1276` (non-primary accounts): no CHECK violation.
- `InvestmentStatementAccountSelectionIntegrationTest:231` clones a trust account row: only non-primary rows: no violation.
- `violates(`: `TrustReconciliationService:1246, :1316`, `TrustInterestMemoService:182, :228`.
- Closed-account checks: `TrustTransactionService:418, :502, :663, :742, :861, :1565`; `UnidentifiedDepositService:635` (callers :319, :379); `StatementLinePostingService:194`; `TrustInvestmentService:354, :368, :668, :897, :1064`; `TrustTakeOnPreconditions:74`. `approveTransaction` (:927-978) has none.
- `postedNow` `TrustPostingService:517`; `lockForPosting` :523; call sites :221, :288, :306, :323, :442; `recordOpening` calls `lockForPosting` directly :396.
- `listTrustAccounts()` callers: `DashboardService:528, :568`, `TrustAccountingController:35`, tests `TrustCoexistenceTest:156, :187`, `TrustAccountServiceTest:358, :404, :832`. `getTrustAccount(`: `DashboardService:633`, `TrustTools:120`.
- Schema/version pins tripped by a new migration: none. `BaselineSchemaParityTest` counts classpath files; V38/V39 walk tests pin `target(...)`.

## Main (19)
New (6): `db/migration/tenant/V40__phase95_trust_primary_active_banking.sql`, `$T/TrustPrimaryLock`, `$T/TrustAccountDefaults`, `$T/TrustAccountCloseGuard`, `$T/TrustAccountLabels`, `$B/exception/ConstraintViolations`.
Modified (13): `$T/TrustAccount`, `$T/TrustAccountRepository`, `$T/TrustAccountService`, `$T/TrustAccountingController`, `$T/transaction/TrustPostingService` (Javadoc; re-check only if red), `$T/transaction/TrustTransactionRepository`, `$T/reconciliation/TrustReconciliationService`, `$T/reconciliation/TrustReconciliationRepository`, `$T/creditor/TrustInterestMemoService`, `$T/investment/TrustInvestmentRepository`, `$B/audit/AuditEventTypeRegistry`, `$B/activity/ActivityMessageFormatter`, `$B/dashboard/DashboardService` (Javadoc).

## Tests: existing, to edit (13)
| File:line | Why |
|---|---|
| `$TT/TrustAccountingSchemaTest:152` + new cases | new CHECK / index / dropped index / default |
| `$TT/TrustAccountServiceTest:757-770` | 400 `InvalidStateException` -> 409 `ResourceConflictException` (INVESTMENTS_HELD) |
| `$TT/TrustWireContractTest` + `wire/trust-contract.json` (2 files) | `TrustAccountResponse` + new pinned records |
| `$TT/investment/TrustInvestmentServiceIntegrationTest:92, :1013, :1022, :1054, :1248-1268` | `assertCloseRefused` expects 400 "Cannot close trust account" |
| `$TT/ledger/ClientLedgerControllerTest:438-443` | expects 400 "Non-zero client trust balance of R5000.00" (NOT in AC-6) |
| `$TT/ledger/FirmActiveClientsIntegrationTest:164-169` | closes an account holding +R100 / -R100: the new guard refuses it, so `@BeforeAll` fails and the whole class goes red (NOT in AC-6) |
| `$BT/verticals/legal/statement/StatementBuilderClosedPrimaryAccountIntegrationTest:206-208` | closing now clears the flag: `isTrue()` -> `isFalse()`, reword `.as(..)` (P-9) |
| `$BT/dashboard/TrustPositionIntegrationTest:364`, `TrustBalanceTrendIntegrationTest:551` | comment only ("The closed account keeps is_primary = true") |
| `$BT/audit/AuditEventTypeRegistryTest:293-297, :419-420` | 102 -> 103 + label test |
| `$BT/activity/ActivityMessageFormatterTest:1661, :1996` | new sentence + key list row |

Checked, not broken: `TrustAccountingControllerTest:225-262` (non-primary close), `StatementLinePostingIntegrationTest:687`, `TrustPostingDateZoneIntegrationTest:387`, `TrustPositionValidationIntegrationTest:546`, `TrustAccountServiceTest:255-313, :780-803, :879`, `TrustCoexistenceTest`, `TrustPostingServiceRecord{Opening,WithPair}Test` (Mockito returns `Optional.empty()` for `findStatus`, which must mean "not refused").

## Tests: new (13)
`$TT/transaction/CloseVersusPostingRaceIntegrationTest`, `$TT/transaction/ClosedAccountPostingTitlesTest` (P-8 table, only if red), `$TT/V40DataFixIntegrationTest`, `$TT/TrustAccountPrimaryIntegrationTest`, `$TT/MakePrimaryRaceIntegrationTest`, `$TT/TrustAccountCloseGuardIntegrationTest`, `$TT/ClosePrimaryIntegrationTest`, `$TT/OpenedDateEditIntegrationTest`, `$TT/TrustAccountListIntegrationTest`, `$TT/TrustAccountDefaultsTest`, `$TT/TrustAccountLabelsTest`, `$TT/TrustAccountIsolationIntegrationTest`, `$BT/architecture/TrustPrimaryWritersScanTest`.

## Frontend (23)
New (10): `$FL/trust/account-label.ts`, `$FA/settings/fees/_tabs/trust-accounting-actions.ts`, `$CT/TrustAccountsList.tsx`, `$CT/EditTrustAccountDialog.tsx`, `$CT/CloseTrustAccountDialog.tsx`, `$CT/MakePrimaryDialog.tsx`, `$FX/trust/{edit,close}-trust-account-dialog.test.tsx`, `$FX/trust/make-primary-dialog.test.tsx`, `$FX/trust/create-trust-account-primary.test.tsx`.
Modified (13): `$FA/settings/fees/_tabs/trust-accounting.tsx`, `$FA/trust-accounting/actions.ts`, `$CT/CreateTrustAccountDialog.tsx`, `$CT/AddTrustAccountButton.tsx`, `$FL/types/trust.ts`, `$FL/schemas/trust.ts`, `$FX/trust-wire-shapes.test.ts`, `$FX/trust-tabs-settings.test.tsx` (typed fixture :290, label), `$FX/settings/fees-tabs.test.tsx` (typed fixture :116, `getByText("Main Trust")` :361), `$FX/trust-investment-basis.test.tsx`, `$FX/trust-investments-reports.test.tsx:154` (typed `TrustAccount` fixture: typecheck; NOT in the task list), `e2e/tests/legal-lifecycle/trust-balanced-month.spec.ts:428-432`, `e2e/tests/legal-lifecycle/take-on.spec.ts:422-424`.
`day-60-investments.spec.ts` (preset dialog) and `legal-depth-ii/day-05-disbursements.spec.ts`, `e2e/helpers/legal-lifecycle.ts` do not touch the checkbox: no edit.
Portal and packages: no hit.

## Corrections found while building (backend)
- `$B/demo/seed/LegalDemoDataSeeder` IS edited (20th main file): a demo reseed keeps `trust_accounts`, so a second primary SECTION_86 account violated the new index (`DemoReseedTest` red) — decision D-30, F-678A-3.
- New shared test helper `$BT/testutil/TestTrustFirm` (D-29).
- Red output of 678.3: `red-678.3.txt`.

## Corrections found while building (screens)
- `frontend/e2e/tests/legal-lifecycle/day-00-firm-setup.spec.ts:252` IS edited (14th modified frontend file): an exact-text match on the account name — decision D-36.
- `frontend/e2e/tests/legal-lifecycle/day-60-investments.spec.ts` uses the preset dialog and never touches the box: not edited (confirmed).
