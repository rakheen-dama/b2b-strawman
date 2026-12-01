# ADR-405: The trust account in view is a query parameter, resolved by one frontend resolver over one backend default rule

**Status**: Accepted

**Context**:

Every bank-side trust screen shows one account at a time, but at `main` `c9cbef765` nothing records which one. Each page picks for itself. There are eleven copies of `isPrimary ?? accounts[0]` (`.arch-context.md` §6), some with no type filter, so the dashboard (`$F/trust-accounting/page.tsx:178`) and Other creditors can open on an investment account. No page names the account it shows. There is no URL state, so a link, a bookmark or the back button cannot carry an account. The backend has a different rule again: `DashboardService.resolveTrustAccount` (`DashboardService.java:630-643`) takes the primary GENERAL account, else the first ACTIVE account of **any** type. So when no primary GENERAL exists, the frontend and backend can disagree about the default. The only explicit choosers are two plain pickers (reconciliation wizard, reports).

Phase 95 adds a switcher to every bank-side screen ([ADR-406](ADR-406-firm-wide-vs-per-account-trust-surfaces.md)). The account in view must be shareable as a link, survive back/forward, work in Next 16 server components (where `searchParams` is a Promise), and never let a stale tab post to an account the user can no longer see. "The frontend and backend must not disagree" has to hold by construction, not by keeping two copies of the rule in step.

**Options Considered**:

1. **Path segment: `/trust-accounting/[accountId]/…`.**
   - Pros: The account is part of the route. Every page receives it as a param.
   - Cons: Route churn across the eight bank-side pages (dashboard, transactions, client ledgers list and card, investments, other creditors, reconciliation history and wizard). The firm-wide pages (Awaiting approval, Trust creditors all accounts) do not fit under an account segment. Every deep link from other areas (client Trust tab, integrity flags, approvals rows) would need the id up front, and "the default" would have no URL of its own.
2. **Client state (React context or `localStorage`).**
   - Pros: No route or link changes. The choice persists across visits.
   - Cons: It breaks links, bookmarks and back/forward. Server components cannot read it, so the first render fetches the wrong account. Per-browser storage can come back empty and differs between tabs.
3. **Query parameter, with the default rule written once on each side (frontend and backend).**
   - Pros: URL state with a small change.
   - Cons: This is today's bug in a new form: two copies of the ordering rule that drift (the "primary of any type" frontend rule vs the "primary GENERAL" backend rule at HEAD).
4. **Query parameter `?account=<id>`, one frontend resolver, one backend default rule exposed as `isDefault` (chosen).**
   - Pros: Links, bookmarks and back/forward work, and server components resolve on first render. The frontend never re-implements the order, so the two sides cannot disagree. Firm-wide pages simply ignore the parameter.
   - Cons: Every link between trust screens must carry the parameter, which needs a helper and review discipline. An absent parameter means "the default", so the same URL can show a different account after a primary change.

**Decision**: The account in view is `?account=<id>` (`all` on Investments), and an absent parameter means the default without rewriting the URL. One frontend function, `resolveTrustAccount(accounts, searchParams, { kind })`, with kinds `banking`, `investment-funding` and `any`, replaces every `isPrimary ?? [0]` copy. It picks the default from the `isDefault` flag set by the one backend rule in `TrustAccountDefaults` (the primary ACTIVE banking account, else the first ACTIVE banking account by `opened_date`, `id`).

**Rationale**:

