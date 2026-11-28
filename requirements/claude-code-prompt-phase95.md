# Phase 95 — More Than One Trust Account: See, Post, Approve and Reconcile Every Account

> **Status: READY for `/architecture`.** Scope agreed in `/ideate` on 2026-11-28 (log: `.claude/ideas/phase95-ideation-2026-11-28.md`). This answers founder question **D-134** (`tasks/phase91-decisions.md`). One legal point (L-1, below) needs the legal advisor, and then the founder's sign-off, before the architecture freezes the monthly-list design. Building other epics does not wait for it.
>
> **Why this phase, why now.** A firm can already hold more than one s86(2) banking trust account:
> - a second GENERAL account (Settings, untick "primary");
> - a GENERAL plus a SECTION_86 account, which `TrustAccountSection.of()` treats as two banking accounts;
> - a take-on into a new account (Phase 93).
>
> The backend already works per account. The firm UI does not: every trust screen picks `isPrimary ?? accounts[0]` with no picker. Today, money on a second account:
> - is counted on the dashboard (D-133);
> - has no screen that shows its transactions, client ledgers, investments, Fund/unidentified deposits or reconciliation history;
> - has pending approvals nobody can see, so they can't be approved;
> - is dropped from the client's Statement of Account and Client Trust Statement, which print one account only.
>
> **Founder decisions (2026-11-28):**
> 1. **Yes, target firms run more than one trust account.** Build proper multi-account support with an account switcher. Blocking a second account is rejected.
> 2. **Client-facing views show all accounts with a breakdown.** The client tile, the client and matter Trust tabs, the Statement of Account and the Client Trust Statement show the total across accounts and one line or section per account. Bank-side screens switch account. (This matches LPC Rule 54: bank reconciliation is per account, client balances are firm-wide.)
> 3. **Moving a client's money from one trust account to another is out of scope** and goes to a later phase. Firms post a payment from A and a deposit into B for now.
> 4. **No change to how money is posted on the server.** Every write already takes an explicit account. This phase makes the account visible and choosable.
> 5. The D-135 court-date calls and the portal 14-day card fix ship as separate small PRs **before** this phase. They are not part of it.
>
> **Scouting note.** Code trace on 2026-11-28 against `main` `0dfcd503c`. Backend paths are relative to `backend/src/main/java/io/b2mash/b2b/b2bstrawman/verticals/legal/trustaccounting/`; frontend trust pages are under `frontend/app/(app)/org/[slug]/trust-accounting/`. **Re-read file:line at HEAD before relying on any of it.**
> - **Model.** `TrustAccount`, types `GENERAL` / `SECTION_86` / `INVESTMENT` (+ `InvestmentBasis` FIRM_DISCRETION = s86(3), CLIENT_INSTRUCTION = s86(4)). Status ACTIVE/CLOSED.
>   - The only uniqueness rule is `idx_trust_accounts_primary_general` (tenant `V1__baseline.sql:2218`): one `is_primary` GENERAL row per tenant. It ignores status, so a **closed primary still holds the slot forever**.
>   - `is_primary` defaults to true in the DB and in `createTrustAccount` (`TrustAccountService:197-200`). Leaving "Set as primary" ticked on a second GENERAL account hits the index, and there is no `DataIntegrityViolationException` handler, so **the user gets a 500**. A second primary SECTION_86 or INVESTMENT account is not blocked at all.
>   - Nothing makes account name or number unique.
> - **Account management.** `UpdateTrustAccountRequest` has no `isPrimary` and no `openedDate`. `PUT /{id}` and `POST /{id}/close` exist, but **no frontend calls them**: there is no edit, close or set-primary UI.
>   - Close (`TrustAccountService:335+`) requires the **sum** of client ledgers to be zero, no held investments and a zero cashbook. It does not require **each** client ledger to be zero, so offsetting balances (one client in debit, which is itself a breach) can sit on a closed account.
>   - Close leaves `is_primary=true`.
>   - `listTrustAccounts` (`:176-182`) returns **ACTIVE only**, so a closed account and its history vanish from every screen, including the reports picker.
> - **Backend is per account already.** Transactions, client ledgers, investments, bank statements/reconciliations, unidentified deposits, creditor accounts, interest memos, integrity and monthly lists all take `{accountId}` in the path. Child-id actions (approve/reject/reverse, withdraw, match, complete) imply the account.
>   - Firm-wide reads already exist: `/api/trust-integrity`, `/api/trust-active-clients`, matter trust balance (`TrustLedgerQueryRepository.matterBalance`), client-list trust column (`CustomerService.trustByClient`).
>   - `/api/dashboard/trust-position` and `/trust-balance-trend` take an optional `accountId` and default to primary GENERAL (`DashboardService.resolveTrustAccount:623-643`). They already return an `accounts` list meant for a selector.
>   - `TrustAccountService.getPrimaryAccount()` (`:402-408`) is dead code.
> - **Statements print one account.** `ledger/ClientTrustStatementContext.statementAccountId` (`:193-213`) picks the account holding the client's money (tie-break primary GENERAL). It is used by `StatementOfAccountContextBuilder` (`:551-580`) and the CTS context in `template/CustomerContextBuilder`. A client with money on two accounts loses one; only a `log.warn` records it. Pinned by `StatementOfAccountContextBuilderTest:1350` and `InvestmentStatementAccountSelectionIntegrationTest:48`.
> - **Frontend account choice per screen:**
>
>   | Screen | Today |
>   |---|---|
>   | Dashboard `page.tsx:178-199` | `isPrimary ?? [0]`, any type |
>   | Transactions `transactions/page.tsx:104-118` | banking only, `isPrimary ?? [0]`; Record dialogs mounted at `:257` post there |
>   | Client ledgers list `client-ledgers/page.tsx:62-70` and card `[clientId]:107-114` | `isPrimary ?? [0]`, **no type filter** (can land on an INVESTMENT account); Print Statement uses the same |
>   | Investments `investments/page.tsx:58-71` | banking primary as funding account; list shows only that account's investments |
>   | Other creditors `other-creditors:92-100` | `isPrimary ?? [0]`, no type filter |
>   | Reconciliation history `reconciliation/page.tsx:61-70` | primary only ("Open statements" already loops all accounts, `:94-107`) |
>   | Reconciliation wizard `reconciliation/new/page.tsx:761-783` | **existing picker** `data-testid="account-select"`, includes INVESTMENT accounts |
>   | Reports `reports/[reportSlug]/actions.ts:108-124` | **existing picker**, masked number |
>   | `components/trust/TrustBalanceCard.tsx:81-84` (client and matter Trust tabs) | `prop ?? primary ?? [0]`; quick Deposit/Payment/Fee Transfer are primary-bound; matter tab passes only `customers[0]` |
>   | Client hero tile `clients/[id]/hero-tiles.ts:67-75` | primary only |
>   | Home `components/dashboard/trust-position-widget.tsx:94-97` | backend primary, "Primary of N" |
>   | Settings `settings/fees/_tabs/trust-accounting.tsx` | list + Primary badge + approval settings; no edit/close/set-primary |
>
> - **Posting dialogs** (`RecordDeposit`, `RecordPayment`, `RecordTransfer`, `RecordFeeTransfer`, `RecordRefund`, `PlaceInvestment`) take an `accountId` prop and **never show the account name**. No page shows which account it is on, and there is no account in the URL.
> - **Already multi-account:** disbursement "link trust transaction" (`legal/disbursements/actions.ts:281-320`), take-on picker (`components/take-on/upload-step.tsx:142-160`), reconciliation wizard picker, reports picker, `TrustIntegrityCard` (names the account per flag), compliance AI collector, portal sync (`TrustLedgerPortalSyncService:319`, one running balance per matter across accounts).
> - **MCP:** `mcp/tool/TrustTools.java:83-190` (`get_trust_balance`, `list_trust_transactions`) require `trustAccountId`, but no tool lists accounts. The `trust-reconciliation` skill in `../claude-for-legal-sa` needs the user to paste the id.
> - **Reports** (`report/TrustReportPackSeeder.java:524-535`): client ledger statement, receipts & payments, reconciliation report, investment register and **Section 35 data pack require one account**. Trust position, client trust balances, interest & charges schedule and unidentified-deposits age are firm-wide when the account is omitted.
> - **Tests encoding one account:** e2e `trust-balanced-month.spec.ts` (D-1 "every posting screen binds to the primary", `:10, :306, :778-837`), `take-on.spec.ts:20-24, :379-440`, `day-60-investments.spec.ts:168-173`, `helpers/seed.ts:21`, `helpers/legal-lifecycle.ts:294`, `compose/seed/lib/trust.sh`. Frontend unit tests for every trust page mock one primary. Backend: `TrustAccountingSchemaTest:152` pins the index; `TrustPositionIntegrationTest` / `TrustBalanceTrendIntegrationTest` pin default-to-primary.
> - Known gap IDs: G93-1 / FR-1 (`qa_cycle/evidence/phase93-exit/gap-report.md:58`), D-259, D-134; Phase 92 F-3 (create dialog ticks primary for every type).

