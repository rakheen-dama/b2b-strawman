# 681A files, recounted against the estimate

Task file ≈ 38. Brief's recount: 8 backend main, 6 backend test, 7 (8) frontend main, 16 vitest (≈ 37). Built: **42** (`git diff --name-only origin/main`, evidence and decisions not counted).

| | Built | Of which new |
|---|---|---|
| backend main | 7 | 3 (`ClientTrustBalancesService`, `ClientAccountBalanceRow`, `MatterAccountBalanceRow`) |
| backend test (with the wire JSON) | 6 | 2 (`ClientTrustBalancesIntegrationTest` 15 cases, `MatterTrustBalanceAccountsIntegrationTest` 7) |
| frontend main | 8 | 2 (`trust-balance-rows.tsx`, `default-posting-account.ts`) |
| vitest (with two fixture files) | 21 | 6 (`trust-balance-card-accounts`, `-chooser`, `-two-clients`, `default-posting-account`, `helpers/trust-balances`, `helpers/trust-card`) |
| e2e | 0 | — |

The brief's "8 backend main" counts a "(none other)" row: the seven files are its list. Over 37 because of the vitest fixture helpers, which the seven card files share, and the split of the new card tests into three files.

Both new frontend files are kept: the card would be about 550 lines without the rows; it is 467 with them (474 after the fix round).

Not edited, checked: `TrustPostingService`, `TrustTransactionType` (`git diff origin/main --stat`: empty); `TrustLedgerQueryRepository` additions only (`git diff | grep '^-'`: none); `TrustBalanceZeroGate`, `TrustSnapshotReads`, `TrustAccountLabels`, `ClientLedgerService`, `TrustClosedMatterLockIntegrationTest`, `TrustMatterDebitGuardIntegrationTest`, `TrustBalanceZeroGateTest`, `ledger-totals-breakdown` and its test, the ten posting dialogs, `client-header-card.tsx`, `client-page-data.ts` (A-28), `client-ledger-page`, `client-ledgers-accounts`, `trust-client-ledgers`, `legal-wire-bodies` tests, `portal/**`, `qa/testplan/**`, `e2e/**`.

Fix round: one new vitest file (`trust-balance-card-retry`), so 43; `MatterTrustBalanceAccountsIntegrationTest` has 8 cases.
