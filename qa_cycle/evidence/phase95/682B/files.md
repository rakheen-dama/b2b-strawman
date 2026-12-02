# 682B files, recounted against the estimate

Estimate (task file): ≈ 5 main · 11 test · 0 FE = ≈ 16.
Built (`git diff --name-only origin/main`, evidence and docs not counted): **8 main · 9 test (8 classes + 1 resource) · 0 FE = 17**.

| Area | Files | Of which new |
|---|---|---|
| Backend main | `mcp/tool/TrustTools`, `mcp/dto/{McpTrustAccountDto, McpTrustAccountList, McpTrustTransactionPage, McpTrustBalanceDto, McpError}`, `trustaccounting/ledger/ClientLedgerService`, `trustaccounting/transaction/TrustTransactionRepository` | 3 (`McpTrustAccountDto`, `McpTrustAccountList`, `McpTrustTransactionPage`) |
| Backend test | `mcp/tool/{TrustToolsPagingTest, ListTrustAccountsToolTest, TrustToolsDefaultAccountTest}` (new); `mcp/tool/CatalogueBatch2TrustBillingTest`, `mcp/{McpToolContractTest, McpReadOnlyRegistryTest, McpCapabilityGatingTest, McpAuditEmissionTest}` | 3 |
| Test resources | `mcp/tool-contract.json` (regenerated with `-Dmcp.contract.update=true`, ADR-409) | 0 |
| Frontend, migration, pack, wire-pin | none | — |

Over the estimate by 1: `McpTrustTransactionPage` (D-208), `McpError` (D-205) and option B for `clientAccountIds` (`ClientLedgerService` + `TrustTransactionRepository`, D-206) are main files the estimate did not count; `McpTrustTransactionItem` (counted as Modify) needed no change; the test side is two under.

Not edited, checked: posting side (`TrustPostingService`, `TrustTransactionType`, `TrustLedgerQueryRepository`: empty diff; `TrustTransactionRepository` gains one read-only JPQL, no posting query touched — HB-3); `McpPage`, `McpTrustTransactionItem` (unchanged, D-208); `TrustAccountService`, `TrustAccountDefaults`, `ClientTrustBalancesService` (called, unchanged); `ActivityTools`, `AuditTools` (F-682B-1, own PR); `TrustToolsPagingTest` unchanged after its red commit.