---

## System Context

Kazi is a multi-tenant (schema-per-tenant) practice-management product for South African law firms (`legal-za` profile only since Phase 86). Trust accounting was built across Phases 60–93:
- Phase 92 made the books provably right: derived client ledgers, monthly lists, reconciliation, integrity checks and statements.
- Phase 93 added client trust take-on into an account with a cutover date.

Trust money is posted through dual-approval flows (payments, refunds, fee transfers), s86(3)/s86(4) investments, Fund interest and unidentified deposits. The client portal shows a client's trust activity per matter.

The data model and APIs are per account. The firm screens assume one.

## Objective

A firm with two or more trust accounts can:
1. **Work in any account.** Every bank-side trust screen has one consistent account switcher, the account is in the URL, and the page always says which account is in view.
2. **Post to the right account knowingly.** Every posting dialog names the target account, and the client and matter Trust tabs let the user choose it.
3. **Approve everything.** Pending approvals across all accounts are visible and actionable.
4. **Manage its accounts.** Edit, set primary, close (with a strict guard) and see closed accounts read-only, and never hit a 500.
5. **Give clients the whole truth.** Client tile, Trust tabs, Statement of Account and Client Trust Statement show every account the client has money in, with a total.
6. **Report and audit firm-wide** where the rules are firm-wide (L-1), and per account where they are per account.

