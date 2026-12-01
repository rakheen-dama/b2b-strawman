# 681B files, recounted against the estimate

Brief: main 9 with the three JSON · test 10 · 13 new resource files. Built (`git diff --name-only origin/main`, evidence and decisions not counted): **35**.

| | Built | Of which new |
|---|---|---|
| backend main, Java | 8 (`ClientTrustStatementContext`, `StatementOfAccountContextBuilder`, `TrustAccountLabels`, `VariableMetadataRegistry`, `TrustSnapshotReads` Javadoc, deletions in `TrustAccountRepository`, `TrustTransactionRepository`, `ClientLedgerService`) | 0 |
| backend main, pack JSON | 3 (two bodies, `pack.json` 17) | 0 |
| backend test, Java | 11 | 2 (`SingleAccountStatementGoldenTest` 11 cases × 3 firms, `MultiAccountStatementIntegrationTest` 19) |
| test resources | 13 | 13 (11 golden snapshots, two v16 bodies) |
| frontend, portal, e2e, migration | 0 | — |

Java main is 8, not 6: the brief's nine count the JSON files and list all eight Java files in its plan.

Not edited, checked: `TrustPostingService`, `TrustTransactionType`, `TrustLedgerQueryRepository` (`git diff origin/main --stat`: empty, HB-3); wire records and `trust-contract.json`; `InvestedBlockStatementsIntegrationTest`, `ClientTrustStatementContextIntegrationTest`, `StatementTrustVisibilityIntegrationTest` (pass unedited, A-21); `ConveyancingPackInstallTest`, `OrgSettingsIntegrationTest` (false positives of the `16` grep, A-19).

`grep -rnE "statementAccountId|heldOn\b|findByAccountTypeAndPrimaryTrue|findDistinctTrustAccountIdsByCustomerId|getClientInvestedBalanceAsOfDate" backend/src`: nothing.
