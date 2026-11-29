# ADR-407: Client statements print every account the client holds money on or used, through a flattened context over existing template nodes

**Status**: Accepted

**Context**:

The Statement of Account (SoA, `StatementOfAccountContextBuilder.readTrustBlock`, `:552-640`, with the `statementAccountId` call and `log.warn` at `:568-587`) and the Client Trust Statement (CTS, `ClientTrustStatementContext.buildFor` → `trustBlock`, `:92-144`) print one trust account. That account is chosen by `ClientTrustStatementContext.statementAccountId` (`$T/ledger/ClientTrustStatementContext.java:193-214`), which implements Phase 92 652D D-1/D-2: with one candidate, use it; otherwise prefer the accounts where the client holds money (general + s86(4) invested, D-2); then tie-break to the primary GENERAL (`findByAccountTypeAndPrimaryTrue`), else the first. A `log.warn` is all that records the loss. A client with money on two accounts is therefore shown part of it: a partial-truth document.

The renderer limits how the fix can be built. `TiptapRenderer` has `loopTable`, which renders flat table rows from a list, and `conditionalBlock`, but no node that repeats a block of content (headings, nested tables, totals) per account (correction C6). A false `conditionalBlock` emits zero bytes, and a true one emits only its children (`TiptapRenderer.java:216-228`). Shipped templates are pack content: a body change needs a legal-za pack bump with reconcile entries ([ADR-356](ADR-356-pack-content-reconciliation.md)), and tenant-edited templates are left alone ([ADR-123](ADR-123-template-clause-association-source-of-truth.md)).

**Options Considered**:

1. **Keep one account and add a footnote ("This client also holds money on other accounts").**
   - Pros: No context or template change.
   - Cons: The document is still partial truth. It is today's defect with a disclaimer, and the client still cannot see the figure.
2. **Fixed N account slots in the context and templates (`trust.account_1.*` … `trust.account_N.*`).**
   - Pros: Works with plain variables. No new node.
   - Cons: An arbitrary cap. Empty slots must be hidden one by one. It breaks at N+1 accounts, and the movements still cannot be merged.
3. **A new repeating-section renderer node.**
   - Pros: The most natural template ("for each account: heading, table, totals").
   - Cons: Five files across both layers: `TiptapRenderer`, `TemplateVariableAnalyzer`, the frontend `client-renderer.ts`, `DocumentEditor` and a new editor extension. Golden risk for every template, not just these two. A new node every tenant's editor has to understand.
4. **A shared inclusion rule plus a flattened context over existing `loopTable` and `conditionalBlock` (chosen).**
   - Pros: No renderer or editor change. The document for a client with one included account is byte-identical to today. Multi-account output is one summary table and merged movement tables with an Account column (FD-10).
   - Cons: The shipped templates carry both layouts behind conditionals. A tenant-edited template does not gain the summary table.

**Decision**: An account is printed when, as at the statement date, the client's general or s86(4) invested balance on it is non-zero, or the client has a posted entry on it in the period (the CTS period is all history — recommended, FD-16 ruled (a) 2026-11-29). When nothing qualifies among several accounts, the most recently used one is printed and the primary tie-break is deleted. The context keeps today's keys for one account. For two or more it adds `trust.multi_account`, `trust.accounts[]` summary rows and merged movement rows carrying `accountLabel`, and puts firm-wide totals in the legacy keys. The shipped templates select the layout with `conditionalBlock` on `trust.multi_account`.

**Rationale**:

*One inclusion rule.* This is D-1/D-2 generalised: D-2's "holds money = general + s86(4) invested" is kept, and D-1's "print the one account holding money, tie-break primary" becomes "print every account that qualifies". The rule lives in `ClientTrustBalancesService` (§20.3.4.1) and is shared with the client Trust tab, so the tab and the statement always list the same accounts. The new helper `ClientTrustStatementContext.statementAccounts(clientId, periodStart, asAt, balances)` keeps rows with `totalHeld ≠ 0` or `activityCount > 0`. If none qualify, it returns the account with the latest `lastTransactionDate` (then id), never the primary. The SoA uses its `periodStart`/`periodEnd`. The CTS runs as at today with history from `LocalDate.EPOCH`, so "activity in the period" means "any posted entry ever". That CTS rule is pending **FD-16**: (a) every account the client ever used, recommended because a CTS is a full history and leaving an account out hides its movements, subject to the RG-2 attorney check; or (b) accounts holding money at the as-at date plus accounts with activity in the statement period. The SoA keeps its period rule either way. The inclusion read, every included account's ledger statement and invested block run in one `TrustSnapshotReads` snapshot (REQUIRES_NEW, REPEATABLE READ, read-only; FU-3), and totals are summed from the sections, so a document's total always equals its parts.

