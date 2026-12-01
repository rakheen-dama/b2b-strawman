# 681B found, not fixed

| # | What | Where | Severity |
|---|---|---|---|
| F-681B-1 | With several accounts the SoA prints "Trust balance held" (general money, D-166) and "Total held in trust, all accounts" (with invested money): two figures that differ, as "Trust balance held" and "Held in trust" already do with one account. RG-2 | SoA body | note, pre-existing in kind |
| F-681B-2 | An empty list is "not empty" to the renderer, so a period without movements prints empty Deposits and Payments tables; kept in the several-accounts layout | `TiptapRenderer.evaluateCondition` | LOW, pre-existing |
| F-681B-3 | The CTS header line reads "Trust Account: {firm} — Section 86(2) trust account", whatever and however many accounts follow (also for a `SECTION_86` account). RG-2 | `client-trust-statement.json` | note, pre-existing |
| F-681B-4 | `ClientLedgerService.getClientBalanceAsOfDate` has no caller in main; four assertions of `TrustTransactionServiceTest` use it | `ClientLedgerService` | LOW, dead code |
| F-681B-5 | Two accounts with the same name and last four digits cannot be told apart on a statement (D-179) | labels | note |
| F-681B-6 | F-681A-19 stays open: the class Javadoc speaks of one client document only, the two balances screens read through it too. This slice changed only the sentence it made false (A-12) | `TrustSnapshotReads` | LOW, docs in code |
| F-681B-7 | Class Javadoc of `ClientTrustStatementContextIntegrationTest` still says the block is read "on the account the client has activity on (the Statement of Account's selection)"; the file had to pass unedited (A-21) | test Javadoc | LOW, docs in code |
| F-681B-8 | F-681A-16 not touched: this slice does not edit `TrustAccountService` | `TrustAccountService.matterAccounts` | LOW, architecture |
| F-681B-9 | `ClientTrustStatementContext` holds what both documents share (inclusion rule, sections, keys, invested block) beside the CTS's own block; about 340 lines. The shared part could be a class of its own when either document is next touched | `ClientTrustStatementContext` | LOW, architecture |
| F-681B-10 | Docs to amend at close-out: §20.3.6 code block (`List<AccountBalance>`, D-173), key table (`account_count` is a number; `trust_balance_held` is general, D-166; `accountLabel` on `interest_entries`), template text (D-169, D-170), ADR-407 the same; §20.8.5 pack test list (A-19); row 681B | docs | note |
| F-681B-11 | The embedded Postgres did not start within its 10 s once ("Gave up waiting for server to start after 10000ms"), on the first golden run right after another run; nothing of this slice was involved and it did not come back in about 30 starts | `TestcontainersConfiguration` | note, environment |