## Legal basis

From a Perplexity search on 2026-11-28; the legal advisor still has to confirm L-1:
- **Rule 54.16.1** refers to the firm's trust banking account "or accounts" and requires the firm to notify the Council of the bank or banks. More than one s86(2) account is permitted.
- **Bank reconciliation is per account.** Each trust bank account is reconciled to its own bank statement and cashbook (Rule 54.10 monthly write-up; IRBA RA guide on LP trust accounts).
- **Client balances are per client, firm-wide.** Rule 54.15.1 requires a monthly list of trust creditors, totalled and compared with the firm's trust funds. The comparison is against the **aggregate** trust position (banking accounts + investments + other trust assets). Rule 54.15.2 requires each listed balance to be traceable to its ledger account.
- **The annual audit (Rules 54.20, 54.24.1) is firm-level** and covers all trust accounts and their reconciliations.

**Open legal point (L-1), to settle before the architecture freezes E6.** Kazi writes one `trust_monthly_lists` row per **account** per period (`uq_trust_monthly_list_account_period`, V25), locked by that account's reconciliation. Does Rule 54.15.1 need **one firm-wide list of trust creditors per month**, compared with the aggregate, as well as the per-account reconciliations? Or are per-account lists acceptable when each is compared with its own account?
- **Design so either answer works:** keep the per-account lists, and add a firm-wide monthly view or report derived from them (E6). It becomes a formal artefact only if L-1 says so.
- **Route:** Fable legal advisor + Perplexity, then founder sign-off (memory: legal decisions). A practising attorney confirms before release to a real firm (**RG-1**).

## Assumptions register (design so a different answer changes config or copy, not the data model)

- **A1.** "Primary" stays: exactly one ACTIVE primary banking account (GENERAL or SECTION_86) per firm. It is the default account in view, not a posting rule. The architecture decides whether SECTION_86 can be primary (today the index covers GENERAL only).
- **A2.** INVESTMENT accounts are never "in view" on bank-side switchers (Transactions, Other creditors, Reconciliation). They appear on Investments and Reports, as today.
- **A3.** Closed accounts are read-only and reachable through a "Show closed accounts" option in the switcher and in Settings. They are never offered for posting.
- **A4.** The portal keeps showing one merged trust history per matter. Labelling accounts in the portal is out of scope.
- **A5.** Account display identity is `name · ••••1234` (last four digits of the account number), the reports picker's existing masking.

## Constraints