*The context.* With one account included, the `trust` block is built exactly as today, with the same keys and values, so every client with one *included* account renders exactly as today. That is not the same as "every client holding money on one account": under the CTS all-history rule, a client who holds money on A but used B years ago (now zero) has two included accounts and gets a second section — the layout changes for that client by design (FD-16). With two or more, every legacy key carries a firm-wide value: `trust.opening_balance`/`closing_balance` are sums, `trust.account_name` (CTS) is "{N} trust accounts", `trust.invested.*` are sums, and `summary.trust_balance_held` (SoA) is firm-wide. Movement rows (`trust.lines[]`, `trust.deposits[]`, `trust.payments[]`) cover every included account, ordered by account then date, each with `accountLabel`; the CTS `runningBalance` is per account. The new keys are `trust.multi_account = "yes"`, `trust.account_count`, `trust.accounts[]` (`account_label` from `TrustAccountLabels.label(account)`: "{name} · ••••{last4}", the name alone when the trimmed account number has 4 or fewer characters — the one masking rule, architecture §20.3.1.7; `opening_balance`, `closing_balance`, `invested_balance`, `total_held`) and `trust.total_held`. `VariableMetadataRegistry` and the SoA `FORMAT_HINTS` gain them.

*The templates.* The shipped `statement-of-account.json` and `client-trust-statement.json` wrap their existing trust content in `conditionalBlock {fieldKey: "trust.multi_account", operator: "isEmpty"}`. A sibling `isNotEmpty` block holds the "Trust accounts" heading, a `loopTable` over `trust.accounts` (Account · Opening balance · General balance · Invested (section 86(4)) · Total held in trust), the line "Total held in trust, all accounts: {amount}", and the movement tables with an Account first column. Because a false block emits zero bytes, output for a client with one included account is byte-identical. `SingleAccountStatementGoldenTest` proves it for such a client against a snapshot captured from `main` in slice 681B's first commit. The body change bumps the legal-za pack (v16 → v17, or v18 if Phase 94's v17 lands first) with ADR-356 reconcile entries.

**Consequences**:

- Positive:
  - A client with money on two accounts sees both, a per-account summary and one firm-wide total (FD-2: "Total held in trust" = general + s86(4) invested, ADR-379 L7).
  - Documents for a client with one included account do not change by a byte, which is proven by a golden test, not asserted.
  - No renderer, analyzer or editor change, so other templates carry no risk.
  - `statementAccountId`, `heldOn`, the primary-GENERAL tie-break and the `log.warn` are deleted; nobody loses anything.
- Negative:
  - A tenant-edited SoA/CTS is not reconciled. For a multi-account client it prints the legacy keys with firm-wide totals and every account's lines, but no per-account summary table, until the firm adopts the new body.
  - Two layouts live in each shipped template, so a future edit to the trust section has to touch both branches.
  - The pack bump re-pins the template reconcile tests (`TemplatePackSeederReconcileTest`, `LegalZaTemplateReconcileIntegrationTest`, …). The Mockito unit tests in `StatementOfAccountContextBuilderTest` that pin the tie-break (`:1256`, `:1296`, `:1333`, `:1380`, `:1421`, `:1464`, plus the `never()` verify on `findByAccountTypeAndPrimaryTrue` at `:757`) and the integration test `InvestmentStatementAccountSelectionIntegrationTest` change from "must pick the primary GENERAL" to "prints every qualifying account".
  - Under the recommended CTS rule (FD-16 (a)), a client with an old zero-balance account gets a second section on the CTS, so not every client who holds money on one account keeps today's layout.
  - Layout wording and the CTS inclusion rule are drafts until a practising attorney confirms them (RG-2).
- Related: [ADR-406](ADR-406-firm-wide-vs-per-account-trust-surfaces.md) (statements are a firm-wide surface), [ADR-379](ADR-379-investment-accounting-on-the-books.md) (L7, invested money is a trust creditor balance), [ADR-378](ADR-378-ledger-balances-derived-from-posting-effects.md), [ADR-356](ADR-356-pack-content-reconciliation.md), [ADR-123](ADR-123-template-clause-association-source-of-truth.md), [ADR-404](ADR-404-trust-primary-account-semantics.md) (the primary no longer decides what prints); [architecture §20.3.4.1, §20.3.6, §20.5.4](../architecture/phase95-multiple-trust-accounts.md); slices 681A, 681B; FD-2, FD-10, FD-16.