*One rule, one place.* `TrustAccountDefaults.defaultBankingAccount()` returns `findPrimary()`; the CHECK of [ADR-404](ADR-404-trust-primary-account-semantics.md) guarantees that is ACTIVE banking. Otherwise it returns the first row of `findActiveBankingOrdered()` (`status = 'ACTIVE' AND account_type IN ('GENERAL','SECTION_86') ORDER BY opened_date, id`). (As built in 679A, D-66: `DashboardService` reads the `isDefault` row that `listTrustAccounts` computes with this rule instead of calling it directly.) It has three callers: `DashboardService.resolveTrustAccount` (replacing the "primary GENERAL else first of any type" body), the MCP tools ([ADR-409](ADR-409-trust-mcp-default-account.md)) and `TrustAccountService.listTrustAccounts`, which stamps `isDefault` on exactly one row, or on none. The frontend resolver picks the row with `isDefault`, so the frontend and backend agree by construction. With no ACTIVE banking account the dashboard endpoints answer 404 "No trust account", and bank-side pages show "No open trust banking account".

*The resolver.* Server components read `searchParams`, fetch `GET /api/trust-accounts?includeClosed=true` once, and resolve in this order:
1. Filter by kind: `banking` and `investment-funding` keep GENERAL and SECTION_86; `any` keeps every type. `any` is used on Other creditors and Reconciliation, because each investment account is reconciled and listed on its own (ADR-379, correction C7) — FD-15 ruled yes 2026-11-29, which overturns requirements assumption A2; if FD-15 = no, those screens use `banking`.
2. `account=all` with `investment-funding` gives `scope: "all"`.
3. An id that is in the list and passes the kind filter is used. If it is CLOSED, it is shown read-only with the notice "{label} is closed. Its history is read-only." and posting actions are hidden.
4. An id that is unknown, belongs to another tenant (under schema-per-tenant the list can never contain it), or fails the kind filter falls back to the default with the notice "That trust account isn't available here. Showing {label}."
5. With no id, the row with `isDefault` is used. Under `any` with no banking default, the first ACTIVE row in list order is used. With nothing eligible the page shows the empty state.

*Writes and links.* Server actions never read the URL. Every action takes `accountId` as an argument, and posting dialogs are bound to the account they were opened with ("Into / From / On"), so a stale tab or a mid-dialog switch cannot post elsewhere. Every link between trust screens goes through `trustHref(slug, path, accountId, params?)`. SWR keys and server-fetch cache tags include the account id. Switching keeps account-independent filters and drops account-scoped ones (`paramsToDrop`). The label is always `trustAccountLabel` = `{name} · ••••{last4}` (A5). The full number is never needed on a new surface.

**Consequences**:

- Positive:
  - A link names an account and opens on it, for anyone in the firm, in a fresh tab or after back/forward.
  - The default can no longer differ between the dashboard API, the MCP tools and the pages, and an investment account is never a banking screen's default.
  - Unknown, foreign, wrong-type and closed ids each have defined, tested behaviour (§20.6.3) instead of silently showing another account.
  - A scan test (`no-primary-fallback.test.ts`) keeps the eleven fallbacks from coming back.
- Negative:
  - Every cross-screen link has to use `trustHref`. A hand-built link loses the account and falls back to the default, which is safe but surprising.
  - "No parameter = default" means a bookmark without `?account=` follows the primary when it changes. The chip always says which account is shown.
  - `isDefault` on the list and the dashboard's own default are two reads. Where each read has its own snapshot, a primary change between them shows the old default, or none, for one request; it heals on the next one. Both dashboard endpoints read on one snapshot (`REPEATABLE_READ`, 679A, D-66), because the trend could otherwise answer a false 404.
  - The reconciliation wizard's `account-select` test id goes away, so the Playwright specs move to the switcher's id in the same slice.
- Related: [ADR-404](ADR-404-trust-primary-account-semantics.md), [ADR-406](ADR-406-firm-wide-vs-per-account-trust-surfaces.md), [ADR-409](ADR-409-trust-mcp-default-account.md), [ADR-379](ADR-379-investment-accounting-on-the-books.md), [ADR-372](ADR-372-read-only-chart-series-endpoints.md) (trend endpoint on the shared default); [architecture §20.3.2, §20.3.3, §20.6.2, §20.6.3](../architecture/phase95-multiple-trust-accounts.md); slices 678A, 679A, 679B, 679C.