- **No change to posting semantics** or to the ledger/cashbook SQL. Every write already takes an explicit account id. Any new backend code is reads, account management and statement context.
- **One switcher component, one resolution rule.** Replace the scattered `isPrimary ?? [0]` copies with one frontend helper and one backend default rule (primary ACTIVE banking, else first ACTIVE banking by `opened_date`, `id`). The frontend and backend must not disagree (today they can).
- **The account lives in the URL** (`?account=<id>`), so links, bookmarks, back/forward and server components all agree. An invalid or closed id for a posting screen falls back to the default with a visible notice, never a crash.
- **Every screen in view names the account** (header chip, A5).
- **Tenant isolation:** an account id from another tenant is a 404, never data. Integration tests prove it on every new or changed endpoint.
- **Money is BigDecimal, ZAR, SA calendar** (existing conventions). Statements keep the Phase 92 as-at-date rules (D-1, D-2 in Phase 92 652D).
- **Migrations:** next free tenant number at build (V38 is the last on disk). Docs are a guide.
- **Quality gates:** root `CLAUDE.md`. Full `./mvnw verify` clean; frontend `pnpm lint && pnpm build && pnpm test` (+ prettier and typecheck); portal too if touched; legal Playwright suites for any UI PR.

## Epic specifications

### E1 — Account management: edit, set primary, close, closed accounts, no 500

- **Backend**
  - `UpdateTrustAccountRequest` gains `name`, bank details (as today) and `openedDate`. `openedDate` may move only earlier than or equal to the first posting and any take-on cutover (Phase 93 `ACCOUNT_OPENED_AFTER_CUTOVER`).
  - New **set primary** action (`POST /api/trust-accounts/{id}/make-primary`): ACTIVE banking accounts only. It clears the old primary in the same transaction. Audit `trust_account.primary_changed` (old → new).
  - **Partial unique index rebuilt:** one primary per tenant among **ACTIVE banking** accounts (A1). Closing an account clears `is_primary`. If the closed account was primary, either promote the only remaining ACTIVE banking account automatically or require the user to pick a new primary first (ADR decides; recommend: require the pick when 2+ remain, auto-promote when exactly 1 remains).
  - **Migration:** clear `is_primary` on CLOSED rows; ensure at most one ACTIVE primary banking row (data check only, no tenants in production).
  - **Create:** `isPrimary` defaults to **false** when an ACTIVE primary banking account exists, and true for the firm's first banking account. INVESTMENT accounts can never be primary. A duplicate-primary request returns a **409 ProblemDetail**, not a 500 (handle the constraint or check first).
  - **Close guard tightened:** **every** client ledger on the account must be zero (not just the sum), plus the existing investment and cashbook guards. The refusal names the clients still holding a balance (first N + count).
  - **List:** `GET /api/trust-accounts?includeClosed=true` returns closed accounts too (default unchanged). Closed accounts' read endpoints keep working. Writes to a closed account are refused, as today.
- **Frontend (Settings, Fees & Trust, Trust accounting tab)**
  - Per-account **Edit**, **Make primary** and **Close** actions. Close opens a confirm dialog that shows the guard result before submit.
  - The create dialog's "Set as primary" is unticked by default when a primary exists (fixes Phase 92 F-3) and hidden for INVESTMENT.
  - A "Show closed accounts" toggle lists closed accounts read-only, with closed date.
- **Tests:** index and close-guard integration tests (offsetting balances refused); make-primary race (two concurrent requests → one wins, one 409); create-dialog default; tenant isolation.

### E2 — The shared account switcher on bank-side screens

