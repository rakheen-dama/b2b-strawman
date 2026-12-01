# ADR-406: Bank-side trust surfaces switch account; client, approval, integrity and firm-books surfaces aggregate and name the account per row

**Status**: Accepted

**Context**:

With more than one trust account, every trust surface needs a scope: either one account at a time behind a switcher ([ADR-405](ADR-405-trust-account-in-view.md)), or firm-wide with the account shown on each row. At `main` `c9cbef765` every surface is implicitly scoped to the primary, and that hides real things:

- **Approvals.** Pending approvals are per account only (`GET /api/trust-accounts/{id}/pending-approvals`), and the dashboard shows one account's count. A payment raised on a second account cannot be seen anywhere it can be approved. There is no approvals panel at all, only a per-account count StatCard (`$F/trust-accounting/page.tsx:296-303`) and an alert (correction C4).
- **Client balances.** The client hero tile shows the primary account's general balance only.
- **Statements.** The SoA and the CTS print one account ([ADR-407](ADR-407-multi-account-client-statements.md)).

The law points both ways. Bank reconciliation, the cashbook and the per-account monthly list are kept per account (LPC Rule 54.10). The trust-creditor comparison is per client and firm-wide (Rule 54.15), and the audit is firm-level (Rules 54.20, 54.24.1). Posting money needs exactly one target account.

**Options Considered**:

1. **Everything per account (today, plus a switcher).**
   - Pros: One mental model. Every screen behaves the same way.
   - Cons: Approvals raised on another account stay invisible unless someone switches to it. A client's balance and statements stay partial, which is the defect this phase exists to fix. Firm-level checks (integrity, Rule 54.15) are split into pieces nobody adds up.
2. **Everything firm-wide, with an account filter.**
   - Pros: One list per concept. Nothing is hidden by default.
   - Cons: Reconciliation, the cashbook and the monthly list are legally per account (Rule 54.10), so a merged view is a figure no bank statement matches. A posting action on a merged list is ambiguous about its target. A firm-wide transactions list would need a new paging contract across accounts.
3. **Split by what the surface is about, with a home-widget switcher or a per-account list.**
   - Pros: Same split as the chosen option, plus every account's position on the home page.
   - Cons: A switcher puts account state on the home route beside unrelated widgets. A list costs one position read per account on every home load.
4. **Split by what the surface is about; home widget on the default account (chosen).**
   - Pros: Bank-side figures match one bank statement. Client and approval views show the whole truth with the account named. The home page stays one read. One table tells the frontend which is which.
   - Cons: Two interaction models side by side (switch vs aggregate). Needs a new firm-wide approvals read and page.

**Decision**: Bank-side surfaces are per account with a switcher: dashboard tiles, transactions, client ledgers, investments, other creditors and reconciliation (Rule 54.10). Surfaces about a client, an approval, integrity or the firm's books are firm-wide with the account named on every row: client hero tile, client and matter Trust tabs, SoA/CTS, approvals, integrity card and the E6 view (Rule 54.15). A new `GET /api/trust-pending-approvals` serves the approvals page and panel, and the home widget stays on the default account.

**Rationale**:

*The rule.* A surface about the bank is per account; a surface about a client, an approval or the firm's books as a whole is firm-wide and names the account on every row. §20.6.1 is the table the frontend follows. It gives every surface its scope, its switcher `kind` and how the account is shown (chip, Account column, row label, `accountUsed`). Transactions stays per account and, when filtered to "Awaiting approval", links to the firm-wide page ("{n} more awaiting approval on other accounts · View all"). The integrity card is already firm-wide and gains `?account=` deep links. Reports keep a picker and gain firm-wide options only where meaningful (FD-7, §20.3.10).

*Firm-wide approvals (slice 680A).* `GET /api/trust-pending-approvals` (`VIEW_TRUST` + module guard; paged, default 20, max 100) runs content and count in one `@Transactional(readOnly = true, isolation = REPEATABLE_READ)` snapshot, so the page can never show "3 of 2". It reads a page of `trust_transactions` on `status = 'AWAITING_APPROVAL'`, then the accounts and names in one batch each (as built, 680A, D-101: no join), and is served by the existing partial index `idx_trust_txn_status` (`V1__baseline.sql:2229`), so no new index is needed. Each row carries its account (masked number), `approvalMode` (`SINGLE` | `DUAL`, computed with the account's own threshold exactly as `approveTransaction` does, `TrustTransactionService.java:948-951`) and `firstApprovedBy`. That lets the UI say "Needs a second approval" and disable the button for the member who may not approve. Approve and reject stay `POST /api/trust-transactions/{id}/approve|reject`, keyed by transaction id, `APPROVE_TRUST_PAYMENT`, `@IdempotentTrustWrite`, with the row lock and status check unchanged. Approval rules stay per account (dual approval and threshold on `trust_accounts`). Every producer of `AWAITING_APPROVAL` appears on the list: payments, refunds, fee transfers, credit contra reversals, unidentified-deposit allocate and pay-to-Fund, and investment placements. Seeing is `VIEW_TRUST`, wider than approving, as it already is per account (`TrustTransactionController.java:154`).

*Home widget (FD-8).* The widget keeps one `GET /api/dashboard/trust-position` call for the default account and adds the header chip. "Awaiting approval" becomes the firm-wide count ("Awaiting approval (all accounts)", from `GET /api/trust-pending-approvals?size=1` → `totalElements`). "Primary of N trust accounts" becomes "1 of {N} trust accounts · Open the trust dashboard to switch". Balance problems on other accounts already appear on the dashboard's firm-wide integrity card.

**Consequences**:

- Positive:
  - A payment raised on any account can be found and approved from one page (FD-9). The approve path and its rules are unchanged.
  - Every bank-side figure is one account's, matching one bank statement and one reconciliation.
  - Client-facing figures are the whole truth with a per-account breakdown, in one snapshot ([ADR-407](ADR-407-multi-account-client-statements.md), §20.3.4).
  - The home page costs no extra position reads.
- Negative:
  - Users meet two models: switch on bank-side pages, aggregate on client pages. The chip and the Account column carry the difference.
  - A `VIEW_TRUST` member sees pending items they cannot approve (already true per account). The buttons render only with `APPROVE_TRUST_PAYMENT`, and the server re-checks.
  - The home widget's position and its approvals count are two snapshots. This is harmless because the figures are never combined.
  - No firm-wide transactions list is built. A user who wants every account's journal uses the "All banking accounts" receipts & payments report.
- Related: [ADR-405](ADR-405-trust-account-in-view.md), [ADR-407](ADR-407-multi-account-client-statements.md), [ADR-408](ADR-408-firm-wide-monthly-trust-creditor-position.md), [ADR-232](ADR-232-configurable-dual-authorization.md) (per-account approval rules), [ADR-376](ADR-376-non-client-trust-creditor-ledger.md) (why Other creditors is per account), [ADR-382](ADR-382-monthly-trust-creditor-list-locking.md), [ADR-395](ADR-395-datatable-server-paged-mode.md); [architecture §20.3.5, §20.6.1, §20.6.5, §20.10 X1/X2](../architecture/phase95-multiple-trust-accounts.md); slices 679A, 679B, 680A, 681A; FD-7, FD-8, FD-9.
