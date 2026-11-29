# ADR-409: MCP trust tools: a `list_trust_accounts` tool, a stated default for an omitted account id, and `accountUsed` on every result

**Status**: Accepted

**Context**:

The MCP trust tools in `$B/mcp/tool/TrustTools.java` (`:83-237`) follow the house pattern: `enablement.effectiveState()` → `McpCapabilityGuard.gatedTool(CAP_VIEW_TRUST, …)` → `McpToolAudit.emitInvoked(…)`, gated by `VIEW_TRUST` + `MCP_ACCESS` ([ADR-304](ADR-304-mcp-tenant-isolation-capability-gating.md)). At `main` `c9cbef765` both `get_trust_balance` and `list_trust_transactions` require `trustAccountId`, and no tool lists the firm's accounts. An AI client therefore has to ask the user to paste a UUID. Two defects were found by reading the code, not by running it: `list_trust_transactions` computes `Math.max(page, 0)` on a `required = false` `Integer page` (`TrustTools.java:200`), which would throw an NPE when `page` is omitted, and the same method has no `ResourceNotFoundException` catch.

Account numbers are the firm's own data but must not leave in full (A5: `••••last4`). Phase 94 (not built) will put every MCP DTO behind `McpEgressWriter` with `@EgressField` on each component ([ADR-399](ADR-399-mcp-dto-egress-classification-single-writer.md)). Phase 95's tools have to fit whichever phase lands first.

**Options Considered**:

1. **Keep `trustAccountId` required and add a list tool only.**
   - Pros: No ambiguity about which account a result describes.
   - Cons: Every question still starts with "which account?". The AI has to make two calls or ask the user, which is the friction the requirements name.
2. **Omitted id → the default account for every tool, including a client's balance.**
   - Pros: One simple rule.
   - Cons: A client balance answered from one account is the partial-truth defect of the statements ([ADR-407](ADR-407-multi-account-client-statements.md)) repeated in AI answers: "the client holds R7 500" when they hold R149 500 across two accounts.
3. **Omitted id → a merged cross-account history for transactions.**
   - Pros: Mirrors the client firm-wide balance.
   - Cons: It needs a new paging contract across accounts (sort, page boundaries, running balances per account). Bank-side figures are per account ([ADR-406](ADR-406-firm-wide-vs-per-account-trust-surfaces.md)).
4. **A new `list_trust_accounts` tool; omitted id → client firm-wide rows for a client balance, the shared default account for account-level reads; `accountUsed` on every result (chosen).**
   - Pros: The AI can discover accounts without a pasted id. Client balances are whole. Account-level answers say exactly which account they used. Transaction history keeps its paging.
   - Cons: `get_trust_balance` has two result shapes (per account vs client firm-wide). The caller must read `accountUsed` and `clientAccountIds` to follow up on another account.

**Decision**: Kazi adds a `list_trust_accounts` tool, makes `trustAccountId` optional on `get_trust_balance` and `list_trust_transactions`, and states the account used in `accountUsed` {`id`, `name`, `maskedNumber`, `defaulted`} on every result. An omitted id gives the client's firm-wide rows and totals when `customerId` is supplied to `get_trust_balance`, and the shared default account otherwise. `list_trust_transactions` also returns `clientAccountIds` so the caller can ask again for another account.

**Rationale**:

*`list_trust_accounts`.* The tool takes `includeClosed` (optional, default **true**: an AI reasoning about history needs closed accounts, unlike a switcher). It returns every account in the §20.3.1.7 order with `id`, `name`, `type`, `section` (words), `maskedNumber` (`••••1234`, never the full number: "••••" + `TrustAccountLabels.maskedLast4(accountNumber)`, the last 4 characters of the trimmed number when it is longer than 4, else null — the one masking rule, architecture §20.3.1.7), `isPrimary`, `isDefault`, `status`, `openedDate` and `closedDate`. It is gated and audited exactly like its siblings (`VIEW_TRUST` + `MCP_ACCESS` + enablement, `McpToolContractTest` re-pinned +1).