- **One component** (`TrustAccountSwitcher`) plus one resolution helper (`resolveTrustAccount(accounts, searchParams, { kind })`), where `kind` is `banking` | `investment-funding` | `any`. It replaces the reconciliation wizard's plain `<select>` and every `isPrimary ?? [0]` copy.
- **Shows** `name · ••••1234`, type badge (General / Section 86), Primary badge, and a "Closed" badge in read-only mode. Hidden when the firm has exactly one eligible account; the header chip still shows the name.
- **Screens:** Dashboard (tiles, recent transactions, trend: pass `accountId` to the existing dashboard endpoints), Transactions, Client ledgers list and card (and Print Statement for the per-account ledger card), Investments (funding account filter, plus "All accounts" for the investment list), Other creditors (Fund ledger, unidentified deposits, interest memos, monthly-list markers), Reconciliation history and wizard.
- **Firm-wide bits stay firm-wide and say so:** the integrity card, Active Clients and "Open statements".
- **Home widget:** "Primary of N" becomes a switcher or a list of accounts (ADR picks the lighter one), driven by the same helper.
- **Deep links:** every link between trust screens carries `?account=` (ledger list → card, transaction → ledger, reconciliation → list, dashboard tiles → pages, integrity flags → the flagged account's page).
- **Tests:** unit tests per page for two accounts (switch, URL, fallback notice for a closed or foreign id); remove the "mocks one primary" assumption from existing tests rather than adding parallel ones.

### E3 — Posting and approving: name the account, choose it, approve across accounts

- **Every posting dialog** (Deposit, Payment, Transfer, Fee Transfer, Refund, Place Investment, Record-from-statement) shows **"Into / From: <account>"** in its header. A dialog opened from a page uses the page's account in view, read-only.
- **Client and matter Trust tabs** (`TrustBalanceCard`):
  - the headline is the firm-wide balance (E4);
  - quick actions (Deposit / Payment / Fee Transfer) ask for the account when the firm has 2+ eligible accounts, defaulting to the account holding the client's or matter's money, else the primary;
  - the matter tab handles every client on the matter, not just `customers[0]`.
- **Fee transfer from a fee note:** the account is chosen and named (default as above).
- **Pending approvals across all accounts:**
  - new firm-wide read `GET /api/trust-pending-approvals` (VIEW_TRUST + module guard): every AWAITING_APPROVAL transaction with its account;
  - the dashboard approvals panel and the Transactions "Pending" filter show the account column and let an approver act on any account (approve/reject are already keyed by transaction id);
  - approval rules stay per account (existing settings).
- **Tests:** a payment raised on account B appears in the firm-wide approvals list and approves from the UI; a dialog opened on B posts to B (integration + e2e).

### E4 — Client views and statements across all accounts

- **Backend**
  - A per-client, per-account balance read: `GET /api/customers/{id}/trust-balances` returns every account where the client has a non-zero general or s86(4)-invested balance, or any activity in the period, with the firm-wide total. Reuse the D-126 SQL fragments (`TrustLedgerQueryRepository`) and the same as-at rules.
  - **Statement of Account and Client Trust Statement:** replace the single `statementAccountId` with **one section per account** the client has money on or activity with in the period, plus a firm-wide total. The data is in the document context (Tiptap templates; memory: Tiptap, not Thymeleaf), and the shipped templates are updated to loop over accounts.
    - A client with one account renders exactly as today (golden test).
    - The Phase 92 D-1/D-2 rules decide which accounts appear; the tie-break disappears.
    - Update the two pinned tests rather than delete them.
- **Frontend**
  - Client hero "Trust balance" tile: firm-wide total, with "across N accounts" and a per-account breakdown on hover or expand.
  - Client and matter Trust tabs: total + one row per account with a link to that account's ledger card (`?account=`).
- **Tests:** a client with money in A and B gets both on the SoA and CTS, totals agree with the ledgers, and output is unchanged for a single-account client; the s86(4) invested balance is included per account.

### E5 — Reports and AI tools

- **Reports:**
  - Per-account reports keep their picker, using the shared switcher's label (A5) and offering closed accounts.
  - Add an **"All banking accounts"** option to reports that can be firm-wide, where it makes sense (receipts & payments, reconciliation summary). The architecture decides per report.
  - **Section 35 data pack:** add a firm-level pack with one section per account plus the firm-wide trust-creditor comparison (input to L-1).
- **MCP:**
  - new `list_trust_accounts` tool (id, name, type, masked number, primary, status), gated and audited like the other trust tools;
  - `get_trust_balance` and `list_trust_transactions` accept an omitted `trustAccountId` by defaulting with the shared rule, and say so in the result;
  - update the `trust-reconciliation` skill doc in `../claude-for-legal-sa` (follow-up PR there).
- **Tests:** MCP tool tests (tenant isolation, closed account included and flagged); report params.

### E6 — Monthly trust-creditor position across accounts (shaped by L-1)

- **Always:** a firm-wide monthly view, "Trust creditors, all accounts" for a period end. It lists the sum of the per-account monthly lists per client, compared with the aggregate trust funds (banking cashbooks + investments + Fund/unidentified money as Phase 92 defines). It says which accounts are reconciled and locked for the period, and is read-only, derived from existing rows.
- **If L-1 says one firm-wide list is required:** the architecture adds the artefact (persisted firm-level list, locked when every account's reconciliation for the period is complete). Without that ruling, build the view only.
- **Tests:** the totals tie to the per-account lists, and an unreconciled account is flagged.

### E7 — QA capstone (observed end-to-end)

- **Seed** a firm with two GENERAL accounts (or GENERAL + SECTION_86). Update `compose/seed/lib/trust.sh` and `helpers/seed.ts` so the default seed stays single-account and a new two-account fixture exists.
- **New e2e spec, "balanced month, two accounts"**, driven in the browser (no SQL, no REST shortcuts except Mailpit):
  - deposit on A and on B for the same client;
  - payment on B approved via the firm-wide approvals list;
  - fee transfer from a fee note into the chosen account;
  - an s86(4) placement funded from B;
  - unidentified deposit on B;
  - reconcile A and B separately;
  - the firm-wide monthly view ties;
  - the client's SoA and CTS show both accounts and the total;
  - make B primary, then close A (refused while a client holds money there, accepted once zero), and A stays visible read-only.
- **Rewrite** `trust-balanced-month.spec.ts` D-1 ("every posting screen binds to the primary") to the new rule, and remove the take-on B-1 workaround.
- **Legal Playwright suites green** (lifecycle, depth-ii, exit-month, portal e2e). OBS evidence per epic. Gap report in the house format.

---

## Out of Scope

- **Moving a client's money from one trust account to another** (new transaction type + reconciliation effects). Later phase (founder decision 3).
- **Labelling accounts in the client portal** (A4).
- **Any change to posting, approval or ledger rules**, beyond the stricter close guard and primary rules in E1.
- **Branch/office modelling** (accounts per office, office-level permissions).
- **Bank feeds or statement import changes.**
- **Moving existing data between accounts** or repairing historical statements.
- **D-135 court-date items and the portal 14-day card**, which ship as separate PRs before this phase.

## ADR topics for `/architecture` (next free number at build; last on disk ADR-403, from Phase 94)

1. **Primary account semantics.** Which types can be primary; the partial unique index over ACTIVE banking; behaviour on close of the primary; make-primary concurrency; create defaults and the 409 contract.
2. **Account in view.** URL param vs path segment; the single frontend resolver and the matching backend default rule; fallback for closed, foreign or ineligible ids; how server components and actions read it; closed accounts read-only.
3. **Firm-wide vs per-account surfaces.** The rule for which screens switch (bank-side) and which aggregate (client-side, approvals, integrity), as a table the frontend follows; the firm-wide approvals read model.
4. **Multi-account client statements.** The statement context shape (sections per account + total), account inclusion rules (as-at date, activity in period, s86(4)), template changes, backwards-compatible rendering for single-account clients.
5. **Monthly trust-creditor position across accounts** (after L-1). Derived view vs persisted firm-level list; locking rules; the firm-level Section 35 pack.
6. **MCP defaults.** `list_trust_accounts`, default-account behaviour for omitted ids, and how the result states which account was used.

## Style and boundaries

- Follow `backend/CLAUDE.md` and `frontend/CLAUDE.md`. Backend changes stay in `verticals/legal/trustaccounting/` (+ `dashboard/`, `report/`, `mcp/tool/`, template context builders). The frontend switcher lives in `components/trust/`.
- **Hard boundaries to verify at review:**
  - no `isPrimary ?? [0]` (or `accounts[0]`) left in frontend trust code; one resolver;
  - every posting dialog names its account;
  - no posting SQL changed;
  - closed accounts never offered for posting;
  - one primary among ACTIVE banking accounts, enforced in the DB;
  - no 500 on duplicate primary;
  - single-account statements unchanged (golden);
  - tenant-isolation tests present;
  - full `./mvnw verify` clean.
- **Estimated shape:** 7 epics, about 10–13 slices. Slice by verify cost (BE+FE together per gap; memory). E2 (the switcher across ~8 screens) and E4 (statements) are the largest. Build E1 first, because the primary rules and the closed-account list feed the switcher.

## Next step

1. Put L-1 to the Fable legal advisor + Perplexity and get the founder's sign-off (it shapes E6 only).
2. `/architecture requirements/claude-code-prompt-phase95.md`, then `/breakdown 95`.
3. Before the phase starts, ship the separate small PRs: D-135(a) Edit Outcome + Reopen on the Diary; D-135(b) block court-date writes on a closed matter; D-135(c) restore the postpone reason on reopen; the portal home card's 14-day count (`home/page.tsx:145` sends `within=14d`, which the controller ignores), plus a future HEARD hearing counted as upcoming.