*Defaults.* The default is `TrustAccountDefaults.defaultBankingAccount()` ([ADR-405](ADR-405-trust-account-in-view.md)): the primary ACTIVE banking account, else the first ACTIVE banking account by `opened_date`, `id`. It is the same rule the UI uses, so the AI and the dashboard open on the same account.
- `get_trust_balance` with `customerId` and no account returns the §20.3.4.1 read: one row per account (`trustAccountId`, `name`, `maskedNumber`, `balanceMinor`, `investedMinor`), summed totals and a null `trustAccountId`. It comes from the same one-snapshot service as the UI, so an AI answer's total equals the sum of its rows. Client balances are firm-wide (FD-13).
- `get_trust_balance` with neither returns the default account's position, because bank-side figures are per account.
- `list_trust_transactions` with no account pages the default account's history and adds `clientAccountIds[]`, every account the client has entries on.

When no ACTIVE banking account exists, an omitted id returns `McpError.notFound("trust account")` with "No open trust banking account". The tool descriptions say which account is used when the id is omitted. An explicit CLOSED id is served with `status: "CLOSED"`, and another tenant's id is `not_found`, because under schema-per-tenant it does not exist in the caller's schema.

*Ride-along fixes (slice 682B).* The `page` NPE is reproduced first: the slice's first commit is a red `TrustToolsPagingTest`, and the fix is `page == null ? 0 : Math.max(page, 0)`. If the test is green, the item is struck with the evidence. The missing `ResourceNotFoundException` catch is fixed in the same rewrite, because the slice's tenant-isolation test needs a clean `not_found` for another tenant's account id. Both ride along because the slice rewrites the same method body and the same test class covers it; bundling them needs the founder's OK (ride-along AU-1).

*Phase 94 ordering.* If 95 lands before 94D, the new `McpTrustAccountDto` and the extended DTOs are plain records, and 94D's annotation pass covers them (its "23 DTOs" count becomes 24+). If 94D lands first, every new or changed component carries `@EgressField`. `name`, `type`, `section`, `status` and `maskedNumber` are `EgressCategory.NONE`, because they describe the firm's own account and the number is masked at source. The client-scoped rows keep the classification and `@EgressSubject` that 94D gives `McpTrustBalanceDto`. Every success path returns `McpEgressWriter.write(dto, scope)`, `McpEgressWriterCoverageTest` gains a `list_trust_accounts` fixture, and the Tier-2 MCP scanners run in the slice.

**Consequences**:

- Positive:
  - An AI client can answer "how much does this client hold in trust?" in one call, with every account and the total, and never asks the user for a UUID.
  - Every account-level answer names its account, so a defaulted answer cannot be mistaken for a firm-wide one.
  - No full account number ever enters an MCP DTO.
  - The likely NPE is either proven and fixed or struck with evidence.
- Negative:
  - `get_trust_balance` returns two shapes. Consumers must branch on `trustAccountId` being null and read `accounts[]`.
  - Transaction history stays per account. A client's history on several accounts takes one call per id in `clientAccountIds`.
  - The `trust-reconciliation` skill doc in `../claude-for-legal-sa` is outside this repo and needs a follow-up PR there to call `list_trust_accounts` first.
  - The slice's shape depends on Phase 94's timing, and the PR must state which branch it took.
- Related: [ADR-405](ADR-405-trust-account-in-view.md) (the shared default), [ADR-406](ADR-406-firm-wide-vs-per-account-trust-surfaces.md) (per-account vs firm-wide), [ADR-407](ADR-407-multi-account-client-statements.md), [ADR-304](ADR-304-mcp-tenant-isolation-capability-gating.md), [ADR-397](ADR-397-one-egress-guard-two-route-adapters.md), [ADR-399](ADR-399-mcp-dto-egress-classification-single-writer.md); [architecture §20.3.8, §20.4.7, §20.6.6](../architecture/phase95-multiple-trust-accounts.md); slice 682B; FD-13; AU-1.
