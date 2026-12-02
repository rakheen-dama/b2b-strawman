> Merge into ARCHITECTURE.md as **Section 20**.

# Phase 95 — More Than One Trust Account: See, Post, Approve and Reconcile Every Account

> Linked from the note lines at the top of ARCHITECTURE.md like Phases 86–94 (add a `> **Phase 95 (2026-11):**` note line after the Phase 94 line, `ARCHITECTURE.md:19`).

> Inputs: `requirements/claude-code-prompt-phase95.md` (founder decisions 1–5, legal basis, open legal point L-1, assumptions A1–A5, constraints, epics E1–E7, ADR topics 1–6), `.arch-context.md` (inventory at `main` `c9cbef765`), `architecture/phase92-trust-books-provably-right.md` (§16), `architecture/phase93-client-trust-take-on.md` (§17), `architecture/phase94-ai-egress-guard.md` (§19, not built), `tasks/phase92-decisions.md` (652D D-1/D-2), `backend/CLAUDE.md`, `frontend/CLAUDE.md`. Code verified at `main` HEAD `c9cbef765` (2026-11-29). Line numbers are HEAD and shift when a slice lands — re-grep, never trust the number. Tenancy is schema-per-tenant only (dedicated schema per tenant): no tenant column, no RLS, no Hibernate filter anywhere in this design; "another tenant's id" means an id that does not exist in the caller's schema, so every lookup by id is a 404 by construction and the tests prove it per endpoint. ADRs 404–409 are new (§20.12).

Backend paths below use `$B` = `backend/src/main/java/io/b2mash/b2b/b2bstrawman/` and `$T` = `$B/verticals/legal/trustaccounting/`. Frontend paths use `$F` = `frontend/app/(app)/org/[slug]/` and `$C` = `frontend/components/`.

## 20.1 Overview

A Kazi firm can already hold more than one section 86(2) trust banking account — a second GENERAL account, a GENERAL plus a SECTION_86 account, or an account opened for a Phase 93 take-on — and the backend already works per account: every read and write takes `{accountId}` or implies it from a child id. The firm app does not. Every trust screen picks `isPrimary ?? accounts[0]` (eleven copies, `.arch-context.md` §6), no page names the account in view, no posting dialog names its target, approvals raised on a second account are invisible, and the Statement of Account (SoA) and Client Trust Statement (CTS) print one account (`ClientTrustStatementContext.statementAccountId`, `$T/ledger/ClientTrustStatementContext.java:193-214`), so a client with money on two accounts is shown part of it.

This phase makes the account **visible and choosable** without changing how money is posted. It has four ideas:

1. **One primary, enforced in the database.** Exactly one ACTIVE primary banking account (GENERAL or SECTION_86) per firm: a CHECK constraint (only an ACTIVE banking row can be primary) plus a rebuilt partial unique index, a per-tenant transaction lock for every operation that moves the flag, and 409 ProblemDetails instead of today's 500 ([ADR-404](../adr/ADR-404-trust-primary-account-semantics.md)).
2. **One account in view, in the URL.** `?account=<id>` on every bank-side screen, one frontend resolver `resolveTrustAccount`, one backend default rule exposed as `isDefault` on the accounts list so the two can never disagree, one `TrustAccountSwitcher`, and a header chip `name · ••••1234` on every screen ([ADR-405](../adr/ADR-405-trust-account-in-view.md)).
3. **Bank-side screens switch; client-side screens aggregate.** Reconciliation, transactions, ledgers and creditors are per account (LPC Rule 54.10); client balances, statements, approvals and integrity are firm-wide with a per-account breakdown (Rule 54.15) — one table the frontend follows ([ADR-406](../adr/ADR-406-firm-wide-vs-per-account-trust-surfaces.md)), with a new firm-wide approvals read.
4. **Clients get the whole truth.** A per-client, per-account balance read, and SoA/CTS contexts with one row per account plus a firm-wide total, rendered by the existing `loopTable` and `conditionalBlock` nodes so a document for a client with one included account is byte-identical to today ([ADR-407](../adr/ADR-407-multi-account-client-statements.md)).

Around them: a firm-wide monthly trust-creditor view built on the firm-wide mode that `ClientTrustBalancesQuery` already has ([ADR-408](../adr/ADR-408-firm-wide-monthly-trust-creditor-position.md); plus a persisted, locked firm-level list per month end — FD-1 ruled yes, 2026-11-29), reports that keep their picker and gain "All banking accounts" where it is meaningful, and an MCP `list_trust_accounts` tool with a stated default for omitted account ids ([ADR-409](../adr/ADR-409-trust-mcp-default-account.md)).

### 20.1.1 What's new

| Concern | Today (HEAD `c9cbef765`) | After Phase 95 |
|---|---|---|
| Primary rule | `idx_trust_accounts_primary_general` (`V1__baseline.sql:2218`): one primary **GENERAL** row, ignores status; DB default `is_primary = true`; a closed primary keeps the slot | CHECK `chk_trust_account_primary_banking` (primary ⇒ ACTIVE and GENERAL/SECTION_86) + `uq_trust_accounts_one_primary` (at most one `is_primary` row); DB default false; V40 clears closed and investment primaries |
| Duplicate primary | Unhandled `DataIntegrityViolationException` → 500 | 409 `PRIMARY_EXISTS` / `PRIMARY_CHANGED` ProblemDetail; constraint translated with the `TrustReconciliationService` pattern |
| Create default | `isPrimary` null → true (`TrustAccountService.java:200`); dialog ticks it for every type (Phase 92 F-3) | true when the firm has no primary (in practice, its first banking account); false otherwise; never for INVESTMENT |
| Set primary | No API, no UI | `POST /api/trust-accounts/{id}/make-primary` (with a stale-view check) and a Settings action |
| Edit | `PUT /{id}` without `openedDate`; no UI | `openedDate` editable (bounded by the first entry and any take-on cutover); Settings Edit dialog |
| Close | Sum of client ledgers zero, no held investments, zero cashbook; 400; leaves `is_primary`; no UI | **Every** client ledger zero, no held investments, no pending approvals, no draft reconciliation, no open unidentified deposits, zero cashbook; 409 `CLOSE_BLOCKED` with named blockers; `GET …/close-check` preview; clears the flag; promotes or asks for a successor |
| Closed accounts | Vanish (`listTrustAccounts` ACTIVE only) | `GET /api/trust-accounts?includeClosed=true`; read-only everywhere behind "Show closed accounts" |
| Posting onto a closing account | Status read without a lock at record start; the `FOR SHARE` posting lock is taken later (`TrustPostingService.java:446`) — a posting can land after a concurrent close (code read; reproduce first) | Status re-read under the posting lock (if FD-14 = yes and the red test reproduces); refused with the existing "Trust account is closed" |
| Account in view | `isPrimary ?? [0]` per page, some with no type filter; nothing in the URL | `?account=<id>`; `resolveTrustAccount(accounts, searchParams, { kind })`; backend `isDefault`; fallback notice |
| Switcher | Two plain pickers (reconciliation wizard, reports) | One `TrustAccountSwitcher` + `TrustAccountChip` in `$C/trust/` |
| Dashboard default | Primary GENERAL, else first ACTIVE of **any** type (`DashboardService.java:630-643`); frontend primary of any type | Primary ACTIVE banking, else first ACTIVE banking by `opened_date`, `id` — one rule in `TrustAccountDefaults`, the same on both sides |
| Posting dialogs | Take `accountId`, never show it | "Into: …" / "From: …" line in every dialog header |
| Trust tabs (client, matter) | Primary-bound card; matter tab uses `customers[0]` | Firm-wide total + one row per account; quick actions ask for the account when 2+ are eligible; every client on the matter |
| Pending approvals | Per account only (`GET /api/trust-accounts/{id}/pending-approvals`); dashboard count for one account | `GET /api/trust-pending-approvals` (firm-wide, paged, with account); new "Awaiting approval" page and dashboard panel |
| Client balance | Client hero tile: primary account's general balance | `GET /api/clients/{clientId}/trust-balances`: per account general + s86(4) invested, firm-wide total |
| SoA / CTS | One account (`statementAccountId`, tie-break primary GENERAL, `log.warn` on loss) | Every account the client holds money on or used in the period, a per-account summary, an account column, a firm-wide total; output for a client with one included account byte-identical (golden) |
| Reports | Account picker with masked number, ACTIVE only | Shared label, closed accounts offered; "All banking accounts" on receipts & payments; firm-level Section 35 pack; pack v4 → v5 |
| Firm-wide monthly list | Exists only as the `client-trust-balances` report run without an account; includes closed accounts forever "Not locked" | "Trust creditors, all accounts" page over the same assembly with the period scope fixed; plus a persisted, locked firm-level list per month end (FD-1 ruled yes, 2026-11-29) |
| MCP | `get_trust_balance` / `list_trust_transactions` need `trustAccountId`; no tool lists accounts; `page` omitted likely NPEs (`TrustTools.java:200`, code read) | `list_trust_accounts`; omitted id → default account, stated in `accountUsed`; NPE reproduced then fixed |
| Dead code | `TrustAccountService.getPrimaryAccount()` (`:401-408`), no callers | Deleted in 678A |
| Primary-GENERAL lookup | `TrustAccountRepository.findByAccountTypeAndPrimaryTrue`, still called by `ClientTrustStatementContext.java:210` (the statement tie-break) and mocked in `StatementOfAccountContextBuilderTest` | Deleted in 681B with its last caller |

### 20.1.2 Every account choice in the firm app at HEAD

| Surface | File:line (HEAD) | Rule today | After (kind, §20.6.1) |
|---|---|---|---|
| Trust dashboard | `$F/trust-accounting/page.tsx:178` | `isPrimary ?? [0]`, any type | `banking` |
| Transactions | `$F/trust-accounting/transactions/page.tsx:114` | banking, `isPrimary ?? [0]` | `banking` |
| Client ledgers list | `$F/trust-accounting/client-ledgers/page.tsx:67` | any type | `banking` |
| Client ledger card + Print Statement | `$F/trust-accounting/client-ledgers/[clientId]/page.tsx:111` | any type | `banking` |
| Investments | `$F/trust-accounting/investments/page.tsx:65` | banking primary as funding account | `investment-funding` (+ "All banking accounts") |
| Other creditors | `$F/trust-accounting/other-creditors/page.tsx:97` | any type | `any` (FD-15 ruled yes) |
| Reconciliation history | `$F/trust-accounting/reconciliation/page.tsx:67` | any type, primary only | `any` (FD-15 ruled yes) |
| Reconciliation wizard | `$F/trust-accounting/reconciliation/new/page.tsx:276`, picker `:763-769` | plain `<select>` incl. INVESTMENT | `any` (FD-15 ruled yes) (switcher replaces the select) |
| Client hero tile | `$F/clients/[id]/hero-tiles.ts:68-69` | `primaryAccount()` | firm-wide (no switcher) |
| Trust tabs | `$C/trust/TrustBalanceCard.tsx:81-84`; matter page `$F/matters/[id]/page.tsx:367-368` | prop ?? primary ?? [0]; `customers[0]` | firm-wide rows; dialog account chooser |
| Home widget | `$C/dashboard/trust-position-widget.tsx:94-96` | backend default, "Primary of N trust accounts" | default account + chip + firm-wide approvals count |
| Reports picker | `$F/reports/[reportSlug]/actions.ts:108-124` | ACTIVE, masked suffix | shared label, closed offered, "All banking accounts" per §20.3.10 |
| Settings | `$F/settings/fees/_tabs/trust-accounting.tsx:82` | list + Primary badge | Edit, Make primary, Close, Show closed accounts |

Already multi-account and unchanged: disbursement "link trust transaction" (`$F/legal/disbursements/actions.ts:281-320`), take-on picker (`$C/take-on/upload-step.tsx:142-160`), `TrustIntegrityCard` (names the account per flag; gains `?account=` deep links), compliance AI collector (`ComplianceDataCollectorService.java:278`), portal sync (`TrustLedgerPortalSyncService:319`).

### 20.1.3 What this phase does not change

- **Posting.** No ledger or cashbook SQL, no transaction type, no approval rule, no sufficiency check changes. The one addition on the posting path is a status re-read under the existing posting lock (§20.3.1.6), which makes an existing refusal race-free; it is flagged here because the requirements say "no posting change", so it needs the founder's yes (**FD-14**), and it ships only after a red test proves the race.
- **The portal.** One merged trust history per matter (A4). Portal reads already sum across accounts (`TrustLedgerPortalSyncService:319`); nothing in this phase changes them.
- **Per-account monthly lists and their lock** (`trust_monthly_lists`, ADR-382). E6 reads them; it never writes or re-derives them.

### 20.1.4 Corrections to the requirements (code wins; flagged, not silently diverged)

| # | Requirements say | HEAD says | This design |
|---|---|---|---|
| C1 | Next tenant migration after V38 | V38 and V39 are the court-date fixes (`V38__d132_…`, `V39__d135_…`) | **V40** (V41 if Phase 94's migration lands first) — next free at build |
| C2 | `TrustAccountController` | `TrustAccountingController.java` (67 lines) | Changes go there |
| C3 | `GET /api/customers/{id}/trust-balances` | No `/api/customers` route exists; clients are `/api/clients/{clientId}/…` (`DataExportController.java:26`, `ReportController.java:46`) | `GET /api/clients/{clientId}/trust-balances` |
| C4 | "The dashboard approvals panel … show the account column" | No such panel: a per-account count StatCard (`$F/trust-accounting/page.tsx:296-303`) and an alert (`actions.ts:108-134`) | A new firm-wide panel and page (§20.3.5) |
| C5 | Dashboard defaults to primary GENERAL | It falls back to the first ACTIVE account of **any** type and returns CLOSED/INVESTMENT for an explicit id | One rule (§20.3.2); ineligible-id behaviour per endpoint (§20.6.3) |
| C6 | "Shipped templates are updated to loop over accounts" | `TiptapRenderer` has `loopTable` (flat rows) and `conditionalBlock`, no repeating-section node | Flattened context over existing nodes ([ADR-407](../adr/ADR-407-multi-account-client-statements.md)) |
| C7 | A2: INVESTMENT accounts never in view on Other creditors and Reconciliation | ADR-379: each investment account is reconciled to its own statement, locked in its own monthly list and carries its own Fund ledger; the wizard picker already offers INVESTMENT (`reconciliation/new/page.tsx:763-769`) | **FD-15 ruled yes 2026-11-29** (this overturns founder assumption A2 for two screens): if yes, Other creditors and Reconciliation use kind `any`; if no, they use kind `banking` and investment accounts are reconciled only from the reports. Transactions and Client ledgers stay `banking` either way (A2 holds there) |
| C8 | E6 builds a firm-wide view "derived from existing rows" | It already exists as `client-trust-balances` run without `trust_account_id` (`ClientTrustBalancesQuery.java:155-224`: per account the locked list, else the live list; merged per person; `summary.accounts`, `fullyLocked`, `difference`) and `TrustBooksService.firmPosition` | E6 reuses that assembly, fixes its account scope (closed accounts are "Not locked" forever today) and adds a page |
| C9 | Close refusals | `InvalidStateException` (400) | 409 `CLOSE_BLOCKED` with a `blockers` list (no frontend caller exists today, so nothing depends on the 400). An API contract change: **AU-3** |
| C10 | `trustByClient` = "the client's trust balance" | `CustomerService.trustByClient` (`:383`) and `ProjectService.trustByClient` (`:485`) use `generalBalancesByClient` (CLIENT ledger only, all accounts) by Phase 92's consumer table (§16.3.2); `matterBalance` adds `CLIENT_INVESTMENT` | Client views use **Total held in trust** = general + s86(4) invested (ADR-379 L7) — the existing wording of `ledger-totals-breakdown.tsx`; the list columns are left as ruled in Phase 92 (FD-3) |
| C11 | Account display `name · ••••1234` | `TrustAccountRef` (`dashboard/dto/TrustPositionResponse.java:37`) has only id, name, isPrimary; the full number is on `TrustAccountResponse` | Refs gain type, status, `accountNumberLast4`, `isDefault`; one label helper per side, one masking rule (§20.3.1.7): backend `TrustAccountLabels.maskedLast4(String)` / `label(TrustAccount)`, frontend `trustAccountLabel` |
| C12 | "No posting change" | The close-vs-posting race above; `approveTransaction` (`TrustTransactionService.java:913-957`) never checks the account's status, so a payment raised before a close can post after it | **FD-14 ruled yes 2026-11-29**: status re-read under the posting lock, reproduce-first (§20.3.1.6); if FD-14 = no, 678A ships the close guard without the re-check and the race is logged as a follow-up |
| C13 | E2: Investments gets "All accounts" | INVESTMENT accounts are the investments themselves, not funding accounts; the Investments page lists placements by funding account | The option reads **"All banking accounts"** (GENERAL and SECTION_86 funding accounts), changing the requirements' wording |

### 20.1.5 Out of scope

- Moving a client's money from one trust account to another (new transaction type and its reconciliation effects) — founder decision 3; firms post a payment from A and a deposit into B.
- Labelling accounts in the client portal (A4).
- Any change to posting, approval or ledger rules beyond the stricter close guard, the primary rules and the under-lock status re-read.
- Branch/office modelling (accounts per office, office-level permissions).
- Bank feeds or statement import changes.
- Moving existing data between accounts or repairing historical statements.
- The D-135 court-date items and the portal 14-day card (shipped as #1904–#1909).
- Changing the clients-list and matters-list "Trust" column definition (FD-3; follow-up if the founder wants it).
- Uniqueness of account names or numbers (FD-12: a warning, not a constraint).

## 20.2 Domain Model

One table changes (`trust_accounts`), one entity gains a setter and two intention-revealing methods, and one table is added for the firm-wide monthly list, which the founder ruled a required artefact (FD-1 ruled yes, 2026-11-29, §20.2.3).

### 20.2.1 `trust_accounts` — changed ([ADR-404](../adr/ADR-404-trust-primary-account-semantics.md))

| Column / constraint | Today | After V40 | Why |
|---|---|---|---|
| `is_primary` default | `DEFAULT true` | `DEFAULT false` | A row inserted without the flag must never claim the slot; the service decides |
| `idx_trust_accounts_primary_general` | `UNIQUE (account_type) WHERE is_primary AND account_type='GENERAL'` | **dropped** | Ignores status (closed primary holds the slot) and ignores SECTION_86 |
| `chk_trust_account_primary_banking` | — | `CHECK (NOT is_primary OR (status = 'ACTIVE' AND account_type IN ('GENERAL','SECTION_86')))` | INVESTMENT and CLOSED rows can never be primary, whatever the code does |
| `uq_trust_accounts_one_primary` | — | `UNIQUE (is_primary) WHERE is_primary` | With the CHECK, "at most one primary" is "at most one ACTIVE banking primary" |
| `opened_date` | not editable | editable through `PUT /{id}` within bounds (§20.3.1.4) | Take-on into an account opened "today" was impossible without a new account (B-1 / D-259) |

The entity `$T/TrustAccount.java` gains:

```java
/** Bounds are the service's job (first entry, take-on cutover); the entity only refuses CLOSED. */
public void setOpenedDate(LocalDate openedDate) { requireOpen(); this.openedDate = openedDate; }

/** Closing clears the flag in the same UPDATE, so chk_trust_account_primary_banking holds. */
public void close(LocalDate closedDate) {
  requireOpen();
  this.status = TrustAccountStatus.CLOSED;
  this.closedDate = closedDate;
  this.primary = false;
}

public boolean isBanking() {
  return accountType == TrustAccountType.GENERAL || accountType == TrustAccountType.SECTION_86;
}
```

`setStatus` stays (take-on and tests use it) but `TrustAccountService.closeTrustAccount` switches to `close(...)`. `setPrimary` (public today, `TrustAccount.java:239`) becomes package-private, for the service's primary operations only; the ArchUnit-style scan in §20.8.4 forbids any other caller.

**Unchanged** and explicitly not touched: `trust_transactions` (no column, no index — the firm-wide approvals read uses the existing partial `idx_trust_txn_status … WHERE status = 'AWAITING_APPROVAL'`, `V1__baseline.sql:2229`), `client_ledger_cards`, `trust_investments`, `trust_investment_interest`, `trust_creditor_accounts`, `unidentified_deposits`, `trust_interest_memos`, `bank_statements`, `bank_statement_lines`, `trust_reconciliations`, `trust_monthly_lists`, `trust_idempotency_keys`, every take-on table. Nothing makes `account_name` or `account_number` unique (FD-12).

### 20.2.2 Derived read models — new, not persisted

| Read model | Source | Used by |
|---|---|---|
| `ClientTrustBalances` (per account: general, invested, total held, last date; firm total) | `TrustLedgerQueryRepository.clientBalancesByAccount` (§20.3.4) | Client hero tile, client Trust tab, SoA/CTS account inclusion |
| `MatterTrustBalanceResponse.accounts` (per account × client) | `TrustLedgerQueryRepository.matterBalancesByAccount` | Matter Trust tab |
| `PendingApprovalRow` | `trust_transactions` ⋈ `trust_accounts` where `status = 'AWAITING_APPROVAL'` | Approvals page, dashboard panel, home widget count |
| `CloseCheck` (blockers) | `TrustAccountCloseGuard` | Close dialog preview, close refusal body |
| `FirmCreditorList` | `ClientTrustBalancesQuery` firm-wide assembly + `TrustBooksService.firmPosition` | "Trust creditors, all accounts" page, firm-level Section 35 pack |

### 20.2.3 `trust_firm_monthly_lists` — new (FD-1 ruled yes, 2026-11-29) ([ADR-408](../adr/ADR-408-firm-wide-monthly-trust-creditor-position.md))

Built in slice 683B. One immutable row per firm per month end, written when the last in-scope account's per-account list for that month locks (§20.3.9.3).

| Column | Type | Notes |
|---|---|---|
| `id` | uuid PK | |
| `period_end` | date NOT NULL | `UNIQUE` (`uq_trust_firm_monthly_list_period`); CHECK month end |
| `accounts` | jsonb NOT NULL | frozen in-scope set: account id, name, type, `monthly_list_id`, money side, creditor total |
| `lines` | jsonb NOT NULL | one row per person (general + invested, firm-wide), the Fund line per account, each unidentified deposit — the report's firm-wide rows |
| `creditor_total` | numeric(15,2) | |
| `bank_total` | numeric(15,2) | sum of banking accounts' money side |
| `investment_account_total` | numeric(15,2) | sum of investment accounts' money side |
| `difference` | numeric(15,2) | CHECK `= 0`, a backstop: the row is written only when the totals tie and no in-scope list has a late entry (P-1 (a), founder 2026-11-30; §20.3.9.3) |
| `locked_by` | uuid FK members | the member whose reconciliation completed the set |
| `locked_at` | timestamptz | |

No update, no delete, like `trust_monthly_lists`.

### 20.2.4 Entity relationships (trust module, tenant schema)

Changed in this phase: `trust_accounts` (constraints, default, editable `opened_date`). New: `trust_firm_monthly_lists`. Every other entity is unchanged and shown for orientation.

```mermaid
erDiagram
    trust_accounts ||--o{ trust_transactions : "posts on"
    trust_accounts ||--|{ trust_creditor_accounts : "has two (Fund, unidentified, ADR-376)"
    trust_accounts ||--o{ client_ledger_cards : "lock anchor per client"
    trust_accounts ||--o{ trust_investments : "funds (trust_account_id)"
    trust_accounts ||--o{ trust_investments : "holds (investment_account_id)"
    trust_accounts ||--o{ bank_statements : "imports"
    trust_accounts ||--o{ trust_reconciliations : "reconciles"
    trust_accounts ||--o{ trust_monthly_lists : "locks one per month end"
    trust_accounts ||--o{ unidentified_deposits : "receives"
    trust_accounts ||--o{ trust_interest_memos : "records"
    bank_statements ||--|{ bank_statement_lines : contains
    bank_statement_lines |o--o{ trust_transactions : "matched to"
    trust_reconciliations ||--o| trust_monthly_lists : "locks (month end)"
    trust_investments ||--o{ trust_investment_interest : "earns"
    trust_investments ||--o{ trust_transactions : "placement / return / interest"
    trust_creditor_accounts ||--o{ trust_transactions : "non-client ledger"
    unidentified_deposits ||--o{ trust_transactions : "allocate / pay to Fund"
    customers ||--o{ trust_transactions : "client ledger"
    projects ||--o{ trust_transactions : "matter cell"
    trust_monthly_lists }o--o| trust_firm_monthly_lists : "frozen in accounts jsonb"

    trust_accounts {
        uuid id PK
        varchar account_name
        varchar account_number "shown as ••••last4 (A5)"
        varchar account_type "GENERAL | SECTION_86 | INVESTMENT"
        varchar investment_basis "INVESTMENT only (ADR-379)"
        boolean is_primary "CHANGED: default false, CHECK ACTIVE banking, UNIQUE WHERE is_primary"
        varchar status "ACTIVE | CLOSED"
        date opened_date "CHANGED: editable within bounds"
        date closed_date
        date take_on_cutover_date "Phase 93"
    }
    trust_transactions {
        uuid id PK
        uuid trust_account_id FK
        varchar status "AWAITING_APPROVAL read firm-wide (new read, existing index)"
        varchar ledger "CLIENT | CLIENT_INVESTMENT | NON_CLIENT | INTER_ACCOUNT"
        numeric ledger_effect
        numeric cashbook_effect
        timestamptz posted_at
    }
    trust_monthly_lists {
        uuid id PK
        uuid trust_account_id FK
        date period_end "UNIQUE per account"
        jsonb lines
        numeric difference "CHECK = 0"
    }
    trust_firm_monthly_lists {
        uuid id PK
        date period_end "UNIQUE"
        jsonb accounts
        jsonb lines
        numeric difference "CHECK = 0"
    }
```

## 20.3 Core Flows and Backend Behaviour

All new backend code is reads, account management and statement context. Every service method starts with `moduleGuard.requireModule("trust_accounting")` (the `MODULE_ID` constant each trust service already declares), except where noted. RBAC per operation is in §20.3.11 and §20.9.

### 20.3.1 E1 — Account management (slice 678A; [ADR-404](../adr/ADR-404-trust-primary-account-semantics.md))

#### 20.3.1.1 The primary lock

Every operation that can set or clear `is_primary` — create of a banking account, make-primary, close — takes one per-tenant transaction-scoped advisory lock **first**, then re-reads the state it decides on:

```java
// $T/TrustPrimaryLock.java (new)
@Component
public class TrustPrimaryLock {
  private final EntityManager em;
  /**
   * Serialises the primary-flag operations of the current tenant until commit. The key includes the
   * tenant schema (advisory locks are per database), so tenants never wait on each other.
   */
  public void acquire() {
    em.createNativeQuery(
            "SELECT pg_advisory_xact_lock(hashtextextended('kazi:trust-primary:' || current_schema(), 0))")
        .getSingleResult();
  }
}
```

Why an advisory lock and not `SELECT … FOR UPDATE` on the banking rows: the first-account race has **no rows to lock** (two concurrent creates of the firm's first banking account would both see "no primary" and both default to primary). The advisory lock covers that case, costs one round trip, and is never taken by postings, so it adds no edge to the posting lock graph. The unique index is the backstop; its violation is translated to 409 with the house pattern (`TrustReconciliationService.java:1240-1255`, `:1316-1324`):

```java
} catch (DataIntegrityViolationException e) {
  if (!violates(e, "uq_trust_accounts_one_primary")) { throw e; }
  throw new ResourceConflictException("Primary account changed at the same time",
      "Another change to the primary trust account was saved first. Reload and try again.",
      Map.of("code", "PRIMARY_CHANGED"));
}
```

`violates(...)` moves from `TrustReconciliationService` to a small shared `$B/exception/ConstraintViolations.violates(DataIntegrityViolationException, String)` so the three users (reconciliation, interest memos, accounts) share one copy.

**Lock order (global):** `TrustPrimaryLock` → `trust_accounts` row `FOR UPDATE` (the account being closed or made primary) → implicit row locks of the UPDATE that clears the old primary. Postings take only `FOR SHARE` on one banking row (and on an investment account row for placements), never the advisory lock, so no cycle exists.

#### 20.3.1.2 Create

```java
@Transactional
public TrustAccountResponse createTrustAccount(CreateTrustAccountRequest request) {
  moduleGuard.requireModule(MODULE_ID);
  var type = parseType(request.accountType());
  requireBasisMatchesType(type, request.investmentBasis(), true);
  if (type == INVESTMENT && Boolean.TRUE.equals(request.isPrimary())) {
    throw new InvalidStateException("Investment accounts can't be primary",
        "Only a trust banking account (general or section 86) can be the primary account.");   // 400
  }
  boolean primary = false;
  if (type != INVESTMENT) {
    primaryLock.acquire();
    boolean hasPrimary = trustAccountRepository.existsPrimary();          // fresh read after the lock
    if (Boolean.TRUE.equals(request.isPrimary()) && hasPrimary) {
      throw new ResourceConflictException("This firm already has a primary trust account",
          "Create the account without \"Set as primary\", then use Make primary on it.",
          Map.of("code", "PRIMARY_EXISTS"));                              // 409
    }
    primary = request.isPrimary() != null ? request.isPrimary() : !hasPrimary;
  }
  // ... as today; saveAndFlush inside the PRIMARY_CHANGED translation; audit gains "is_primary"
}
```

- `isPrimary` null → `!hasPrimary`: true when the firm has no primary (no ACTIVE primary banking account exists — in practice its first banking account), false otherwise. A firm that has banking accounts but no primary (the primary closed with no other open banking account, or V40 cleared it) therefore gets the next new banking account as primary unless the user unticks it; the create dialog shows the tick pre-set with the help text "This firm has no primary trust account. This account will become the primary." (678B).
- `isPrimary=false` on the first banking account is honoured: the firm then has no primary and the default rule (§20.3.2) picks the first ACTIVE banking account. Nothing forces a primary to exist; the rule always yields a default when any ACTIVE banking account exists.
- The audit `trust_account.created` details gain `is_primary`.

#### 20.3.1.3 Make primary

```java
@Transactional
public TrustAccountResponse makePrimary(UUID id, MakePrimaryRequest request) {   // request.expectedPrimaryId() nullable
  moduleGuard.requireModule(MODULE_ID);
  primaryLock.acquire();
  var target = trustAccountRepository.findByIdForUpdate(id)
      .orElseThrow(() -> new ResourceNotFoundException("TrustAccount", id));        // 404 (incl. another tenant's id)
  if (!target.isBanking()) throw invalid("Investment accounts can't be primary", ...);          // 400
  if (target.getStatus() == CLOSED) throw invalid("A closed account can't be primary", ...);    // 400
  var current = trustAccountRepository.findPrimary();                              // fresh read after the lock
  if (current.map(TrustAccount::getId).filter(id::equals).isPresent()) {
    return toResponse(target);                                                     // idempotent: already primary, no audit
  }
  if (request.expectedPrimaryId() != null
      && !current.map(TrustAccount::getId).equals(Optional.of(request.expectedPrimaryId()))) {
    throw new ResourceConflictException("The primary account has changed",
        "Someone else changed the primary trust account. Reload to see the current primary.",
        Map.of("code", "PRIMARY_CHANGED"));                                        // 409
  }
  current.ifPresent(old -> { old.setPrimary(false); trustAccountRepository.saveAndFlush(old); });
  target.setPrimary(true);
  save with PRIMARY_CHANGED translation;
  audit "trust_account.primary_changed" {from_account_id, from_account_name, to_account_id, to_account_name, reason: "user"};
  return toResponse(target);
}
```

The clear is flushed before the set so the index never sees two primaries inside the transaction. `expectedPrimaryId` is what the user saw: the Settings UI always sends it, so two people acting on the same stale page get one success and one 409. ~~A caller that omits it gets "last request wins".~~ *Amended in 678A (decision D-41, PR #1914): an omitted or null `expectedPrimaryId` means "there was none" and is refused with 409 `PRIMARY_CHANGED` when a primary exists.* The null guard in the pseudo-code above does not exist in the code.

#### 20.3.1.4 Edit (`PUT /api/trust-accounts/{id}`)

`UpdateTrustAccountRequest` gains `LocalDate openedDate` (null = unchanged). Under the existing `findByIdForUpdate` lock (`TrustAccountService.java:258-332`), CLOSED is refused as today (400), then:

```sql
-- first entry on the account (any status: a pending entry is still an entry)
SELECT MIN(t.transaction_date) FROM trust_transactions t WHERE t.trust_account_id = :id;
```

| Rule | Refusal (400 `InvalidStateException`) |
|---|---|
| `openedDate` ≤ today (SA calendar, `clock`) | "The opened date can't be in the future." |
| `openedDate` ≤ first entry date | "The account has entries from {d MMMM yyyy}. The opened date can't be after the first entry." |
| `openedDate` ≤ `take_on_cutover_date` when set | "The account was taken on at {d MMMM yyyy}. The opened date can't be after the take-on date." (the inverse of `ACCOUNT_OPENED_AFTER_CUTOVER`, `TrustTakeOnPreconditions.java:78-83`) |

Moving the date earlier is always allowed. The audit `trust_account.updated` details gain `opened_date_from` / `opened_date_to` when it changes. `isPrimary` is **not** on the update request: the flag moves only through make-primary and close, which hold the primary lock.

#### 20.3.1.5 Close, and the close check

`TrustAccountCloseGuard.check(UUID accountId)` returns the blockers in a fixed order; `closeTrustAccount` refuses with all of them, and `GET /api/trust-accounts/{id}/close-check` returns the same list without closing so the dialog can show it before submit.

| Order | Blocker `kind` | Query (account `:id`, as at now) | Sample in the refusal |
|---|---|---|---|
| 1 | `CLIENT_BALANCES` | `clientBalances(:id, null)` filtered `balance <> 0` — **every** client, not the sum | first 5 client names by name + count |
| 2 | `INVESTMENTS_HELD` | existing `existsByFundingOrInvestmentAccountAndStatusIn(:id, [ACTIVE, MATURED])`, now counted | first 5 investment references + count |
| 3 | `PENDING_APPROVALS` | `countByTrustAccountIdAndStatus(:id, 'AWAITING_APPROVAL')` | count (FD-6) |
| 4 | `DRAFT_RECONCILIATION` | `existsByTrustAccountIdAndStatus(:id, DRAFT)` | the draft's period end (FD-6) |
| 5 | `UNIDENTIFIED_DEPOSITS` | open unidentified deposits (non-zero balance) on the account | count + total |
| 6 | `CASHBOOK` | existing `ledgerQueries.cashbook(:id, null) <> 0` (catch-all: Fund ledger, anything else) | the amount |

Imported bank statements with unmatched lines do **not** block (they are evidence, and the account's last statement often has lines that belong to the closing transfer). An unreconciled final month does not block either; the dialog warns (FD-6).

```sql
-- CLIENT_BALANCES: every client with a non-zero general balance on the account (sample + count)
SELECT c.id AS customerId, c.name, b.balance
  FROM (SELECT t.customer_id, SUM(t.ledger_effect) AS balance
          FROM trust_transactions t
         WHERE t.trust_account_id = :id AND t.ledger = 'CLIENT'
           AND t.customer_id IS NOT NULL AND t.posted_at IS NOT NULL
         GROUP BY t.customer_id
        HAVING SUM(t.ledger_effect) <> 0) b
  JOIN customers c ON c.id = b.customer_id
 ORDER BY c.name, c.id;
```

A client with s86(4) money placed from the account is caught by blocker 2 (the investment is held); a client in debit (itself a breach) is caught by blocker 1 even when another client's credit offsets it — the gap the requirements name.

Close flow:

```java
@Transactional
public TrustAccountResponse closeTrustAccount(UUID id) {
  moduleGuard.requireModule(MODULE_ID);
  primaryLock.acquire();                                       // a primary may move
  var account = findByIdForUpdate(id) or 404;                  // waits for in-flight postings (FOR SHARE)
  if (CLOSED) throw invalid("Cannot close trust account", "Account is already closed");   // 400, as today
  var blockers = closeGuard.check(id);
  if (!blockers.isEmpty()) throw closeBlocked(blockers);       // 409 CLOSE_BLOCKED + blockers
  Optional<TrustAccount> promoted = Optional.empty();
  if (account.isPrimary()) {
    var others = trustAccountRepository.findActiveBankingOrdered().stream()   // ORDER BY opened_date, id
        .filter(a -> !a.getId().equals(id)).toList();
    if (others.size() >= 2) throw primaryNeedsSuccessor(others.size());       // 409 PRIMARY_NEEDS_SUCCESSOR
    promoted = others.stream().findFirst();                                   // 0 → none; 1 → auto-promote
  }
  account.close(LocalDate.now(clock));                         // clears is_primary in the same UPDATE
  saveAndFlush(account);
  promoted.ifPresent(next -> { next.setPrimary(true); save with PRIMARY_CHANGED translation;
      audit "trust_account.primary_changed" {from: account, to: next, reason: "closed_previous_primary"}; });
  audit "trust_account.closed" {account_name, closed_date, was_primary};
  return toResponse(account);
}
```

With **0** ACTIVE banking accounts left the firm has no primary and no default: bank-side pages show the empty state "No open trust banking account" with a link to Settings, the dashboard endpoints answer 404 "No trust account" as today, and client-side views still show closed-account balances (always zero after a successful close) and history.

#### 20.3.1.6 Posting onto a closing account (reproduce first)

Every posting service checks `CLOSED` on an **unlocked** read at the start (`TrustTransactionService.java:418, :499, :657, :733, :849, :1536`, `UnidentifiedDepositService.java:622`, `StatementLinePostingService.java:194`, `TrustInvestmentService.java:883`) and takes the `FOR SHARE` posting lock only when it stamps `posted_at` (`TrustPostingService.postedNow`, `:438-447`). A close that commits between the two can be followed by a posting on the closed account. An approval of a pending payment on a closed account also posts: `approveTransaction` (`TrustTransactionService.java:913-957`) loads the account only for its dual-approval settings and never checks its status, so a payment raised before the close can post after it. This is a hypothesis from reading the code. Slice 678A writes `CloseVersusPostingRaceIntegrationTest` (latch between the status read and the posting lock, plus an approve-after-close case) **first**. The fix touches the posting path, so it needs the founder's yes (**FD-14**). If the test is red **and** FD-14 = yes, `postedNow` re-reads status after the lock with a JPQL scalar, as it already does for the take-on cutover:

```java
private Instant postedNow(TrustTransaction row) {
  lockForPosting(row);
  requireOpenAccount(row);                       // new: trustAccountRepository.findStatus(id) after the lock
  requireAfterTakeOn(row, takeOnCutoverOf(row));
  return clock.instant();
}
// refusal: InvalidStateException(<the operation's existing title>, "Trust account is closed")
```

The refusal passes through the title the operation already uses ("Cannot record deposit", "Cannot record transfer", "Cannot record payment", "Cannot record fee transfer", "Cannot record refund", "Cannot reverse transaction", `TrustTransactionService.java:419, :500, :658, :734, :850, :1537`; "Cannot approve transaction" for an approval, `:935`), so `postedNow` takes the title from its caller; the detail is always the existing "Trust account is closed". No ledger or cashbook SQL changes.

If the test is green, the item is struck with the evidence and `postedNow` is not touched. If FD-14 = no, 678A ships the close guard without the lock re-check and the race is logged as a follow-up, with the red test's output as its evidence.

#### 20.3.1.7 List

`GET /api/trust-accounts?includeClosed=false|true`. Default unchanged (ACTIVE only, every existing caller keeps its behaviour). With `true`, CLOSED rows follow. Order is fixed so every switcher shows the same list: ACTIVE before CLOSED, then primary first, then banking before investment, then `opened_date`, `id`. Every row carries `isDefault` (§20.3.2) and `accountNumberLast4`; `getTrustAccount(id)` already returns CLOSED rows and keeps doing so.

**Masking rule (one rule, every surface).** `accountNumberLast4` is the last 4 characters of the trimmed `account_number` when the trimmed length is greater than 4, else null — the rule the reports picker already applies (`$F/reports/[reportSlug]/actions.ts:115-116`). It lives in one backend helper, `$T/TrustAccountLabels.java` (new, 678A): `maskedLast4(String accountNumber)` returns the four characters or null, and `label(TrustAccount)` returns "{name} · ••••{last4}", or the name alone when `maskedLast4` is null. Every backend producer uses it: `TrustAccountResponse.accountNumberLast4`, `TrustAccountRef`, the client and matter balance rows, the statement `account_label` (ADR-407) and the MCP `maskedNumber` ("••••" + `maskedLast4`, null when it is null; ADR-409). The frontend `trustAccountLabel` (§20.6.2) formats `accountNumberLast4` the same way and never sees the full number on new surfaces.

### 20.3.2 The default account rule (slice 678A; [ADR-405](../adr/ADR-405-trust-account-in-view.md))

One backend rule, one place:

```java
// $T/TrustAccountDefaults.java (new)
@Component
public class TrustAccountDefaults {
  /** The primary ACTIVE banking account, else the first ACTIVE banking account by opened_date, id. */
  @Transactional(readOnly = true)
  public Optional<TrustAccount> defaultBankingAccount() {
    return trustAccountRepository.findPrimary()               // CHECK guarantees ACTIVE banking
        .or(() -> trustAccountRepository.findActiveBankingOrdered().stream().findFirst());
  }
}
```

```sql
-- findActiveBankingOrdered
SELECT * FROM trust_accounts
 WHERE status = 'ACTIVE' AND account_type IN ('GENERAL', 'SECTION_86')
 ORDER BY opened_date, id;
```

Users: `DashboardService.resolveTrustAccount` (replaces the "primary GENERAL else first of any type" body at `:630-643`), `TrustTools` (§20.3.8), and `TrustAccountService.listTrustAccounts` (stamps `isDefault` on exactly one row, or none). The frontend never re-implements the order: `resolveTrustAccount` picks the row with `isDefault` (§20.6.2). That is how "the frontend and backend must not disagree" is made true by construction rather than by two copies kept in step.

### 20.3.3 E2 — Backend for the switcher (slices 679A, 679C)

**Dashboard (679A).** `DashboardService.resolveTrustAccount(accountId, accounts)` becomes:

```java
private TrustAccountResponse resolveTrustAccount(UUID accountId, List<TrustAccountResponse> accounts) {
  if (accountId != null) {
    return trustAccountService.getTrustAccount(accountId);   // 404 unknown/foreign; CLOSED and INVESTMENT allowed (read-only)
  }
  // as built (679A, D-66): the list already carries the rule (TrustAccountDefaults)
  return accounts.stream().filter(TrustAccountResponse::isDefault).findFirst()
      .orElseThrow(() -> ResourceNotFoundException.withDetail(
          "No trust account", "No open trust banking account has been configured"));
}
```

`TrustAccountRef` (`dashboard/dto/TrustPositionResponse.java:37`) becomes `TrustAccountRef(UUID id, String accountName, boolean isPrimary, boolean isDefault, TrustAccountType accountType, TrustAccountStatus status, String accountNumberLast4)` — additive on the wire; the refs stay the ACTIVE accounts (the dashboard's own switcher gets closed accounts from `GET /api/trust-accounts?includeClosed=true` when "Show closed accounts" is on). `TrustPositionIntegrationTest` and `TrustBalanceTrendIntegrationTest` are updated for the new default (a firm whose primary is SECTION_86 now defaults to it; a firm with only INVESTMENT accounts open gets 404).

**Firm-wide investments (679C).** The Investments page's "All banking accounts" view (C13: the requirements' "All accounts", renamed because INVESTMENT accounts are the investments themselves, not funding accounts) needs one paged list across funding accounts; merging per-account pages in the browser would break paging and sort.

```java
// $T/investment/TrustInvestmentController.java
@GetMapping("/api/trust-investments")
@RequiresCapability("VIEW_TRUST")
ResponseEntity<Page<TrustInvestmentResponse>> listAllInvestments(
    @RequestParam(required = false) String status,          // ACTIVE | MATURED | WITHDRAWN
    @RequestParam(required = false) InvestmentBasis basis,
    Pageable pageable);                                     // default sort depositDate desc, id
```

```sql
SELECT i.* FROM trust_investments i
 WHERE (CAST(:status AS text) IS NULL OR i.status = CAST(:status AS text))
   AND (CAST(:basis AS text) IS NULL OR i.investment_basis = CAST(:basis AS text))
 ORDER BY i.deposit_date DESC, i.id
```

`TrustInvestmentResponse` already carries the funding and investment account ids; the page maps them to labels from the accounts list it already holds.

### 20.3.4 E4 — Client and matter balances across accounts (slice 681A)

#### 20.3.4.1 `GET /api/clients/{clientId}/trust-balances`

The transpose of the D-126 list rows (`CLIENT_LEDGER_ROWS`, `TrustLedgerQueryRepository.java:49-74`): the same predicates (posted rows only, `CLIENT` on the account, `CLIENT_INVESTMENT` attributed to the **funding** account by `t.trust_account_id = i.investment_account_id`), grouped by account for one client instead of by client for one account, with the same as-at bound (`AS_AT` / `IN_RANGE`):

```sql
-- TrustLedgerQueryRepository.clientBalancesByAccount(:customerId, :asAt, :activitySince)
WITH general AS (
  SELECT t.trust_account_id AS account_id,
         COALESCE(SUM(t.ledger_effect) FILTER (WHERE IN_RANGE), 0) AS balance,
         MAX(t.transaction_date) FILTER (WHERE IN_RANGE) AS last_date,
         COUNT(*) FILTER (WHERE IN_RANGE
           AND (CAST(:activitySince AS date) IS NULL OR t.transaction_date >= CAST(:activitySince AS date))) AS active
    FROM trust_transactions t
   WHERE t.customer_id = :customerId AND t.ledger = 'CLIENT' AND t.posted_at IS NOT NULL
   GROUP BY t.trust_account_id),
invested AS (
  SELECT i.trust_account_id AS account_id,
         COALESCE(SUM(t.ledger_effect) FILTER (WHERE IN_RANGE), 0) AS balance,
         MAX(t.transaction_date) FILTER (WHERE IN_RANGE) AS last_date,
         COUNT(*) FILTER (WHERE IN_RANGE
           AND (CAST(:activitySince AS date) IS NULL OR t.transaction_date >= CAST(:activitySince AS date))) AS active
    FROM trust_transactions t
    JOIN trust_investments i ON i.id = t.investment_id
   WHERE t.customer_id = :customerId AND t.ledger = 'CLIENT_INVESTMENT'
     AND t.trust_account_id = i.investment_account_id AND t.posted_at IS NOT NULL
   GROUP BY i.trust_account_id)
SELECT a.id AS trustAccountId, COALESCE(g.balance, 0) AS generalBalance,
       COALESCE(v.balance, 0) AS investedBalance,
       GREATEST(g.last_date, v.last_date) AS lastTransactionDate,
       COALESCE(g.active, 0) + COALESCE(v.active, 0) AS activityCount
  FROM trust_accounts a
  LEFT JOIN general g ON g.account_id = a.id
  LEFT JOIN invested v ON v.account_id = a.id
 WHERE (g.account_id IS NOT NULL OR v.account_id IS NOT NULL)
 ORDER BY a.is_primary DESC, a.opened_date, a.id;
```

(`IN_RANGE` is the existing fragment `(CAST(:asAt AS date) IS NULL OR t.transaction_date <= CAST(:asAt AS date))`.) The service applies the **inclusion rule** — the single rule shared with the statements (§20.3.6):

> An account is included for a client when, as at `asAt`, the client's general balance or s86(4) invested balance on it is non-zero, **or** the client has a posted entry on it dated from `activitySince` to `asAt`. (Phase 92 652D D-1/D-2 generalised: D-2's "holds money = general + s86(4) invested" is kept; D-1's "print the one account holding money, tie-break primary" becomes "print every account that qualifies".)

```java
// $T/ledger/ClientTrustBalancesService.java (new)
public record ClientTrustBalances(UUID clientId, LocalDate asAt, String currency,
    List<AccountBalance> accounts, BigDecimal generalTotal, BigDecimal investedTotal,
    BigDecimal totalHeld, int accountsHolding) {}
public record AccountBalance(UUID trustAccountId, String accountName, String accountNumberLast4,
    TrustAccountType accountType, TrustAccountStatus status, boolean isPrimary,
    BigDecimal generalBalance, BigDecimal investedBalance, BigDecimal totalHeld,
    LocalDate lastTransactionDate, int activityCount) {}

public ClientTrustBalances forClient(UUID clientId, LocalDate asAt, LocalDate activitySince) {
  moduleGuard.requireModule(MODULE_ID);
  requireClientExists(clientId);                                    // 404 unknown/foreign
  return snapshotReads.read(() -> read(clientId, asAt, activitySince));   // one REPEATABLE READ snapshot
}
```

Totals are sums of the returned rows in Java, never a second query, so the headline can never disagree with its breakdown. `accountsHolding` counts rows with a non-zero `totalHeld` (the "across N accounts" figure). The endpoint's `activitySince` defaults to null (all history), so the Trust tab lists every account the client ever used; `asAt` omitted is **undated** and echoed as `null` (681A, D-124: the ledger card, the matter balance and the closure gate are undated; "today" would hide a posted future-dated deposit); 681B passes a date. `activityCount` is not on the wire: `read(...)` returns `AccountActivity(AccountBalance, activityCount)` **unfiltered**, and `forClient` applies the inclusion rule (D-125).

A parity test pins the transpose: for each row, `generalBalance` equals `ClientLedgerService.getClientLedger(client, account).balance()` and `investedBalance` equals its `investedBalance()`.

#### 20.3.4.2 Matter Trust tab — `GET /api/matters/{matterId}/trust-balance` extended

*(As built, 681A: `MatterTrustBalanceResponse(matterId, balance, currency, accounts)`, rows with `clientId` and `clientName` (D-123); the rows are named and ordered in Java (primary, opened date, id, client name); the snapshot is opened outside any transaction, so `matterBalance` is no longer `@Transactional` (D-128).)*

The existing response (`MatterTrustBalanceResponse(projectId, balance, currency)`, `TrustAccountService.matterBalance`, `:164-173`, over `TrustLedgerQueryRepository.matterBalance`, `:603-610`) gains `accounts: List<MatterAccountBalance>` — one row per account × client on the matter, from:

```sql
-- TrustLedgerQueryRepository.matterBalancesByAccount(:projectId)
SELECT COALESCE(i.trust_account_id, t.trust_account_id) AS trustAccountId,   -- invested money on its funding account
       t.customer_id AS customerId,
       COALESCE(SUM(t.ledger_effect) FILTER (WHERE t.ledger = 'CLIENT'), 0) AS generalBalance,
       COALESCE(SUM(t.ledger_effect) FILTER (WHERE t.ledger = 'CLIENT_INVESTMENT'), 0) AS investedBalance
  FROM trust_transactions t
  LEFT JOIN trust_investments i ON i.id = t.investment_id AND t.ledger = 'CLIENT_INVESTMENT'
 WHERE t.project_id = :projectId AND t.ledger IN ('CLIENT', 'CLIENT_INVESTMENT')
   AND t.posted_at IS NOT NULL
 GROUP BY COALESCE(i.trust_account_id, t.trust_account_id), t.customer_id
HAVING SUM(t.ledger_effect) FILTER (WHERE t.ledger = 'CLIENT') <> 0
    OR SUM(t.ledger_effect) FILTER (WHERE t.ledger = 'CLIENT_INVESTMENT') <> 0;
```

`balance` keeps its definition (`matterBalance`, the closure-gate figure). Both reads run in one `TrustSnapshotReads.read`, and an integration test asserts `balance == Σ accounts.totalHeld`. The visibility rule stays as today: `projectAccessService.requireViewAccess` first (404 for a matter the caller cannot see), module off → zero and no rows.

### 20.3.5 E3 — Posting and approving across accounts (slices 679B, 680A)

**Dialogs (679B, frontend only).** No backend change: every posting endpoint already takes the account in the path. The dialog shows the account it will post to (§20.6.4); a dialog opened from a page passes the page's account in view, read-only.

**Trust tabs (681A).** Quick actions resolve the target account before opening the dialog: with one eligible ACTIVE banking account it is used silently; with 2+ the user picks it (default: the account where the client — on a matter, the chosen client of the matter — has the largest `totalHeld`; ties and none → the default account, §20.3.2). Fee transfer from a fee note uses the same chooser; the fee note keeps being picked by `invoiceId` (`RecordFeeTransferDialog.tsx:57,124`).

**Firm-wide pending approvals (680A).**

```java
// $T/transaction/TrustTransactionService.java
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public Page<PendingApprovalResponse> listPendingApprovals(Pageable pageable) {
  moduleGuard.requireModule(MODULE_ID);
  return transactionRepository.findPendingApprovals(clamp(pageable, 100))   // content + count, one snapshot
      .map(this::toPendingApproval);
}
```

```sql
-- TrustTransactionRepository.findPendingApprovals (uses idx_trust_txn_status, partial on AWAITING_APPROVAL)
SELECT t.*, a.account_name, a.account_number, a.account_type, a.status AS account_status,
       a.require_dual_approval, a.payment_approval_threshold
  FROM trust_transactions t
  JOIN trust_accounts a ON a.id = t.trust_account_id
 WHERE t.status = 'AWAITING_APPROVAL'
 ORDER BY t.transaction_date ASC, t.created_at ASC, t.id ASC
 LIMIT :size OFFSET :offset;
-- count: SELECT COUNT(*) FROM trust_transactions WHERE status = 'AWAITING_APPROVAL'
```

As built (680A, D-100 to D-103): no join and no native SQL. A JPQL page of rows with the literal status (so the partial index is used) in the order above, then one batch each of accounts, clients, matters and members, all inside the one `REPEATABLE_READ` read. A client `sort` is ignored; the size is clamped to 100. The mode rule is `TrustAccount.approvalModeFor(amount)`, shared with `approveTransaction`.

Each row carries `approvalMode` (`SINGLE` | `DUAL`, computed with the account's own threshold rule exactly as `approveTransaction` does, `TrustTransactionService.java:948-951`) and `firstApprovedBy`, so the UI can say "Needs a second approval" and disable the button for the member who recorded a single-mode item or gave the first dual-mode approval. The server still enforces every rule: approve and reject stay `POST /api/trust-transactions/{id}/approve|reject`, keyed by transaction id, `APPROVE_TRUST_PAYMENT`, `@IdempotentTrustWrite`, row lock and status check unchanged. Approval rules stay per account (A: dual approval and threshold on `trust_accounts`).

Every producer of `AWAITING_APPROVAL` appears: payments, refunds, fee transfers (`TrustTransactionService:682, :797, :874`), credit contra reversals (`:1616`), unidentified-deposit allocate and pay-to-Fund (`UnidentifiedDepositService:348, :393`) and investment placements.

### 20.3.6 E4 — Multi-account SoA and CTS (slice 681B; [ADR-407](../adr/ADR-407-multi-account-client-statements.md))

`ClientTrustStatementContext.statementAccountId` and its tie-break are removed. Both builders call one helper on one snapshot:

```java
// $T/ledger/ClientTrustStatementContext.java
/** The accounts a client document prints (the §20.3.4.1 inclusion rule), in display order. */
static List<UUID> statementAccounts(UUID clientId, LocalDate periodStart, LocalDate asAt,
                                    ClientTrustBalancesService balances) {
  // 681A as built: read(...) returns List<AccountActivity>, unfiltered; use AccountActivity.included (general or
  // invested non-zero, or an entry), not totalHeld. AccountBalance has the last four only: the label needs an overload
  // in TrustAccountLabels (F-681A-18). A deposit and its reversal count as entries (F-681A-17).
  var rows = balances.read(clientId, asAt, periodStart).accounts();          // already inside the caller's snapshot
  var included = rows.stream().filter(r -> r.totalHeld().signum() != 0 || r.activityCount() > 0).toList();
  if (!included.isEmpty()) return ids(included);
  // nothing held and nothing in the period: today's "sole account used as-is" for one account; with
  // several, the one most recently used (latest lastTransactionDate, then id) — never the primary
  return rows.stream().max(byLastDateThenId()).map(r -> List.of(r.trustAccountId())).orElse(List.of());
}
```

- **SoA** (`StatementOfAccountContextBuilder.readTrustBlock`, `:552-640`; today's account selection via `statementAccountId` and the `log.warn`, `:568-587`): `periodStart`/`periodEnd` as today. **CTS** (`buildFor` → `trustBlock`, `:92-144`): as at today, history from `LocalDate.EPOCH`, so "activity in the period" is "any posted entry ever" — pending **FD-16** (below).
- **One account included** → the `trust` block is built exactly as today for that account (same keys, same values), so every client with one *included* account renders exactly as today; the golden test proves it for such a client. This is **not** "every client who holds money on one account": under the CTS all-history rule a client who holds money on A but used B years ago (now zero) has two included accounts and gains a second section — the layout changes for that client by design.
- **CTS inclusion (FD-16).** A CTS is a full history, so the recommended rule (a) includes every account the client ever used: omitting an account's history would hide movements. The alternative (b) includes only accounts holding money at the as-at date plus accounts with activity in the statement period, which keeps more clients on the single-account layout but drops old accounts' movements from the document. Recommendation (a), subject to the RG-2 attorney check. The SoA keeps the period rule (held at `periodEnd` or activity from `periodStart` to `periodEnd`) whatever FD-16 says.
- **Two or more included** → the block keeps every legacy key with firm-wide values and adds the multi-account keys:

| Key | Single account (unchanged) | Two or more accounts |
|---|---|---|
| `trust.multi_account` | absent | `"yes"` |
| `trust.account_count` | absent | N |
| `trust.accounts[]` | absent | per account: `account_label` (`name · ••••1234`), `opening_balance`, `closing_balance` (general), `invested_balance`, `total_held` |
| `trust.account_name` (CTS) | the account's name | "{N} trust accounts" |
| `trust.opening_balance`, `trust.closing_balance` | the account's | sums |
| `trust.lines[]` (CTS), `trust.deposits[]`, `trust.payments[]` (SoA) | the account's rows | every included account's rows, ordered by account (display order) then date; each row gains `accountLabel`; `runningBalance` (CTS) is per account |
| `trust.invested.*` | the account's s86(4) block | sums; `interest_entries[]` merged with `accountLabel` |
| `trust.total_held` | absent (template computes nothing) | general + invested, firm-wide |
| `summary.trust_balance_held` (SoA) | as today | firm-wide |

The shipped `statement-of-account.json` and `client-trust-statement.json` wrap their existing trust content in `conditionalBlock {fieldKey: "trust.multi_account", operator: "isEmpty"}` and add a sibling `conditionalBlock {… "isNotEmpty"}` holding: the heading, a `loopTable` over `trust.accounts` (Account · Opening balance · General balance · Invested (section 86(4)) · Total held in trust), a total line, and the movement `loopTable`s with an **Account** first column. A false `conditionalBlock` emits zero bytes and a true one emits only its children (`TiptapRenderer.java:216-228`), so the HTML for a client with one included account does not change. `VariableMetadataRegistry` (`:239-260`) and the SoA `FORMAT_HINTS` (`:74-101`) gain the new keys (`trust.accounts.*` currency, `trust.total_held` currency). The body change is a legal-za pack bump (v16 → v17, or v18 if Phase 94's v17 lands first) with ADR-356 reconcile entries; tenant-edited templates are left alone and, for a multi-account client, print the legacy keys with firm-wide totals and every account's lines.

### 20.3.7 Tenant boundary and paging

- Every new or changed endpoint resolves ids inside the caller's schema; another tenant's account, client, matter, transaction or investment id is **404**, never data, never 403 (403 is reserved for a missing capability or the module off). Integration tests per endpoint (§20.8.5) create the object in tenant B and call from tenant A.
- `TrustPrimaryLock` keys on `current_schema()`, so one tenant's primary change never waits on another's.
- Paged reads: `GET /api/trust-pending-approvals` (default 20, max 100), `GET /api/trust-investments` (house default/max), `GET /api/trust-creditors/all-accounts` rows (default 50, max 200; totals always cover every row). Unpaged by design: `GET /api/trust-accounts` (a firm has a handful of accounts), `GET /api/clients/{id}/trust-balances`, the matter `accounts` rows, `close-check` (samples capped at 5 plus counts).

### 20.3.8 E5 — MCP (slice 682B; [ADR-409](../adr/ADR-409-trust-mcp-default-account.md))

Each tool keeps the house pattern (`enablement.effectiveState()` → `McpCapabilityGuard.gatedTool(CAP_VIEW_TRUST, …)` → `McpToolAudit.emitInvoked(…)`; `ModuleNotEnabledException` → `McpError.moduleDisabled`, `ResourceNotFoundException` → `McpError.notFound`), `TrustTools.java:83-237`.

| Tool | Parameters | Behaviour | Result additions |
|---|---|---|---|
| `list_trust_accounts` (new) | `includeClosed` (optional, default **true**) | Every account in the §20.3.1.7 order; never the full number | `accounts[]`: `id`, `name`, `type`, `section` (words), `maskedNumber` (`••••1234`), `isPrimary`, `isDefault`, `status`, `openedDate`, `closedDate` |
| `get_trust_balance` | `trustAccountId` now **optional**; `customerId` optional | **With `customerId` and no account:** the client's firm-wide balances — one row per account (the §20.3.4.1 read) and totals (client balances are firm-wide, ADR-406). **With an account:** as today. **Neither:** the default account's position (bank-side figures are per account, ADR-406) | `accountUsed` {`id`, `name`, `maskedNumber`, `defaulted`}; for the client firm-wide case `trustAccountId` is null, `accounts[]` {`trustAccountId`, `name`, `maskedNumber`, `balanceMinor`, `investedMinor`} and `balanceMinor`/`investedMinor` are the sums |
| `list_trust_transactions` | `trustAccountId` now **optional** | Omitted → the default account (one account's history pages cleanly; a merged cross-account history would need a new paging contract) | `accountUsed`; `clientAccountIds[]` (every account the client has entries on, so the caller can ask again) |

With no default (no ACTIVE banking account) an omitted id returns `McpError.notFound("trust account")` with the detail "No open trust banking account". Descriptions say which account is used when the id is omitted, in the same plain style as today.

**Reproduce first:** `Math.max(page, 0)` at `TrustTools.java:200` unboxes a `required = false` `Integer`. Slice 682B's first commit is a red `TrustToolsPagingTest` (call without `page`); the fix is `page == null ? 0 : Math.max(page, 0)`. It rides along because the slice rewrites the same method body and the same test class covers it (same surface, same verify); if it is green, the item is struck with the evidence. The same method's missing `ResourceNotFoundException` catch is fixed in the same rewrite, because the slice's tenant-isolation test needs a clean `not_found` for another tenant's account id.

**Phase 94 ordering.**
- **95 before 94D:** the new `McpTrustAccountDto` and the extended DTOs are plain records like today; `McpToolContractTest` re-pins the tool set (+1). Phase 94D's annotation pass then covers them (its "23 DTOs" count becomes 24+ — note it in `tasks/phase94-ai-egress-guard.md`).
- **94D before 95:** every new or changed component carries `@EgressField`: `name`, `type`, `section`, `status`, `maskedNumber` are `EgressCategory.NONE` (the firm's own account, the number masked to four digits at source — no full number is ever in the DTO); the client-scoped rows keep the classification and `@EgressSubject` that 94D gives `McpTrustBalanceDto`. Every success path returns `McpEgressWriter.write(dto, scope)`; `McpEgressWriterCoverageTest` gains a `list_trust_accounts` fixture; the Tier-2 scanners (`McpDtoEgressClassificationTest`, `McpObjectMapperUseScanTest`, `McpEgressWriterCoverageTest`) run in the slice.
- Either way the `trust-reconciliation` skill doc in `../claude-for-legal-sa` is a follow-up PR there (call `list_trust_accounts` first instead of asking the user to paste an id).

### 20.3.9 E6 — Monthly trust-creditor position across accounts (slices 683A, 683B; [ADR-408](../adr/ADR-408-firm-wide-monthly-trust-creditor-position.md))

#### 20.3.9.1 What exists

`ClientTrustBalancesQuery` run without `trust_account_id` is already a firm-wide Rule 54.15 list (`ClientTrustBalancesQuery.java:155-224`): for each account it takes the locked `trust_monthly_lists` row for the date where one exists, otherwise the live list (`TrustMonthlyListService.liveList`); it merges people across accounts (general + invested), lists the Fund line per account and each open unidentified deposit, nets s86(3) placements to nil firm-wide (a note, not a creditor), and its summary already has `accounts[]` (source, note, money side), `creditorTotal`, `bankTotal`, `investmentAccountTotal`, `difference`, `fullyLocked` and the after-lock schedule. The aggregate money side is exactly what Rule 54.15.1 compares against: banking cashbooks + investment accounts (+ "Trust cash is not recorded in Kazi").

#### 20.3.9.2 The derived view (683A, always built)

1. **Fix the account scope.** Firm-wide, the query takes `trustAccountRepository.findAll()`, so a closed account appears in every later month as "Not locked — this account's reconciliation for the month is not complete" and `fullyLocked` is false forever. An account is in scope for `asOf` unless it provably holds nothing in that month:
   ```sql
   SELECT a.* FROM trust_accounts a
    WHERE NOT (a.closed_date IS NOT NULL AND a.closed_date < date_trunc('month', CAST(:asOf AS date)))
      AND (a.opened_date <= CAST(:asOf AS date)
           OR EXISTS (SELECT 1 FROM trust_transactions t
                       WHERE t.trust_account_id = a.id AND t.posted_at IS NOT NULL
                         AND t.transaction_date <= CAST(:asOf AS date)))
    ORDER BY a.account_name, a.id;
   ```
   A closed account is excluded only for months after the month it closed (the close guard proved it empty; writes are refused afterwards); an account is excluded before its opened date only if it has no posted entry by then (money is never dropped). This also changes the report and the Section 35 creditors part — re-pin `ClientTrustBalancesQuery` tests.
2. **Endpoint.** `GET /api/trust-creditors/all-accounts?periodEnd=` (VIEW_TRUST; `periodEnd` defaults to the last month end) returns the assembly as a typed response (§20.4.6), built by a new `FirmCreditorListService` that calls the query's firm-wide assembly (refactored to a package-visible `assembleFirmWide(LocalDate)`) inside `TrustSnapshotReads.read`.
3. **Page.** "Trust creditors, all accounts" (`$F/trust-accounting/reconciliation/all-accounts/page.tsx`, linked from Reconciliation history): a status strip per account (reconciled and locked / not locked), the comparison (trust creditors vs trust banking accounts + investment accounts, difference), the creditor rows (server-paged DataTable, ADR-395), and the after-lock schedule. Read-only; no switcher (firm-wide surface).

It is a view, not an artefact: nothing is stored and it changes if a back-dated entry lands (shown in the after-lock schedule against each locked list, exactly as the per-account lists do).

#### 20.3.9.3 The persisted firm-level list (683B — FD-1 ruled yes, 2026-11-29)

Only if the legal advisor and the founder rule that Rule 54.15.1 needs one firm-wide list per month as a formal artefact:

- `TrustMonthlyListService.lock(completed)` (`books/TrustMonthlyListService.java:236-283`), after `saveAndFlush` of the account's list, calls `FirmMonthlyListService.lockIfComplete(periodEnd, lockedBy)`.
- `lockIfComplete` takes a per-tenant advisory lock `kazi:trust-firm-list:<schema>` (so two accounts completing the same month at the same time serialise: the second waits, then sees the first's committed list under READ COMMITTED), computes the in-scope set (the §20.3.9.2 scope), and when every in-scope account has a locked list for `periodEnd` and no firm row exists, and the conditions of the next bullet hold, inserts one `trust_firm_monthly_lists` row built from **the locked lists only** (never live figures), with the frozen account set. The advisory lock plus the exists-check make a violation of `uq_trust_firm_monthly_list_period` unreachable; the UNIQUE constraint and the `difference = 0` CHECK are backstops, and reaching either would fail the completion. The hook runs inside the completing lock's transaction (as designed); HB-12 is met by ordering every predictable failure out (advisory lock → exists-check → all-locked pre-check → late-entry and difference checks → insert); an unpredictable database failure inside the shared transaction (connection loss, an engine error) fails the completion exactly as it would fail the completion's own writes — see D-231.
- **Store only when it is provably right (P-1 (a), founder 2026-11-30).** The accounts' lists lock at different times, and a back-dated entry is always accepted (ADR-382). A s86(3) placement dated in the month but posted between two accounts' locks is missing from one frozen list and present in the other, so the firm total differs; a s86(4) one balances but is counted twice. The row is therefore inserted only when no in-scope list has an after-lock adjustment **and** the difference is exactly 0, both evaluated before the insert. Otherwise nothing is stored for that month, the completion succeeds, and the page shows the live view with the reason. `lockIfComplete` never fails a completion for any predictable reason (see the bullet above and D-231).
- Audit `trust_firm_monthly_list.locked` {period_end, account_count, creditor_total}.
- Reads: `GET /api/trust-firm-monthly-lists` and `/{id}` (VIEW_TRUST). The 683A page shows "Locked {date}" and reads the frozen row when one exists.
- A completed reconciliation and a locked list are immutable (no reopen path exists at HEAD), so a firm list can never be invalidated by a per-account change; a later back-dated entry appears in the after-lock schedule. An account added to the month afterwards (an `openedDate` edited earlier) is shown as a note "Not in the locked list", never folded in.

### 20.3.10 E5 — Reports (slice 682A)

Report definitions change, so `TrustReportPackSeeder.PACK_VERSION` 4 → 5 with `RECONCILE` entries (ADR-356, `:83-90`). The `trustAccountParam` gains an `allOption` attribute (`ALL_BANKING` | `ALL_TRUST` | absent) that the picker turns into its empty-choice label.

| Slug | `trust_account_id` after | Firm-wide option | Why |
|---|---|---|---|
| `trust-receipts-payments` | optional (was required) | **"All banking accounts"**: one block per ACTIVE-or-in-period banking account, per-account totals, grand total | The auditor reads the year's journal across accounts; investment-account movements already appear as placements/returns on the funding account |
| `client-trust-balances` | optional (unchanged) | "All trust accounts" (existing mode, scope fixed §20.3.9.2) | Rule 54.15 is firm-wide |
| `trust-position` | optional (unchanged) | "All trust accounts" (existing) | — |
| `trust-interest-charges-schedule` | optional (unchanged) | "All trust accounts" (existing) | — |
| `unidentified-deposits-age-analysis` | optional (unchanged) | "All trust accounts" (existing) | — |
| `client-ledger-statement` | required | none | A ledger card is per account (Rule 54.15.2 traceability); the client-level whole is the SoA/CTS |
| `trust-reconciliation` | required | none | Reconciliation is per account (Rule 54.10); the firm summary is the E6 page |
| `investment-register` | required | none (FD-7) | Per funding account; the Investments page has "All banking accounts" for browsing |
| `section-35-data-pack` | optional (was required) | **"All trust accounts"** → firm-level pack | Rule 54.20/54.24.1 audit is firm-level |

**Firm-level Section 35 pack.** With no account, `Section35DataPackQuery.executeAll` (`:114`) emits each per-account part (receipts and payments, latest reconciliation, Fund sweeps) once per in-scope banking account under an account heading, the investments part firm-wide by section, the schedule per account (already one block per account), and the creditors part from the firm-wide `ClientTrustBalancesQuery` with a closing comparison line "Trust creditors, all accounts" against "Trust banking accounts + investment accounts" and the difference — the input to L-1. With an account, the pack is unchanged.

**Picker.** `$F/reports/[reportSlug]/actions.ts:108-124` fetches `GET /api/trust-accounts?includeClosed=true`, labels with the shared `trustAccountLabel` (§20.6.2), suffixes " (Closed)", and offers the `allOption` label as the empty choice for optional params.

### 20.3.11 RBAC per operation

| Operation | Capability | Module guard | Notes |
|---|---|---|---|
| List accounts (incl. closed), get account | `VIEW_TRUST` | yes | unchanged gate |
| Create, edit, make primary, close | `MANAGE_TRUST` + `@IdempotentTrustWrite` | yes | make-primary is new; same gate as create/close |
| Close check (preview) | `MANAGE_TRUST` | yes | It names clients with balances; it serves the close dialog only |
| Firm-wide pending approvals | `VIEW_TRUST` | yes | Seeing is not approving |
| Approve / reject | `APPROVE_TRUST_PAYMENT` + `@IdempotentTrustWrite` | yes | unchanged |
| Client trust balances | `VIEW_TRUST` | yes | same as the per-account ledger card |
| Matter trust balance (+ `accounts`) | `VIEW_TRUST` + matter view access | **no** (unchanged: zero when off) | rows empty when the module is off |
| Firm-wide investments | `VIEW_TRUST` | yes | — |
| Trust creditors, all accounts; firm monthly lists | `VIEW_TRUST` | yes | — |
| Reports | `VIEW_TRUST` + `FINANCIAL_VISIBILITY` (unchanged) | yes | — |
| Dashboard trust position / trend | `VIEW_TRUST` (unchanged) | yes | — |
| SoA / CTS trust sections | document gate + `TrustDataVisibility` (module + `VIEW_TRUST`, else "withheld") | yes | unchanged |
| MCP trust tools | `VIEW_TRUST` + `MCP_ACCESS` | yes | `list_trust_accounts` same as siblings |

## 20.4 API Surface

All endpoints are tenant-scoped through the gateway (BFF) as today. R/W = read or write. "Changed" means additive unless stated.

### 20.4.1 Account management (`TrustAccountingController`, `/api/trust-accounts`)

| Method | Path | Description | Auth | R/W |
|---|---|---|---|---|
| GET | `/api/trust-accounts?includeClosed=` | **Changed:** `includeClosed` (default false); fixed order; rows gain `isDefault`, `accountNumberLast4`, `closedDate` | `VIEW_TRUST` | R |
| GET | `/api/trust-accounts/{id}` | Unchanged (returns CLOSED too); gains `isDefault`, `accountNumberLast4` | `VIEW_TRUST` | R |
| POST | `/api/trust-accounts` | **Changed:** `isPrimary` default rule; 409 `PRIMARY_EXISTS`; 400 for INVESTMENT + primary | `MANAGE_TRUST` + idempotent | W |
| PUT | `/api/trust-accounts/{id}` | **Changed:** accepts `openedDate` (bounded) | `MANAGE_TRUST` + idempotent | W |
| POST | `/api/trust-accounts/{id}/make-primary` | **New:** move the primary flag | `MANAGE_TRUST` + idempotent | W |
| GET | `/api/trust-accounts/{id}/close-check` | **New:** the close guard's blockers, no change made | `MANAGE_TRUST` | R |
| POST | `/api/trust-accounts/{id}/close` | **Changed:** stricter guard, 409 `CLOSE_BLOCKED` / `PRIMARY_NEEDS_SUCCESSOR`, clears primary, may promote | `MANAGE_TRUST` + idempotent | W |

`POST /api/trust-accounts/{id}/make-primary`

```json
// request (expectedPrimaryId: the primary the user was looking at; null = "there was none")
{ "expectedPrimaryId": "6f1d…" }
// 200 — the new primary (TrustAccountResponse, abbreviated)
{ "id": "a42c…", "accountName": "Mathebula & Partners Trust Account 2", "accountType": "GENERAL",
  "accountNumberLast4": "4821", "isPrimary": true, "isDefault": true, "status": "ACTIVE" }
// 409 — stale view
{ "type": "about:blank", "title": "The primary account has changed", "status": 409,
  "detail": "Someone else changed the primary trust account. Reload to see the current primary.",
  "code": "PRIMARY_CHANGED" }
```

`GET /api/trust-accounts/{id}/close-check` and the 409 body of `POST …/close`

```json
{ "canClose": false,
  "wasPrimary": true,
  "successor": { "required": false, "promotes": { "id": "a42c…", "label": "Trust Account 2 · ••••4821" } },
  "blockers": [
    { "kind": "CLIENT_BALANCES", "count": 7, "sample": ["Dlamini Holdings", "N. Khumalo", "Sithole Family Trust", "T. van Wyk", "Zulu Properties"],
      "message": "7 clients still hold money on this account: Dlamini Holdings, N. Khumalo, Sithole Family Trust, T. van Wyk, Zulu Properties and 2 more. Each client ledger must be zero." },
    { "kind": "PENDING_APPROVALS", "count": 2, "sample": [],
      "message": "2 transactions on this account are awaiting approval. Approve or reject them first." } ],
  "warnings": [ "The account's last reconciliation is for 31 October 2026. Reconcile the final month before you close it." ] }
```

The 409 ProblemDetail carries `code: "CLOSE_BLOCKED"` and the same `blockers` array as a property; `PRIMARY_NEEDS_SUCCESSOR` carries `activeBankingAccounts: n`.

### 20.4.2 Account in view and dashboard

| Method | Path | Description | Auth | R/W |
|---|---|---|---|---|
| GET | `/api/dashboard/trust-position?accountId=` | **Changed:** default by the shared rule; refs gain type, status, last4, `isDefault`; explicit CLOSED/INVESTMENT id still served (read-only) | `VIEW_TRUST` | R |
| GET | `/api/dashboard/trust-balance-trend?accountId=&months=` | **Changed:** same default and refs | `VIEW_TRUST` | R |
| GET | `/api/trust-investments?status=&basis=` | **New:** firm-wide paged investments ("All banking accounts") | `VIEW_TRUST` | R |

### 20.4.3 Approvals

| Method | Path | Description | Auth | R/W |
|---|---|---|---|---|
| GET | `/api/trust-pending-approvals?page=&size=&sort=` | **New:** every AWAITING_APPROVAL transaction, with its account. As built (680A, D-100): `transaction` is the unchanged `TrustTransactionResponse` (`clientId`, `matterId`, no names); `clientName`, `matterName`, `recordedByName`, `firstApprovedBy`, `firstApprovedByName` stand beside it, not as in the sample below; `sort` is ignored. Pinned in `wire/trust-contract.json` | `VIEW_TRUST` | R |
| GET | `/api/trust-accounts/{accountId}/pending-approvals` | Unchanged (as built, 680A: read by Transactions for its "more on other accounts" line; the dashboard tile reads the trust position) | `VIEW_TRUST` | R |
| POST | `/api/trust-transactions/{id}/approve` · `/reject` | Unchanged | `APPROVE_TRUST_PAYMENT` + idempotent | W |

```json
// GET /api/trust-pending-approvals?page=0&size=20 — the house page shape (as GET …/transactions)
{ "content": [
    { "transaction": { "id": "9b0e…", "transactionType": "PAYMENT", "transactionDate": "2026-11-27",
                       "amount": 18500.00, "reference": "PAY-0142", "description": "Transfer duty",
                       "clientId": "c71…", "clientName": "Dlamini Holdings",
                       "projectId": "p55…", "projectName": "Erf 1182 Sandton transfer",
                       "recordedBy": "m12…", "recordedByName": "Bob Pillay", "status": "AWAITING_APPROVAL" },
      "account": { "id": "a42c…", "accountName": "Trust Account 2", "accountNumberLast4": "4821",
                   "accountType": "GENERAL", "status": "ACTIVE", "isPrimary": false },
      "approvalMode": "DUAL",
      "firstApprovedBy": null, "firstApprovedByName": null } ],
  "page": { "number": 0, "size": 20, "totalElements": 3, "totalPages": 1 } }
```

### 20.4.4 Client and matter balances

| Method | Path | Description | Auth | R/W |
|---|---|---|---|---|
| GET | `/api/clients/{clientId}/trust-balances?asAt=&activitySince=` | **New:** per-account general + s86(4) invested + total held, firm-wide totals | `VIEW_TRUST` | R |
| GET | `/api/matters/{matterId}/trust-balance` | **Changed:** gains `accounts[]` per account × client | `VIEW_TRUST` + matter view | R |

```json
// GET /api/clients/c71…/trust-balances
{ "clientId": "c71…", "asAt": null, "currency": "ZAR",
  "accounts": [
    { "trustAccountId": "6f1d…", "accountName": "Mathebula & Partners Trust Account", "accountNumberLast4": "0937",
      "accountType": "GENERAL", "status": "ACTIVE", "isPrimary": true,
      "generalBalance": 42000.00, "investedBalance": 100000.00, "totalHeld": 142000.00,
      "lastTransactionDate": "2026-11-20" },
    { "trustAccountId": "a42c…", "accountName": "Trust Account 2", "accountNumberLast4": "4821",
      "accountType": "GENERAL", "status": "ACTIVE", "isPrimary": false,
      "generalBalance": 7500.00, "investedBalance": 0.00, "totalHeld": 7500.00,
      "lastTransactionDate": "2026-11-27" } ],
  "generalTotal": 49500.00, "investedTotal": 100000.00, "totalHeld": 149500.00, "accountsHolding": 2 }

// GET /api/matters/p55…/trust-balance (additive)
{ "matterId": "p55…", "balance": 7500.00, "currency": "ZAR",
  "accounts": [ { "trustAccountId": "a42c…", "accountName": "Trust Account 2", "accountNumberLast4": "4821",
                  "customerId": "c71…", "customerName": "Dlamini Holdings",
                  "generalBalance": 7500.00, "investedBalance": 0.00, "totalHeld": 7500.00 } ] }
```

### 20.4.5 Reports

| Method | Path | Description | Auth | R/W |
|---|---|---|---|---|
| GET/POST | existing report runner and export endpoints | **Changed definitions (pack v5):** `trust-receipts-payments` and `section-35-data-pack` accept an omitted `trust_account_id` (firm-wide); `allOption` on every `trust_account_id` param | `VIEW_TRUST` + `FINANCIAL_VISIBILITY` | R |

### 20.4.6 Firm-wide monthly position

| Method | Path | Description | Auth | R/W |
|---|---|---|---|---|
| GET | `/api/trust-creditors/all-accounts?periodEnd=&page=&size=` | **New:** "Trust creditors, all accounts" (derived) | `VIEW_TRUST` | R |
| GET | `/api/trust-firm-monthly-lists` · `/{id}` | **New:** persisted firm-level lists | `VIEW_TRUST` | R |

```json
// GET /api/trust-creditors/all-accounts?periodEnd=2026-10-31&page=0&size=50
{ "periodEnd": "2026-10-31", "fullyLocked": false,
  "accounts": [
    { "trustAccountId": "6f1d…", "label": "Mathebula & Partners Trust Account · ••••0937", "accountType": "GENERAL",
      "status": "ACTIVE", "source": "LOCKED", "note": "Locked 3 November 2026 by Alice Ndlovu",
      "monthlyListId": "ml9…", "moneySide": 512340.00, "creditorTotal": 512340.00 },
    { "trustAccountId": "a42c…", "label": "Trust Account 2 · ••••4821", "accountType": "GENERAL",
      "status": "ACTIVE", "source": "LIVE",
      "note": "Not locked — this account's reconciliation for the month is not complete",
      "monthlyListId": null, "moneySide": 7500.00, "creditorTotal": 7500.00 } ],
  "comparison": { "creditorTotal": 619840.00, "bankTotal": 519840.00, "investmentAccountTotal": 100000.00,
                  "difference": 0.00, "trustCashNote": "Trust cash is not recorded in Kazi" },
  "rows": { "content": [ { "kind": "CLIENT", "name": "Dlamini Holdings", "customerId": "c71…",
                           "generalBalance": 49500.00, "investedBalance": 100000.00, "total": 149500.00,
                           "accounts": 2 } ],
            "page": { "number": 0, "size": 50, "totalElements": 61, "totalPages": 2 } },
  "afterLock": [], "interAccountNote": null }
```

### 20.4.7 MCP tools (`VIEW_TRUST` + `MCP_ACCESS`)

| Tool | Change |
|---|---|
| `list_trust_accounts` | **New** (§20.3.8) |
| `get_trust_balance` | `trustAccountId` optional; `accountUsed`; client firm-wide rows |
| `list_trust_transactions` | `trustAccountId` optional; `accountUsed`, `clientAccountIds`; `page` NPE fixed (if red) |

### 20.4.8 Unchanged and explicitly not added

Every posting endpoint, every reconciliation, statement-line, investment-write, creditor and monthly-list endpoint keeps its path, body and gate. No "move money between accounts" endpoint (out of scope). No firm-wide transactions list (bank-side screens are per account, ADR-406). The portal API is unchanged.

## 20.5 Sequence Diagrams

### 20.5.1 Make primary — two people, one stale view (409 path)

```mermaid
sequenceDiagram
    autonumber
    actor Alice as Alice (owner)
    actor Bob as Bob (admin)
    participant FE as Settings (Next.js)
    participant API as TrustAccountingController
    participant S as TrustAccountService
    participant L as TrustPrimaryLock
    participant DB as Postgres (tenant schema)

    Note over Alice,Bob: Both see primary = A. Alice clicks "Make primary" on B, Bob on C.
    Alice->>FE: Confirm "Make Trust Account 2 primary?"
    FE->>API: POST /trust-accounts/B/make-primary {expectedPrimaryId: A}
    Bob->>FE: Confirm "Make Trust Account 3 primary?"
    FE->>API: POST /trust-accounts/C/make-primary {expectedPrimaryId: A}
    API->>S: makePrimary(B, A)
    S->>L: pg_advisory_xact_lock(kazi:trust-primary:<schema>)
    L-->>S: acquired (Alice)
    API->>S: makePrimary(C, A)
    S->>L: pg_advisory_xact_lock(...)
    Note over L: Bob's transaction waits
    S->>DB: SELECT … WHERE id = B FOR UPDATE (waits for in-flight postings on B)
    S->>DB: SELECT primary → A
    S->>DB: UPDATE A SET is_primary = false (flush)
    S->>DB: UPDATE B SET is_primary = true (uq_trust_accounts_one_primary OK)
    S->>DB: audit trust_account.primary_changed {A → B}
    S-->>API: 200 B
    Note over DB: COMMIT — advisory lock released
    L-->>S: acquired (Bob)
    S->>DB: SELECT … WHERE id = C FOR UPDATE
    S->>DB: SELECT primary → B (fresh statement snapshot)
    S-->>API: B ≠ expected A → ResourceConflictException PRIMARY_CHANGED
    API-->>FE: 409 "The primary account has changed"
    FE-->>Bob: Toast + reload list: primary is now Trust Account 2
```

If both click the **same** account, the second finds it already primary and gets 200 with no second audit row (idempotent). If an insert ever slipped past the lock, `uq_trust_accounts_one_primary` raises 23505 and the same 409 is returned — never a 500.

### 20.5.2 Posting from a client's Trust tab with an account choice

```mermaid
sequenceDiagram
    autonumber
    actor U as Bob (admin, MANAGE_TRUST)
    participant Tab as Client Trust tab (TrustBalanceCard)
    participant RA as Server actions
    participant API as Backend
    participant P as TrustPostingService

    U->>Tab: Open client "Dlamini Holdings" → Trust tab
    Tab->>RA: fetchClientTrustBalances(clientId)
    RA->>API: GET /api/clients/{id}/trust-balances
    API-->>RA: 2 accounts, totalHeld R149 500.00 (one snapshot)
    Tab-->>U: "Total held in trust R149 500.00" + one row per account
    U->>Tab: Record Deposit
    Tab-->>U: Account chooser (2 eligible ACTIVE banking accounts): default = largest holding (Trust Account)
    U->>Tab: Choose "Trust Account 2 · ••••4821"
    Tab-->>U: RecordDepositDialog — header "Into: Trust Account 2 · ••••4821"
    U->>Tab: Amount, reference → Submit
    Tab->>RA: recordDeposit(accountId = a42c…, request)
    RA->>API: POST /api/trust-accounts/a42c…/transactions/deposit (Idempotency-Key)
    API->>API: unlocked read: account ACTIVE? (existing)
    API->>P: record(draft)
    P->>P: FOR SHARE on trust_accounts a42c… → re-read status (678A, if the race reproduced) → cutover check
    P-->>API: RECORDED, posted_at
    API-->>RA: 201
    RA-->>Tab: revalidate trust-balances + ledger keys
    Tab-->>U: Row for Trust Account 2 updates, total updates
```

### 20.5.3 Firm-wide approval of a payment raised on account B

```mermaid
sequenceDiagram
    autonumber
    actor C as Bob (admin, recorder)
    actor A as Alice (owner, approver)
    participant TX as Transactions?account=B
    participant AP as Awaiting approval page
    participant API as Backend
    participant DB as Postgres

    C->>TX: Record Payment (header "From: Trust Account 2 · ••••4821")
    TX->>API: POST /api/trust-accounts/B/transactions/payment
    API->>DB: INSERT AWAITING_APPROVAL (effects 0)
    API-->>TX: 201 "Awaiting approval"
    A->>AP: Open Trust → Awaiting approval (dashboard panel "3 awaiting approval across 2 accounts")
    AP->>API: GET /api/trust-pending-approvals?page=0&size=20
    API->>DB: one REPEATABLE READ snapshot: rows ⋈ trust_accounts + COUNT
    API-->>AP: row {account: Trust Account 2 ••••4821, approvalMode SINGLE, recordedBy Bob}
    AP-->>A: Approve enabled (Alice ≠ recorder, has APPROVE_TRUST_PAYMENT)
    A->>AP: Approve
    AP->>API: POST /api/trust-transactions/{id}/approve (Idempotency-Key)
    API->>DB: SELECT … FOR UPDATE txn, status AWAITING_APPROVAL ✓, account B rules (single mode)
    API->>DB: postOnApproval → FOR SHARE on B → posted_at
    API-->>AP: 200 APPROVED
    AP-->>A: Row leaves the list, count 2
    Note over A,API: A second click (or a second tab) gets the replayed response (same key) or 400 "must be in AWAITING_APPROVAL" (new key)
```

### 20.5.4 Statement of Account for a client with money on two accounts

```mermaid
sequenceDiagram
    autonumber
    participant G as DocumentGenerationService
    participant SB as StatementOfAccountContextBuilder
    participant SR as TrustSnapshotReads (REQUIRES_NEW, RR, read-only)
    participant CB as ClientTrustBalancesService
    participant LS as ClientLedgerService
    participant R as TiptapRenderer

    G->>SB: build(customer, periodStart, periodEnd)
    SB->>SB: TrustDataVisibility (module + VIEW_TRUST) else "withheld"
    SB->>SR: read(() -> readTrustBlock(...))
    SR->>CB: read(client, asAt = periodEnd, activitySince = periodStart)
    CB-->>SR: A: R142 000 held, B: R7 500 held → both included
    loop each included account (display order)
        SR->>LS: getClientLedgerStatement(client, account, periodStart, periodEnd)
        SR->>LS: getClientInvestedStatement(client, account, …)
    end
    SR-->>SB: TrustBlock {multi_account: yes, accounts[2], deposits/payments merged with accountLabel, totals}
    SB-->>G: context
    G->>R: render(statement-of-account.json, context)
    R->>R: conditionalBlock(trust.multi_account isEmpty) → false, 0 bytes
    R->>R: conditionalBlock(trust.multi_account isNotEmpty) → accounts table, total line, movements with Account column
    R-->>G: HTML → PDF
```

## 20.6 Additional Concerns

### 20.6.1 Firm-wide vs per-account surfaces — the table the frontend follows ([ADR-406](../adr/ADR-406-firm-wide-vs-per-account-trust-surfaces.md))

The rule: **a surface about the bank is per account; a surface about a client, an approval or the firm's books as a whole is firm-wide and names the account on every row.** Bank reconciliation, the cashbook and the per-account monthly list are per account (Rule 54.10); client balances and the trust-creditor comparison are per client, firm-wide (Rule 54.15); the audit is firm-level (Rules 54.20, 54.24.1).

| Surface | Scope | Switcher `kind` | Account shown as |
|---|---|---|---|
| Trust dashboard — tiles, recent transactions, trend | per account | `banking` | header chip |
| Trust dashboard — integrity card, Active Clients, Open statements | firm-wide (unchanged) | — | per flag / per row; flags deep-link `?account=` |
| Trust dashboard — "Awaiting approval" panel | firm-wide (new) | — | Account column |
| Awaiting approval page `$F/trust-accounting/approvals` | firm-wide (new) | — | Account column |
| Transactions (incl. its status filter) | per account | `banking` | chip; "N more awaiting approval on other accounts" link when the filter is "Awaiting approval" |
| Client ledgers list, client ledger card, Print Statement | per account | `banking` | chip |
| Investments | per funding account, or "All banking accounts" | `investment-funding` | chip; Funding account column in "All" |
| Other creditors (Fund ledger, unidentified deposits, interest memos, list markers) | per account | `any` | chip |
| Reconciliation history and wizard | per account | `any` | chip; wizard switcher replaces the `<select>` |
| Monthly list detail `reconciliation/lists/[listId]` | per account (implied by the list) | — | chip (no switcher) |
| Trust creditors, all accounts (E6) | firm-wide | — | status strip per account |
| Reports | per report (§20.3.10) | picker | shared label |
| Client hero tile, client Trust tab, matter Trust tab | firm-wide with per-account rows | — | one row per account; quick actions choose |
| Posting dialogs | the page's account (read-only) or the Trust tab's choice | — | "Into / From / On" line |
| Home widget | default account + firm-wide approvals count | — | chip |
| Settings → Fees & trust → Trust accounting | every account (management) | — | list rows |
| SoA, CTS | firm-wide, a row per account | — | account label per row |
| Portal | unchanged, merged per matter (A4) | — | none |
| MCP | per account with a stated default; client balance firm-wide | — | `accountUsed` |
| Disbursement link picker, take-on picker | unchanged (already multi-account) | — | as today |

### 20.6.2 The resolver, the label and the switcher contract ([ADR-405](../adr/ADR-405-trust-account-in-view.md))

```ts
// frontend/lib/trust/account-label.ts (new) — the one A5 label; the reports picker moves to it
export function trustAccountLabel(a: { accountName: string; accountNumberLast4?: string | null }): string {
  return a.accountNumberLast4 ? `${a.accountName} · ••••${a.accountNumberLast4}` : a.accountName;
}

// frontend/lib/trust/resolve-trust-account.ts (new) — replaces every `isPrimary ?? [0]`
export type TrustAccountKind = "banking" | "investment-funding" | "any";
export type AccountNotice =
  | { kind: "unavailable"; requestedId: string }      // unknown, another tenant's, or wrong type for the screen
  | { kind: "closed" };                                // closed: shown read-only
export interface ResolvedTrustAccount {
  account: TrustAccountOption | null;    // as built (679A, D-48): no full account number; null = "All banking accounts" (investment-funding) or no eligible account
  scope: "account" | "all" | "none";
  readOnly: boolean;                     // true for a CLOSED account in view
  eligible: TrustAccountOption[];        // what the switcher lists (ACTIVE; + CLOSED when showClosed)
  notice: AccountNotice | null;
  hasClosed: boolean;                    // as built (679A, D-47): the kind has a closed account, so the toggle shows
  showClosed: boolean;
}
export function resolveTrustAccount(
  accounts: TrustAccount[],                                  // GET /api/trust-accounts?includeClosed=true
  searchParams: { account?: string | string[]; closed?: string },
  opts: { kind: TrustAccountKind },
): ResolvedTrustAccount;
```

Rules, in order:
1. `kind` filter: `banking` and `investment-funding` → GENERAL, SECTION_86; `any` → every type.
2. `account=all` with `investment-funding` → `scope: "all"`.
3. A requested id that is in the list and passes the kind filter → that account; CLOSED → `readOnly: true`, `notice: closed`.
4. A requested id that is missing (unknown, another tenant's — the list never contains it) or fails the kind filter → the default, `notice: unavailable`.
5. No id → the row with `isDefault` (backend rule, §20.3.2); under `any` with no banking default, the first ACTIVE row of the list order; none → `scope: "none"` (empty state).

`TrustAccountSwitcher` (`$C/trust/TrustAccountSwitcher.tsx`, client component):

| Prop | Type | Contract |
|---|---|---|
| `resolved` | `ResolvedTrustAccount` | from the server component; the switcher never resolves on its own |
| `allOption` | `boolean` | shows "All banking accounts" (Investments only) |
| `paramsToDrop` | `string[]` | account-scoped params removed on switch (default `["page", "statementId", "reconciliationId", "investmentId"]`) |
| `confirmSwitch` | `() => boolean` (optional) | the reconciliation wizard asks before discarding a draft |

Behaviour: a shadcn `Select` labelled "Trust account"; each option shows `trustAccountLabel`, a type badge, "Primary" and, for closed accounts, "Closed"; a "Show closed accounts" toggle adds CLOSED rows (`closed=1` in the URL); hidden when exactly one account is eligible and none is closed-in-view; selection does `router.replace` with the merged search params. As built (679B, D-99): before it navigates the switcher announces the switch (`lib/trust/account-switch-event.ts`), so a screen drops anything it still has waiting. `TrustAccountChip` (`$C/trust/TrustAccountChip.tsx`) renders the label, "Closed" when read-only, and sits in every per-account page header whether or not the switcher is visible. `AccountNotice` renders the fallback or read-only notice as an inline `Alert` above the content.

### 20.6.3 URL, deep-link and ineligible-id rules

1. The parameter is `account` (UUID; `all` on Investments). An absent parameter means "the default"; the URL is not rewritten, the chip says which account it is.
2. Server components read it (`const sp = await searchParams` — Next 16), fetch `GET /api/trust-accounts?includeClosed=true` once, resolve, and pass `accountId` down. **Server actions never read the URL**: every action takes `accountId` as an argument, so a stale tab cannot post to an account the user no longer sees.
3. Every link between trust screens carries `?account=` through one helper `trustHref(slug, path, accountId, params?)` (`frontend/lib/trust/trust-href.ts`): ledger list → card, reconciliation row → monthly list, dashboard tiles → pages, integrity flag → the flagged account's page, approvals row → `transactions?account=…&status=AWAITING_APPROVAL`, E6 status strip → `reconciliation?account=…`, Trust tab row → ledger card. (As built, 679B, D-85: a transaction → ledger card link never existed and none was added.)
4. SWR keys and server-fetch cache tags include the account id, so back/forward and switching never show the previous account's data.
5. Switching keeps account-independent filters (`dateFrom`, `dateTo`, `type`, `status`, `ledger`, `search`, `clientId`) and drops account-scoped ones (`paramsToDrop`).

| Endpoint / screen | Unknown or another tenant's id | CLOSED id | INVESTMENT id on a banking-only use |
|---|---|---|---|
| Bank-side pages (frontend, `banking` kind) | default + "unavailable" notice | read-only + "closed" notice; posting actions hidden | default + "unavailable" notice |
| Pages of `any` kind | default + notice | read-only + notice | allowed |
| `GET /api/dashboard/trust-position`, `…/trust-balance-trend` | 404 | 200 (read-only use) | 200 |
| Per-account reads (transactions, client ledgers, monthly lists, reconciliations, investments, creditors) | 404 | 200 (unchanged) | 200 (unchanged) |
| Posting endpoints | 404 | 400 "Trust account is closed" (unchanged; also under the lock if FD-14 = yes, §20.3.1.6) | existing type refusals (unchanged) |
| `make-primary` | 404 | 400 "A closed account can't be primary" | 400 "Investment accounts can't be primary" |
| `close-check`, `close` | 404 | 400 "Account is already closed" | allowed (investment accounts close with the same guard) |
| MCP tools | `not_found` | served, `status: "CLOSED"` in the result | served |

### 20.6.4 Posting dialogs name the account

`RecordDepositDialog`, `RecordPaymentDialog`, `RecordTransferDialog`, `RecordFeeTransferDialog`, `RecordRefundDialog`, `PlaceInvestmentDialog`, `RecordFromStatementDialog` (and `AllocateUnidentifiedDialog`, `PayToFundDialog`, `WithdrawInvestmentDialog` for consistency) take `account: { id, accountName, accountNumberLast4 }` instead of a bare `accountId`, and render one line under the title: **"Into: {label}"** (deposit), **"From: {label}"** (payment, refund, fee transfer, placement funding, pay to the Fund), **"On: {label}"** (client-to-client transfer, record from statement, allocate an unidentified deposit, withdraw an investment). "On" exists because a transfer between two clients and a statement-line entry move money neither into nor out of the account. The line is text, never an input: a dialog cannot change the account it was opened for. A dialog opened from the Trust tab gets the account the user chose in the chooser.

### 20.6.5 Home widget

The lighter form is chosen ([ADR-406](../adr/ADR-406-firm-wide-vs-per-account-trust-surfaces.md)): the widget keeps showing the **default** account's position (one `GET /api/dashboard/trust-position` call, as today), adds the header chip, replaces "Awaiting approval" with the **firm-wide** count ("Awaiting approval (all accounts)", from `GET /api/trust-pending-approvals?size=1` → `totalElements`, linking to the approvals page), and replaces "Primary of N trust accounts" with "1 of N trust accounts · Open the trust dashboard to switch" (a link). A switcher would put account state on the home route beside unrelated widgets; a list would cost one position read per account on every home load. Other accounts' balance problems are already on the trust dashboard's firm-wide integrity card. As built (680A): Home makes two trust reads, the position and the firm-wide count; the count shows "—" when its read is absent or fails.

### 20.6.6 MCP and the Phase 94 egress guard

Covered in §20.3.8. The only Phase 94 coupling outside MCP is numbering: the tenant migration (V40 vs V41) and the legal-za template pack version (v17 vs v18) are taken as next free at build. No route A skill changes; `ComplianceDataCollectorService` keeps reading ACTIVE accounts.

### 20.6.7 Security

- **Masking.** Every new surface (switcher, chip, dialogs, approvals, client balances, statements, E6, MCP) shows `••••last4` only. `TrustAccountResponse.accountNumber` (full) already reaches every `VIEW_TRUST` member today; this phase does not widen it and adds `accountNumberLast4` so no new code needs the full number. Narrowing the full number to the Settings edit form is a separate change (residual, §20.10 X4).
- **Close check names clients.** It is gated `MANAGE_TRUST`, like the close it previews; the same names are visible to `VIEW_TRUST` on the client-ledgers list, so nothing new is disclosed.
- **Primary lock.** A 64-bit key per schema; a hash collision between two tenants can only make one wait for the other's millisecond transaction, never share state.
- **Idempotency.** `make-primary` carries `@IdempotentTrustWrite` like every trust write, so a retried request replays its first response.
- **Tenant isolation.** §20.3.7; tests per endpoint in §20.8.5.

## 20.7 Database Migrations

### 20.7.1 Rules

- **Number:** the next free tenant migration at build — **V40** on `main` today (V38/V39 are the D-132/D-135 court-date fixes). If Phase 94's migration lands first it takes V40 and this one is **V41**; say which in the PR.
- No global migration. No new index for the firm-wide approvals read: `idx_trust_txn_status` (partial, `status = 'AWAITING_APPROVAL'`, `V1__baseline.sql:2229`) already serves it; `trust_accounts` has a handful of rows per tenant, so the default-rule and scope queries need no index.
- `BaselineSchemaParityTest` pins the V1 snapshot only, so it is not re-recorded; `TrustAccountingSchemaTest` (`:152`) is updated to pin the new CHECK and index and the absence of the old index.
- No tenants are in production (Phase 94 FD-1); the data fixes are for dev, e2e and demo schemas and must be safe to run on any of them.

### 20.7.2 Tenant `V40__phase95_trust_primary_active_banking.sql` (slice 678A)

```sql
-- Phase 95 (678A, ADR-404): one primary per firm among ACTIVE banking accounts.

-- 1. A closed account is never primary (today closing leaves is_primary = true).
UPDATE trust_accounts SET is_primary = false
 WHERE is_primary AND status = 'CLOSED';

-- 2. An investment account is never primary (the create default ticked it for every type, Phase 92 F-3).
UPDATE trust_accounts SET is_primary = false
 WHERE is_primary AND account_type = 'INVESTMENT';

-- 3. At most one ACTIVE banking primary: the old index allowed a primary GENERAL and a primary
--    SECTION_86 side by side. Keep the earliest opened (opened_date, id — the default rule's order).
WITH ranked AS (
  SELECT id, row_number() OVER (ORDER BY opened_date, id) AS rn
    FROM trust_accounts
   WHERE is_primary AND status = 'ACTIVE' AND account_type IN ('GENERAL', 'SECTION_86'))
UPDATE trust_accounts t SET is_primary = false
  FROM ranked r
 WHERE t.id = r.id AND r.rn > 1;

-- 4. The service decides the flag; a row inserted without it must not claim the slot.
ALTER TABLE trust_accounts ALTER COLUMN is_primary SET DEFAULT false;

-- 5. Only an ACTIVE banking account can be primary. Guarded on the current schema (V33 pattern):
--    an unscoped pg_constraint guard would skip every tenant after the first.
DO $$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint c JOIN pg_namespace n ON n.oid = c.connamespace
                  WHERE c.conname = 'chk_trust_account_primary_banking' AND n.nspname = current_schema()) THEN
    ALTER TABLE trust_accounts ADD CONSTRAINT chk_trust_account_primary_banking
      CHECK (NOT is_primary OR (status = 'ACTIVE' AND account_type IN ('GENERAL', 'SECTION_86')));
  END IF;
END $$;

-- 6. Replace the GENERAL-only, status-blind index with "at most one primary" (with step 5: at most
--    one ACTIVE banking primary).
DROP INDEX IF EXISTS idx_trust_accounts_primary_general;
CREATE UNIQUE INDEX IF NOT EXISTS uq_trust_accounts_one_primary
    ON trust_accounts (is_primary)
 WHERE is_primary;
```

Every step is idempotent (backend `CLAUDE.md`, Flyway layout): the three data `UPDATE`s are naturally idempotent (a second run finds no row to change — steps 1 and 2 match only rows still primary, step 3 only a second ranked primary), `SET DEFAULT` re-applies the same value, the CHECK is added inside a `current_schema()`-scoped `pg_constraint` guard as in `V33__phase93_trust_take_on.sql:18-107`, and the index steps use `IF EXISTS` / `IF NOT EXISTS`.

No promotion step: a firm with ACTIVE banking accounts and no primary after step 1 is served by the default rule's fallback (first ACTIVE banking by `opened_date`, `id`). Making an existing account primary is a user action (Make primary), recorded in the audit log, not a silent migration. The one automatic route is the create default (§20.3.1.2): such a firm's next new banking account defaults to primary unless the user unticks it, and the create dialog says so.

### 20.7.3 Tenant `V(next)__phase95_trust_firm_monthly_lists.sql` (slice 683B; FD-1 ruled yes, 2026-11-29)

Required: the founder ruled that a firm-wide monthly list is a required artefact (FD-1). Number: next free when 683B is built (after V40/V41).

```sql
-- Phase 95 (683B, ADR-408, L-1): one firm-wide Rule 54.15 list per month end, immutable.
CREATE TABLE IF NOT EXISTS trust_firm_monthly_lists (
    id                        uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    period_end                date          NOT NULL,
    accounts                  jsonb         NOT NULL,
    lines                     jsonb         NOT NULL,
    creditor_total            numeric(15,2) NOT NULL,
    bank_total                numeric(15,2) NOT NULL,
    investment_account_total  numeric(15,2) NOT NULL,
    difference                numeric(15,2) NOT NULL,
    locked_by                 uuid          NOT NULL REFERENCES members (id),
    locked_at                 timestamptz   NOT NULL,
    created_at                timestamptz   NOT NULL DEFAULT now(),
    CONSTRAINT uq_trust_firm_monthly_list_period UNIQUE (period_end),
    CONSTRAINT chk_trust_firm_monthly_list_month_end
        CHECK (period_end = (date_trunc('month', period_end) + interval '1 month - 1 day')::date),
    CONSTRAINT chk_trust_firm_monthly_list_balanced CHECK (difference = 0)
);
```

The month-end CHECK uses the expression of V25's `chk_trust_monthly_list_month_end` (`V25__phase92_trust_monthly_lists.sql:40-41`), renamed `chk_trust_firm_monthly_list_month_end`.

Idempotent as the house requires: the constraints are declared inline, so they are created with the table and `CREATE TABLE IF NOT EXISTS` guards them all (the `V34__phase93_client_take_on_fica.sql:29-66` pattern); any constraint or index added to the table afterwards goes in a `current_schema()`-scoped `DO $$` guard or uses `IF NOT EXISTS`, as in V40.

## 20.8 Implementation Guidance

### 20.8.1 Backend changes (file → change)

| File | Change | Slice |
|---|---|---|
| `db/migration/tenant/V40__phase95_trust_primary_active_banking.sql` | New (§20.7.2) | 678A |
| `$T/TrustAccount.java` | `setOpenedDate`, `close(LocalDate)` (clears primary), `isBanking()`; `setPrimary` public → package-private, used only by the service | 678A |
| `$T/TrustAccountRepository.java` | `findPrimary()`, `existsPrimary()`, `findActiveBankingOrdered()`, `findStatus(id)` (JPQL scalar), `findAllOrdered(includeClosed)` (`findByAccountTypeAndPrimaryTrue` stays until 681B) | 678A |
| `$T/TrustAccountLabels.java` (new) | `maskedLast4(String)`, `label(TrustAccount)` — the one masking rule (§20.3.1.7) | 678A |
| `$T/TrustPrimaryLock.java` | New advisory lock helper | 678A |
| `$T/TrustAccountDefaults.java` | New default rule | 678A |
| `$T/TrustAccountCloseGuard.java` | New blockers + `CloseCheck` record | 678A |
| `$T/TrustAccountService.java` | create default/409; `makePrimary`; update `openedDate`; close (guard, promote, successor 409); `closeCheck`; `listTrustAccounts(includeClosed)` with order, `isDefault`, `accountNumberLast4`; **delete** `getPrimaryAccount()` | 678A |
| `$T/TrustAccountingController.java` | `includeClosed`; `POST /{id}/make-primary`; `GET /{id}/close-check` | 678A |
| `$B/exception/ConstraintViolations.java` | New shared `violates(e, name)`; `TrustReconciliationService`, `TrustInterestMemoService` switch to it | 678A |
| `$T/transaction/TrustPostingService.java` | `requireOpenAccount` under the posting lock — **only if** `CloseVersusPostingRaceIntegrationTest` is red (FD-14 ruled yes) | 678A |
| `$B/dashboard/DashboardService.java`, `dashboard/dto/TrustPositionResponse.java` | Default via `TrustAccountDefaults`; richer `TrustAccountRef` | 679A |
| `$T/investment/TrustInvestmentController.java`, `TrustInvestmentService.java`, repository | `GET /api/trust-investments` | 679C |
| `$T/transaction/TrustTransactionRepository.java`, `TrustTransactionService.java`, `TrustTransactionController.java` | `findPendingApprovals`; `listPendingApprovals`; `GET /api/trust-pending-approvals`; `PendingApprovalResponse` | 680A |
| `$T/transaction/TrustLedgerQueryRepository.java` | `clientBalancesByAccount`, `matterBalancesByAccount` | 681A |
| `$T/ledger/ClientTrustBalancesService.java`, `ClientLedgerController.java` | New service; `GET /api/clients/{clientId}/trust-balances` | 681A |
| `$T/TrustAccountService.matterBalance`, `dto/MatterTrustBalanceResponse.java` | `accounts[]` in one snapshot | 681A |
| `$T/ledger/ClientTrustStatementContext.java` | Delete `statementAccountId`/`heldOn`/tie-break/`log.warn`; add `statementAccounts`; multi-account block | 681B |
| `$T/TrustAccountRepository.java` | **delete** `findByAccountTypeAndPrimaryTrue` with its last caller (`ClientTrustStatementContext.java:210`) and its mocks in `StatementOfAccountContextBuilderTest` | 681B |
| `$B/verticals/legal/statement/StatementOfAccountContextBuilder.java` | Multi-account `TrustBlock`; new `FORMAT_HINTS` | 681B |
| `$B/template/VariableMetadataRegistry.java` | New `trust.*` keys | 681B |
| `template-packs/legal-za/statement-of-account.json`, `client-trust-statement.json`, `pack.json` | Conditional multi-account content; version bump; ADR-356 reconcile entries | 681B |
| `$T/report/TrustReportPackSeeder.java` | `allOption`; R&P and Section 35 params optional; PACK_VERSION 5; RECONCILE | 682A |
| `$T/report/TrustReceiptsPaymentsQuery.java`, `Section35DataPackQuery.java` | Firm-wide modes | 682A |
| `$B/mcp/tool/TrustTools.java`, `mcp/dto/McpTrustAccountDto.java` (new), `McpTrustBalanceDto.java`, `McpTrustTransactionItem` page DTO | `list_trust_accounts`; defaults; `accountUsed`; `page` null-safe and RNF catch (AU-1) | 682B |
| `$T/report/ClientTrustBalancesQuery.java` | Scope fix (AU-2); `assembleFirmWide(LocalDate)` | 683A |
| `$T/books/FirmCreditorListService.java` (new), controller | `GET /api/trust-creditors/all-accounts` | 683A |
| `$T/books/FirmMonthlyListService.java`, `TrustFirmMonthlyList*` (new), `TrustMonthlyListService.lock` | Persisted firm list | 683B |
| `compose/seed/lib/trust.sh`, `LegalDemoDataSeeder` (untouched unless the fixture needs it) | Two-account fixture opt-in | 684A |

### 20.8.2 Frontend changes (file → change)

| File | Change | Slice |
|---|---|---|
| `frontend/lib/types/trust.ts`, `lib/schemas/trust.ts`, `lib/dashboard-types.ts` | `status`, `openedDate`, `closedDate`, `isDefault`, `accountNumberLast4` on `TrustAccount`; richer `TrustAccountRef`; `PendingApproval`, `ClientTrustBalances` types | 678B/679A |
| `$F/settings/fees/_tabs/trust-accounting.tsx` | Edit, Make primary, Close actions; "Show closed accounts"; closed rows with closed date | 678B |
| `$C/trust/EditTrustAccountDialog.tsx`, `CloseTrustAccountDialog.tsx` (new) | Edit incl. opened date; close confirm showing `close-check` | 678B |
| `$C/trust/CreateTrustAccountDialog.tsx` | `isPrimary` default = no primary exists (pre-ticked with help text "This firm has no primary trust account. This account will become the primary."; unticked when a primary exists); hidden for INVESTMENT (fixes F-3) | 678B |
| `frontend/lib/trust/account-label.ts`, `resolve-trust-account.ts`, `trust-href.ts` (new) | §20.6.2–20.6.3 | 679A |
| `$C/trust/TrustAccountSwitcher.tsx`, `TrustAccountChip.tsx`, `AccountNotice.tsx`, `TrustPageHeader.tsx` (chip + switcher, D-68) (new) | §20.6.2 | 679A |
| `$F/trust-accounting/page.tsx`, `actions.ts` | Resolver; switcher; `accountId` to dashboard endpoints | 679A |
| `$C/dashboard/trust-position-widget.tsx` | Chip; firm-wide approvals count; "1 of N" link | 679A (count: 680A) |
| `$F/trust-accounting/transactions/page.tsx`, `client-ledgers/page.tsx`, `client-ledgers/[clientId]/page.tsx`, `other-creditors/page.tsx`, `reconciliation/page.tsx`, `reconciliation/new/page.tsx` (+ their `actions.ts`) | Resolver, switcher, chip, deep links; remove every `isPrimary ?? [0]` | 679B |
| `$C/trust/Record*Dialog.tsx`, `PlaceInvestmentDialog.tsx`, `RecordFromStatementDialog.tsx`, `AllocateUnidentifiedDialog.tsx`, `PayToFundDialog.tsx`, `WithdrawInvestmentDialog.tsx` | `account` prop; "Into / From / On" line | 679B |
| `$C/trust/print-statement-button.tsx`, `TrustIntegrityCard.tsx`, `transactions-data-table.tsx`, `client-ledgers-data-table.tsx` | Carry `?account=` | 679B |
| `$F/trust-accounting/investments/page.tsx`, `InvestmentPageClient.tsx`, `actions.ts`, `$C/trust/investments-data-table.tsx` | `investment-funding` kind, "All banking accounts", Funding account column | 679C |
| `$F/trust-accounting/approvals/page.tsx` (new), `$C/trust/PendingApprovalsPanel.tsx`, `PendingApprovalsTable.tsx` (new) | Firm-wide approvals | 680A |
| `$C/trust/TrustBalanceCard.tsx` | Firm-wide headline + per-account rows; account chooser for quick actions; matter mode for every client | 681A |
| `$F/clients/[id]/hero-tiles.ts`, client hero component | Firm-wide total, "Across N accounts", breakdown; delete `primaryAccount()` | 681A |
| `$F/matters/[id]/page.tsx` | Pass the matter's clients, not `customers[0]` | 681A |
| `$F/reports/[reportSlug]/actions.ts`, report param picker | `includeClosed`, shared label, " (Closed)", `allOption` label | 682A |
| `$F/trust-accounting/reconciliation/all-accounts/page.tsx` (new), `$C/trust/FirmCreditorList*.tsx` (new) | E6 page | 683A |
| `frontend/e2e/tests/legal-lifecycle/trust-balanced-month.spec.ts`, `take-on.spec.ts`, `day-60-investments.spec.ts`, `helpers/seed.ts`, `helpers/legal-lifecycle.ts`; new `trust-two-accounts.spec.ts` | D-1 rewrite, B-1 removal, new spec | 684A |

### 20.8.3 Code pattern — a server component with the account in view (annotated)

```tsx
// $F/trust-accounting/transactions/page.tsx (shape only)
export default async function TransactionsPage({ params, searchParams }: PageProps) {
  const { slug } = await params;
  const sp = await searchParams;                                     // Next 16: a Promise
  const accounts = await fetchTrustAccounts({ includeClosed: true }); // one list for resolver + switcher
  const resolved = resolveTrustAccount(accounts, sp, { kind: "banking" });
  if (resolved.scope === "none") return <NoBankingAccountEmptyState slug={slug} />;
  const account = resolved.account!;
  const page = await fetchTransactions(account.id, filtersFrom(sp)); // server action takes the id, never the URL
  return (
    <TrustPageHeader title="Transactions" chip={<TrustAccountChip account={account} readOnly={resolved.readOnly} />}
                     switcher={<TrustAccountSwitcher resolved={resolved} />} />
    // AccountNotice when resolved.notice; Record buttons only when !resolved.readOnly;
    // dialogs get account={account}; row links use trustHref(slug, "client-ledgers/…", account.id)
  );
}
```

### 20.8.4 Code pattern — guards that keep the rules true

- **Scan test** `TrustPrimaryWritersScanTest` (Tier-2, `architecture/**`): `TrustAccount.setPrimary` is called only from `TrustAccountService.createTrustAccount`, `makePrimary` and `closeTrustAccount`, each of which calls `TrustPrimaryLock.acquire()` first.
- **Frontend scan** `no-primary-fallback.test.ts` (pattern of `no-terminology-remnants.test.ts`), run over each file's whole text (so a fallback split across lines is caught) under `app/(app)/org/[slug]/trust-accounting/`, `components/trust/`, `components/dashboard/`, `app/(app)/org/[slug]/clients/`, `app/(app)/org/[slug]/matters/`. It fails on:
  - `/\?\?\s*[\w.?]+\[0\]/` — `?? accounts[0]`, `?? banking[0]`, `?? accts[0]`, and the multi-line `??\n    accounts?.[0]?.id` in `TrustBalanceCard.tsx:83-84`;
  - `/isPrimary\b[^;\n]*\)(\?\.\w+)?\s*\?\?/` — a `find(… isPrimary …)` (optionally `?.id`) followed by `??`, which catches `TrustBalanceCard.tsx:83` (`…isPrimary && a.status === "ACTIVE")?.id ??`) and `hero-tiles.ts:69`. The closing-paren anchor is deliberate: the looser `/isPrimary\b[^;\n]*\?\?/` also matches the legitimate `isPrimary: values.isPrimary ?? false` in `CreateTrustAccountDialog.tsx:116`;
  - `/primaryAccount\(/`.

  As built (679B, D-70): the second regex leaves out a literal after `??` (two legitimate 678A lines), and the scan also covers `||`, `.at(0)`, `filter(… isPrimary …)[0]` and predicates over several lines; see the test for the exact patterns. `investments/page.tsx` was converted in 679A (M-2) and was never on the allow-list.

  At HEAD these match the eleven copies (eight bank-side pages, `reconciliation/new/page.tsx:276`, `TrustBalanceCard.tsx:83-84`, `hero-tiles.ts:68-74`) and nothing else. The scan lands in 679B with an explicit allow-list (file paths, each with the slice that removes it) that shrinks to empty:

  | After slice | Allow-list |
  |---|---|
  | 679B | `app/(app)/org/[slug]/trust-accounting/investments/page.tsx` (until 679C), `components/trust/TrustBalanceCard.tsx` and `app/(app)/org/[slug]/clients/[id]/hero-tiles.ts` (until 681A) |
  | 679C | `components/trust/TrustBalanceCard.tsx`, `app/(app)/org/[slug]/clients/[id]/hero-tiles.ts` (until 681A) |
  | 681A onward | empty |

  The test also fails when an allow-listed file no longer matches, so the list cannot go stale.
- **Dialog contract test**: every `Record*Dialog` / investment / unidentified dialog renders "Into:", "From:" or "On:" with the label it was given.

### 20.8.5 Testing strategy

Backend tests are integration tests on the embedded Postgres harness (no Testcontainers); "isolation" means the object is created in tenant B and requested from tenant A.

| Test | Kind | Proves | Slice |
|---|---|---|---|
| `TrustAccountingSchemaTest` (updated) | schema | CHECK and `uq_trust_accounts_one_primary` exist; `idx_trust_accounts_primary_general` gone; default false | 678A |
| `V40DataFixIntegrationTest` | migration | closed and investment primaries cleared; two ACTIVE banking primaries → earliest kept | 678A |
| `TrustAccountPrimaryIntegrationTest` | integration | first banking account defaults primary; second defaults not; explicit duplicate → 409 `PRIMARY_EXISTS` (not 500); INVESTMENT + primary → 400; SECTION_86 can be primary | 678A |
| `MakePrimaryRaceIntegrationTest` | concurrency (two threads, latch) | two different targets with the same `expectedPrimaryId` → one 200, one 409 `PRIMARY_CHANGED`; same target twice → both 200, one audit row; exactly one primary after; concurrent first-account creates → one primary, both 201 | 678A |
| `TrustAccountCloseGuardIntegrationTest` | integration | offsetting client balances (+R100 / −R100, sum zero) refused with both names; held investment; pending approval; draft reconciliation; open unidentified deposit; cashbook; all-clear closes and clears primary | 678A |
| `ClosePrimaryIntegrationTest` | integration | 1 other banking → promoted + audit; 2+ → 409 `PRIMARY_NEEDS_SUCCESSOR`; 0 → closed, no primary, dashboard 404 "No trust account" | 678A |
| `CloseVersusPostingRaceIntegrationTest` | concurrency, **red first** | a deposit whose status read precedes a committed close, and an approval of a payment raised before the close, are refused under the lock (or the item is struck if green; the fix ships only if FD-14 = yes) | 678A |
| `TrustAccountLabelsTest` | unit | `maskedLast4`: trimmed length > 4 → last 4; ≤ 4, blank or null → null; `label` falls back to the name | 678A |
| `OpenedDateEditIntegrationTest` | integration | earlier allowed; after first entry / after cutover / future refused with the exact words; take-on into the account then passes `ACCOUNT_OPENED_AFTER_CUTOVER` | 678A |
| `TrustAccountListIntegrationTest` | integration | `includeClosed`; fixed order; exactly one `isDefault`; closed account's reads still 200, writes 400 | 678A |
| `TrustAccountDefaultsTest` | unit | primary → it; no primary → first ACTIVE banking by opened date, id; INVESTMENT-only → empty | 678A |
| Isolation: list, get, make-primary, close-check, close | isolation | another tenant's id → 404 | 678A |
| `TrustPositionIntegrationTest`, `TrustBalanceTrendIntegrationTest` (updated) | integration | the shared default (SECTION_86 primary chosen; INVESTMENT never defaulted); explicit CLOSED id served | 679A |
| `FirmInvestmentsIntegrationTest` + isolation | integration | all funding accounts, filters, paging | 679C |
| `PendingApprovalsFirmWideIntegrationTest` + isolation | integration | a payment raised on B is listed with B; every producer type listed; dual-mode `firstApprovedBy`; approving from the id works | 680A |
| `ClientTrustBalancesIntegrationTest` + isolation | integration | per-account rows; s86(4) invested on its funding account; totals = Σ rows; parity with `getClientLedger` per account; as-at and `activitySince` | 681A |
| `MatterTrustBalanceAccountsIntegrationTest` + isolation | integration | `balance == Σ accounts.totalHeld`; matter visibility 404 kept | 681A |
| `SingleAccountStatementGoldenTest` | golden | SoA and CTS HTML for a client with one *included* account (deposits, payments, s86(4) block) byte-identical to the snapshot captured from `main` in the slice's first commit | 681B |
| `MultiAccountStatementIntegrationTest` | integration | client on A and B → both rows on SoA and CTS, totals agree with ledgers, invested per account; SoA excludes zero-and-idle-in-period accounts; CTS follows FD-16 (under (a) an old zero-balance account is included); the most-recently-used rule | 681B |
| `StatementOfAccountContextBuilderTest` tie-break tests (updated, not deleted): `buildTrustBlock_multiAccountCustomer_prefersPrimaryGeneralWhenItHasActivity` (`:1256`), `…_fallsBackToFirstWhenNoPrimaryGeneral` (`:1296`), `buildTrustBlock_primaryGeneralExistsButCustomerNeverUsedIt_fallsBackToFirstId` (`:1333`), `…_accountHoldingTheBalanceAtPeriodEndWinsOverPrimary` (`:1380`), `…_accountWhoseMoneyIsAllInvestedWinsOverClosedPrimary` (`:1421`), `…_historicalPeriodPicksTheAccountThatHeldTheMoneyThen` (`:1464`), and the `never()` verify on `findByAccountTypeAndPrimaryTrue` (`:757`) | unit (Mockito) | "prints every qualifying account" replaces "must pick the primary GENERAL"; the `findByAccountTypeAndPrimaryTrue` stubs and the `never()` verify go with the method | 681B |
| `InvestmentStatementAccountSelectionIntegrationTest` (updated, not deleted) | integration | the same change end to end on the embedded Postgres harness | 681B |
| Template pack reconcile tests (`TemplatePackSeederReconcileTest`, `LegalZaTemplateReconcileIntegrationTest`, …) | pack | version bump + sha256 chain | 681B |
| `TrustReportPackSeeder` reconcile + `ReceiptsPaymentsAllAccountsTest`, `Section35FirmLevelTest` | report | firm-wide modes; per-account output unchanged | 682A |
| `TrustToolsPagingTest` (**red first**), `TrustToolsDefaultAccountTest`, `ListTrustAccountsToolTest`, `McpToolContractTest` re-pin | MCP | NPE fixed; omitted id → default + `accountUsed`; client firm-wide; closed included and flagged; another tenant's id → `not_found` | 682B |
| `FirmCreditorListIntegrationTest` + isolation | integration | totals tie to the per-account lists; an unreconciled account flagged LIVE; a closed-before-month account excluded; `fullyLocked` | 683A |
| `FirmMonthlyListLockIntegrationTest` | concurrency | two accounts completing the same month concurrently → exactly one firm row; built from locked lists only | 683B |
| Frontend vitest (full suite) | unit | resolver (every rule incl. foreign/closed/INVESTMENT ids), label, switcher (hidden with one, closed toggle, `paramsToDrop`), each page with **two** accounts (switch, URL, notice), dialogs name the account, Trust tab chooser, approvals table button states, E6 page | 679A–683A |
| `no-primary-fallback.test.ts` | scan | no `isPrimary ?? [0]` fallback outside the allow-list (§20.8.4) | 679B (lands with an allow-list that shrinks to empty in 681A) |
| Playwright legal suites (lifecycle, depth-ii, exit-month, portal e2e) | e2e | no regression | every UI slice |
| `trust-two-accounts.spec.ts` (new) | e2e | §20.11 684A script, driven in the browser | 684A |

Existing frontend tests that mock one primary are **changed** to the two-account fixture where the page now behaves differently, not duplicated.

### 20.8.6 Hard boundaries — review checklist (every PR in the phase)

- [ ] No `isPrimary ?? [0]` / `accounts[0]` / `banking[0]` fallback left in frontend trust code outside the slice's allow-list (empty from 681A); one resolver (`no-primary-fallback.test.ts` green).
- [ ] Every posting dialog names its account ("Into / From / On").
- [ ] No posting SQL changed (`TrustPostingService` effects, `TrustLedgerQueryRepository` posting-side queries, `TrustTransactionType` untouched; the only `postedNow` change is the status re-read, and only if FD-14 = yes and the red test reproduces).
- [ ] Closed accounts are never offered for posting (switcher read-only mode hides actions; dialogs never open on a closed account; backend refuses).
- [ ] One primary among ACTIVE banking accounts, enforced in the DB (CHECK + unique index).
- [ ] No 500 on a duplicate primary (409 ProblemDetail).
- [ ] Statements for a client with one included account unchanged (golden test).
- [ ] Tenant-isolation tests present for every new or changed endpoint.
- [ ] Full `./mvnw verify` clean (via `backend/scripts/verify.sh`); frontend `pnpm lint && pnpm build && pnpm test` + `format:check` + typecheck; legal Playwright suites for UI slices.

## 20.9 Permission Model Summary

**No new capability.** The existing three trust capabilities already separate reading, recording/managing and approving, and the account-management actions belong with `MANAGE_TRUST` as create, update and close already do (`TrustAccountingController.java:44-61`). Default grants unchanged: owner and admin hold `VIEW_TRUST`, `MANAGE_TRUST`, `APPROVE_TRUST_PAYMENT`; member holds `VIEW_TRUST`. `SIGN_OFF_TRUST_TAKE_ON` is untouched.

| Capability | New or changed operations in Phase 95 |
|---|---|
| `VIEW_TRUST` | list accounts (incl. closed), dashboard with any account id, firm-wide investments, firm-wide pending approvals, client trust balances, matter trust balance `accounts` (+ matter view access), Trust creditors all accounts, firm monthly lists (conditional), MCP trust tools (+ `MCP_ACCESS`) |
| `MANAGE_TRUST` | create (new default), edit (opened date), make primary, close check, close |
| `APPROVE_TRUST_PAYMENT` | approve / reject from the firm-wide list (endpoints unchanged) |
| `VIEW_TRUST` + `FINANCIAL_VISIBILITY` | reports incl. "All banking accounts" R&P and the firm-level Section 35 pack |
| Document gates + `TrustDataVisibility` | SoA / CTS multi-account sections (unchanged gate) |

### 20.9.1 Audit events

| Event | When | Details (ids and names only) |
|---|---|---|
| `trust_account.created` (changed) | create | + `is_primary` |
| `trust_account.updated` (changed) | edit | + `opened_date_from`, `opened_date_to` when changed |
| `trust_account.primary_changed` (new) | make primary; auto-promotion on close | `from_account_id`, `from_account_name`, `to_account_id`, `to_account_name`, `reason` (`user` / `closed_previous_primary`) |
| `trust_account.closed` (changed) | close | + `was_primary` |
| `trust_firm_monthly_list.locked` (new) | last account of a month locks | `period_end`, `account_count`, `creditor_total` |

The audit event registry pin (the test that counts registered event types) moves by +2: `trust_account.primary_changed` in 678A and `trust_firm_monthly_list.locked` in 683B.

## 20.10 Cross-cutting Decisions

### X1 — Authorization: every new or changed read surface

| Surface | Gate | Status |
|---|---|---|
| Settings → Fees & trust → Trust accounting (list, Show closed accounts, Edit / Make primary / Close actions) | Tab as today; actions rendered only with `MANAGE_TRUST`; the list itself `VIEW_TRUST` | RULED |
| Close dialog preview `GET …/close-check` | `MANAGE_TRUST` — **narrower than sibling reads** (`VIEW_TRUST`) on purpose: it serves the close action only. The client names it lists are already readable with `VIEW_TRUST` on the ledgers list, so this hides nothing that matters and leaks nothing new | RULED |
| `GET /api/trust-accounts?includeClosed=true`, `GET /{id}` | `VIEW_TRUST` + module (unchanged gate) | RULED |
| Every bank-side page with `?account=` (dashboard, transactions, ledgers, investments, other creditors, reconciliation, list detail) | `VIEW_TRUST` + module (unchanged); posting/management buttons by `MANAGE_TRUST` as today | RULED |
| Dashboard endpoints with an explicit CLOSED/INVESTMENT id | `VIEW_TRUST` (unchanged); read-only use | RULED |
| `GET /api/trust-investments` (All banking accounts) | `VIEW_TRUST` + module — same as the per-account list | RULED |
| `GET /api/trust-pending-approvals`, Awaiting approval page, dashboard panel | `VIEW_TRUST` + module. **Broader than the act**: a member sees pending items they cannot approve (as they already can per account today, `TrustTransactionController.java:154`); Approve/Reject buttons render only with `APPROVE_TRUST_PAYMENT` and the server re-checks | RULED |
| Home widget firm-wide approvals count | `VIEW_TRUST` (the widget already requires it) | RULED |
| `GET /api/clients/{clientId}/trust-balances`, client hero tile, client Trust tab | `VIEW_TRUST` + module — same as the per-account ledger card (`ClientLedgerController.java:50-55`). **No client-level visibility check** exists for trust reads today; a `VIEW_TRUST` member who cannot see one of the client's matters still sees the client's total, as they already see the ledger card. Kept, flagged | RULED |
| Matter Trust tab, `GET /api/matters/{id}/trust-balance` `accounts[]` | `VIEW_TRUST` + matter view access (ADR-346), no module 403 (unchanged: zero and no rows when off). **Stricter than the client read** because it inherits the matter endpoint's gate | RULED |
| Trust tab quick-action account chooser | Rendered only with `MANAGE_TRUST` (as the quick actions are today). *As built (681A, D-132): the actions were gated by the page (`isAdmin` / `canManage`) only; actions and choosers now ask for both* | RULED |
| Trust creditors, all accounts page and endpoint | `VIEW_TRUST` + module — same as per-account monthly lists | RULED |
| Firm monthly lists (683B) | `VIEW_TRUST` + module | **RULED** — same gate as the per-account monthly lists and the all-accounts view; a frozen list is no more sensitive than its live view (FD-1 ruled yes, 2026-11-29) |
| Reports incl. "All banking accounts" R&P and firm-level Section 35 pack | `VIEW_TRUST` + `FINANCIAL_VISIBILITY` (`ReportQuery.requiredCapability`, unchanged) | RULED |
| SoA and CTS multi-account sections | Existing document gates (`GENERATE_STATEMENT_OF_ACCOUNT` for the SoA) + `TrustDataVisibility` (module + `VIEW_TRUST`, else "withheld") — no change; the new rows are inside the same trust block | RULED |
| Portal | **Unchanged.** Portal reads already sum across accounts per matter (`TrustLedgerPortalSyncService:319`) and labelling accounts is out of scope (A4), so no portal surface is new or changed | RULED |
| MCP `list_trust_accounts`, changed `get_trust_balance`, `list_trust_transactions` | `VIEW_TRUST` + `MCP_ACCESS` + enablement (`McpCapabilityGuard.gatedTool`), audited per call — same as siblings | RULED |

### X2 — Read consistency

| Figure / decision | How it is made consistent | What it prevents |
|---|---|---|
| Client firm-wide total vs per-account rows (`/trust-balances`, hero tile, Trust tab) | One query, one `TrustSnapshotReads.read`; totals summed in Java from the rows | A total that includes a deposit the rows do not (headline ≠ Σ rows) |
| Matter `balance` vs `accounts[]` | Both reads in one `TrustSnapshotReads.read`; test `balance == Σ totalHeld` | A matter tile that disagrees with its breakdown after a placement approves mid-read |
| SoA/CTS per-account rows, lines and firm-wide total | The inclusion read, every account's statement and invested block in the existing one-snapshot call (`TrustSnapshotReads`, FU-3); totals summed from the sections | A document whose total ≠ its sections, or an account included on a balance read and then printed from a later snapshot |
| Dashboard tiles (cashbook, creditors, difference, pending count, refs) | `getTrustPosition` already `REPEATABLE_READ` (`DashboardService.java:525-552`) | A false "Difference" tile |
| Firm-wide approvals page (content + count) | `@Transactional(readOnly, REPEATABLE_READ)`: Spring's two page queries on one snapshot | "Showing 3 of 2" |
| Approvals list vs the click | Not made consistent — **harmless**: approve re-checks status under the row lock and answers 400 "must be in AWAITING_APPROVAL"; the list revalidates | — |
| Trust creditors, all accounts (per-account lists + aggregate funds + difference) | `FirmCreditorListService` runs the whole assembly in one `TrustSnapshotReads.read` (the report path already runs in a read-only REPEATABLE READ transaction) | A non-zero firm difference caused by a posting between account A's and B's live list reads |
| Firm-level Section 35 pack | `ReportExportService` read-only REPEATABLE READ (unchanged) | Parts from different moments |
| Home widget (default position) + firm-wide approvals count | Two endpoints, two snapshots — **harmless**: the figures are never combined | — |
| Close check vs close | Not made consistent — **by design**: the close re-runs the guard under its locks; the preview can only be stale in the safe direction (the close refuses) | Closing on a stale "all clear" |
| `isDefault` on the list vs the dashboard default | Same rule, same tables; a primary change between the two reads shows the old default for one request — **harmless**: the URL carries the chosen account from then on | — |
| MCP `get_trust_balance` client firm-wide rows | The same one-snapshot service as the UI | A total ≠ Σ rows in an AI answer |

### X3 — User-facing wording (exact text)

One term per concept. The client's total in trust is **"Total held in trust"** = general balance + invested (section 86(4)), as ADR-379 L7 and `ledger-totals-breakdown.tsx:60-66` already say. The one deliberate exception is the two existing hero tiles, whose short tile label stays **"Trust balance"** (`hero-tiles.ts:34` client, `:35` matter); their value is the same figure.

| Where | Text |
|---|---|
| Switcher label | "Trust account" |
| Account label everywhere (switcher option, chip, dialogs, rows, reports, documents, MCP `maskedNumber`) | "{name} · ••••{last4}" (name only when `accountNumberLast4` is null — §20.3.1.7) |
| Badges | "Primary" · "Closed" · type: "General" (GENERAL), "Section 86" (SECTION_86), "Section 86(3) investment", "Section 86(4) investment" (INVESTMENT by basis) |
| Toggle | "Show closed accounts" |
| All option (Investments page, R&P report) | "All banking accounts" — GENERAL and SECTION_86 accounts |
| All option (reports already firm-wide incl. investment accounts) | "All trust accounts" |
| Fallback notice | "That trust account isn't available here. Showing {label}." |
| Closed read-only notice | "{label} is closed. Its history is read-only." |
| No banking account | Title "No open trust banking account" · body "Add one in Settings → Fees & trust → Trust accounting." |
| Dialog account line | "Into: {label}" (deposit) · "From: {label}" (payment, refund, fee transfer, placement, pay to the Fund) · "On: {label}" (client-to-client transfer, record from statement, allocate an unidentified deposit, withdraw an investment) |
| Trust tab chooser | Label "Trust account" · help "Choose the account the money goes into or comes out of." |
| Client hero tile | Label "Trust balance" · subtitle "Across {N} accounts" (N ≥ 2; with one: the account label) · breakdown rows "{label}: {amount}" |
| Trust tab headline and rows | "Total held in trust" · per row "General balance", "Invested (section 86(4))" (only when non-zero), "Total held in trust" · link "View ledger" |
| Create dialog checkbox (existing) | "Set as primary trust account" — unticked when a primary exists; ticked when none exists, with help text "This firm has no primary trust account. This account will become the primary."; hidden for investment accounts |
| 409 duplicate primary | Title "This firm already has a primary trust account" · detail "Create the account without \"Set as primary\", then use Make primary on it." |
| 409 stale primary | Title "The primary account has changed" · detail "Someone else changed the primary trust account. Reload to see the current primary." |
| 400 make-primary | "Investment accounts can't be primary." · "A closed account can't be primary." |
| Make-primary confirm | Title "Make {label} the primary account?" · body "Trust screens open on the primary account. This doesn't change where any money is posted. {current label} will no longer be primary." · button "Make primary" |
| Close confirm | Title "Close {label}?" · body (all clear) "A closed account can't take new entries. Its history stays available, read-only." · button "Close account" · blocked title "This account can't be closed yet" |
| Close blockers | `CLIENT_BALANCES` "{n} clients still hold money on this account: {names} and {k} more. Each client ledger must be zero." · `INVESTMENTS_HELD` "{n} investments placed from or held in this account haven't been withdrawn: {refs}." · `PENDING_APPROVALS` "{n} transactions on this account are awaiting approval. Approve or reject them first." · `DRAFT_RECONCILIATION` "A reconciliation for {d MMMM yyyy} is in progress. Complete or discard it first." · `UNIDENTIFIED_DEPOSITS` "{n} unidentified deposits totalling {amount} are still open. Allocate them or pay them to the Fund first." · `CASHBOOK` "The cashbook still shows {amount}. It must be zero before the account closes." |
| Close successor 409 | Title "Choose a new primary account first" · detail "This is the primary account and {n} other banking accounts are open. Make one of them primary, then close this one." |
| Close warning (not a blocker) | "The account's last reconciliation is for {d MMMM yyyy}. Reconcile the final month before you close it." |
| Auto-promotion toast | "{label} is now the primary account." |
| Edit opened-date errors | "The opened date can't be in the future." · "The account has entries from {date}. The opened date can't be after the first entry." · "The account was taken on at {date}. The opened date can't be after the take-on date." |
| Approvals page / panel | Title "Awaiting approval" · panel subtitle "{n} across {m} accounts" · columns "Date", "Account", "Type", "Client", "Matter", "Reference", "Amount", "Recorded by", "Approval" · status values "Needs approval", "Needs a second approval" · buttons "Approve", "Reject" · empty "Nothing is awaiting approval." |
| Transactions "Awaiting approval" filter link | "{n} more awaiting approval on other accounts · View all" |
| Home widget | "Awaiting approval (all accounts)" · "1 of {N} trust accounts · Open the trust dashboard to switch" |
| SoA / CTS (2+ accounts) | Heading "Trust accounts" · table columns "Account", "Opening balance", "General balance", "Invested (section 86(4))", "Total held in trust" · total line "Total held in trust, all accounts: {amount}" · movements table first column "Account" · CTS legacy `trust.account_name` "{N} trust accounts" |
| Firm-wide monthly view | Title "Trust creditors, all accounts" · strip "Reconciled and locked {date}" / "Not locked — this account's reconciliation for the month is not complete" (existing `LIVE_NOTE`) · comparison rows "Trust creditors", "Trust banking accounts", "Investment accounts", "Difference" · note "Trust cash is not recorded in Kazi" (existing) |
| Section 35 firm-level closing line | "Trust creditors, all accounts" vs "Trust banking accounts and investment accounts" · "Difference" |
| MCP descriptions | "When trustAccountId is omitted, the firm's default trust banking account is used (the primary, else the first open banking account) and the result says which in accountUsed." · client case: "…returns the client's total held in trust across every account, one row per account." |

### X4 — Fate of retired data and code

| Item | Fate | Who loses what |
|---|---|---|
| `ClientTrustStatementContext.statementAccountId`, `heldOn`, the primary-GENERAL tie-break, the "several accounts" `log.warn` | **Deleted** in 681B; replaced by `statementAccounts` (§20.3.6) | Nobody: a client with money on two accounts gains the account that was dropped; output for a client with one included account is unchanged (golden) |
| `TrustAccountService.getPrimaryAccount()` (dead) | **Deleted** in 678A | Nobody (no callers in main or test) |
| `TrustAccountRepository.findByAccountTypeAndPrimaryTrue` | **Deleted** when its last caller goes (681B; until then the statement code keeps it) | Nobody |
| `idx_trust_accounts_primary_general` | **Dropped** in V40, replaced by CHECK + `uq_trust_accounts_one_primary` | Nobody: it allowed a closed primary and a second SECTION_86 primary |
| `is_primary = true` on CLOSED and INVESTMENT rows | **Cleared** by V40; the CHECK prevents recurrence | The fact "this closed account was the primary" — kept from now on in `trust_account.closed` `was_primary`; earlier history is in the audit log's creation/update events |
| A second ACTIVE banking primary (GENERAL + SECTION_86 both primary) | **Cleared** by V40, earliest opened kept | The later account stops being the default; a user can make it primary again |
| DB default `is_primary = true` | **Changed** to false | Nobody (the service always sets it) |
| Dashboard "first ACTIVE of any type" fallback | **Replaced** by the shared rule in 679A | A firm whose only ACTIVE accounts are INVESTMENT gets the empty state instead of an investment account's dashboard (no such firm exists) |
| `TrustAccountRef(id, name, isPrimary)` | **Extended** (additive) | Nobody; wire pins re-recorded |
| The totals breakdown (`LedgerTotalsBreakdown`) on the client's Trust tab | **Kept** when the client has exactly one account row; with two or more, "View ledger" leads to it (681A, D-136) | Nobody |
| Eleven `isPrimary ?? [0]` copies, `hero-tiles.ts primaryAccount()`, `CreateTrustAccountDialog` `isPrimary: preset === undefined` | **Deleted** in 679A–681A; the scan test keeps them out | Nobody |
| Reconciliation wizard's `<select data-testid="account-select">` | **Replaced** by the switcher in 679B; e2e selectors move to the switcher's test id | Playwright specs using `account-select` are updated in the same slice |
| `fetchPendingApprovals(accountId)` frontend action (dashboard alert) | **Kept** (as built, 680A, D-110: read by Transactions; the dashboard tile reads the trust position and `fetchDashboardData` no longer calls it); the alert and home widget move to the firm-wide read | Nobody |
| `trust-balanced-month.spec.ts` D-1 ("every posting screen binds to the primary", `:10, :306, :778-837`) | **Rewritten** in 684A to "the account in view defaults to the primary; every posting dialog names its account" | The old assertion, which is now false by design |
| `take-on.spec.ts` B-1 workaround (first month's deposit and payment recorded from statement lines because no UI posts to a non-primary account, `:20-24, :379-440`) | **Removed** in 684A: the take-on still goes into non-primary G, and the first month's client deposit and payment are posted from `transactions?account=G` | The workaround; option B's statement-line coverage stays in `trust-balanced-month.spec.ts` |
| Close refusals as 400 `InvalidStateException` | **Changed** to 409 `CLOSE_BLOCKED` | No caller exists (no UI called close) |
| Full `accountNumber` on `TrustAccountResponse` for `VIEW_TRUST` | **Unchanged** (not widened, not narrowed); new surfaces use `accountNumberLast4` | Residual: narrowing it is a follow-up |
| Firm-wide `client-trust-balances` including accounts closed before the month | **Changed** by the scope fix (683A) | Nobody: those rows were always zero and "Not locked" |

### X5 — Concurrency

| Race | Enforced by | Result |
|---|---|---|
| Two make-primary requests, different targets, same stale view | `TrustPrimaryLock` (serialises) → fresh read of the primary → `expectedPrimaryId` check; `uq_trust_accounts_one_primary` backstop with constraint→409 translation | First 200; second 409 `PRIMARY_CHANGED` "The primary account has changed"; exactly one primary |
| Two make-primary requests, same target | Lock → "already primary" check | Both 200; one `primary_changed` audit row (idempotent) |
| Make-primary without `expectedPrimaryId` (no caller in this phase) | Lock | Serialised; refused with 409 `PRIMARY_CHANGED` when a primary exists (amended in 678A, D-41; was "last request wins") |
| Two creates of the firm's first banking account | Lock → `existsPrimary()` after the lock (the case row locks cannot cover: no rows yet) | First is primary, second is not; both 201 |
| Create with `isPrimary=true` racing make-primary or another create | Lock; index backstop | The second sees a primary: create → 409 `PRIMARY_EXISTS`; make-primary → stale 409 or success |
| Close vs a concurrent posting on the same account | Close: `findByIdForUpdate` (waits for every in-flight `FOR SHARE` posting lock, held to commit); posting: status re-read **under** its `FOR SHARE` lock (§20.3.1.6, if the red test reproduces and FD-14 = yes) | A posting already stamping commits first and the guard sees it (close refused if it left money); a posting that reaches its lock after the close commits is refused "Trust account is closed". Lock order: posting = client card lock → account `FOR SHARE`; close = primary lock → account `FOR UPDATE`; no cycle |
| Close vs a payment being raised (AWAITING_APPROVAL insert takes no account lock) | Not prevented — the pending row has zero effects; its later approval posts through `postedNow`, which (FD-14 = yes) refuses it on a closed account; reject still clears it; it is visible on the firm-wide list. If FD-14 = no, `approveTransaction` has no status check (`TrustTransactionService.java:913-957`) and the approval **posts on the closed account** — the logged follow-up | FD-14 = yes: no money moves on a closed account. FD-14 = no: a race window remains |
| Close vs approval of a pending item on that account | Approval's `postOnApproval` takes `FOR SHARE` → serialises with the close's `FOR UPDATE`; plus the under-lock status re-read (FD-14 = yes) | Approved first → the guard sees the money (refused); close first → approval refused (FD-14 = yes; otherwise it posts) |
| Close of the primary vs make-primary | `TrustPrimaryLock` | Second re-reads: make-primary on the now-closed account → 400 "A closed account can't be primary"; close of an account no longer primary → plain close (no promotion) |
| Close of the primary (auto-promote) vs a concurrent create of another banking account | Lock | Serialised: either the create sees the promoted primary (defaults false) or the close counts the new account (2+ others → 409 successor) |
| `openedDate` edit vs the first posting | Edit holds `findByIdForUpdate`, which waits for in-flight `FOR SHARE` postings, then reads `MIN(transaction_date)` | An in-flight entry is seen and bounds the edit. A posting **started after** the edit commits may be dated before the new opened date — accepted, because postings do not check the opened date today and this phase changes no posting rule; harmless: the opened date gates only the take-on precondition and the interest schedule |
| `openedDate` edit vs a take-on commit into the account | Both take `findByIdForUpdate` on the account (`TrustOpeningPositionService.java:180`) | Serialised: the edit after the commit is bounded by the cutover; the take-on after the edit checks the new opened date |
| Firm-wide approve double-click / two tabs | `@IdempotentTrustWrite` (same key → replayed response) + transaction row `FOR UPDATE` + status check (`TrustTransactionService.java:929-937`) | One approval; a second distinct request → 400 "Transaction must be in AWAITING_APPROVAL status to be approved"; in dual mode the same approver twice → existing "must differ from first approver" refusal |
| Per-account monthly-list lock vs make-primary on the same account | Both take the account row `FOR UPDATE`; make-primary also holds the advisory lock, which the list lock never takes | Serialised; no cycle |
| Persisted firm list (L-1): two accounts complete the same month at once | `kazi:trust-firm-list:<schema>` advisory lock + `uq_trust_firm_monthly_list_period` | Exactly one firm row, written by the second to commit from locked lists only |
| Persisted firm list vs a late reconciliation reopen | No reopen path exists (completed reconciliations and locked lists are immutable); back-dated entries go to the after-lock schedule | The firm list stands; adjustments are shown beside it |
| Account switched while a dialog is open | The dialog is bound to the account it was opened with (prop); the server action takes the id | Posts to the account the dialog names |

### Founder decisions

| # | Question | Recommendation | Type | Blocks |
|---|---|---|---|---|
| FD-1 | Does the LPC need **one firm-wide list of trust creditors each month**, compared with all the firm's trust money, as well as the per-account lists? (L-1, Rule 54.15.1) | **RULED 2026-11-29 (founder): yes, required.** Build the read-only "Trust creditors, all accounts" view (683A) and the stored, locked firm-level list (683B), about 1–1.5 days. The legal advisor was not consulted; a practising attorney confirms before release (RG-1) | legal | 683B |
| FD-2 | On client screens and statements, should a client's **trust balance** include money invested on the client's instruction (s86(4))? | **RULED 2026-11-29 (founder): as recommended.** Yes: show "Total held in trust" = general balance + invested, with both lines underneath — the Phase 92 rule (ADR-379 L7) and what the matter tile and closure check already use | product | 681A, 681B |
| FD-3 | The **clients list and matters list "Trust" column** shows general money only (Phase 92 decision). Change it to the total? | **RULED 2026-11-29 (founder): as recommended.** Leave it for this phase (it is already firm-wide, so a second account doesn't break it); a small follow-up if you want it to match the tile (~2 h) | product | — |
| FD-4 | Can a **Section 86 account be the primary** account? | **RULED 2026-11-29 (founder): as recommended.** Yes — it is a trust banking account like a general one (OL-1), and the demo firm's main account is one | product + legal | 678A |
| FD-5 | When someone **closes the primary account**: | **RULED 2026-11-29 (founder): as recommended.** One other open banking account → it becomes primary automatically; two or more → refuse and ask them to pick a new primary first; none → the firm has no primary until it opens one | product | 678A |
| FD-6 | What **stops an account being closed** besides money? | **RULED 2026-11-29 (founder): as recommended.** Block on: any client with money (each one, not the sum), held investments, **payments awaiting approval**, a **reconciliation in progress**, open unidentified deposits, a non-zero cashbook. Don't block on unmatched bank-statement lines or an unreconciled last month (warn only) | product + legal | 678A |
| FD-7 | Which **reports get an "all accounts" option**? | **RULED 2026-11-29 (founder): as recommended.** Receipts & payments ("All banking accounts") and the Section 35 pack (firm-level). Keep the reconciliation report, client ledger statement and investment register per account | product | 682A |
| FD-8 | **Home page trust widget** with several accounts: | **RULED 2026-11-29 (founder): as recommended.** Keep it on the default account with its name shown, make "Awaiting approval" count every account, and link to the trust dashboard to switch (no switcher or list on the home page) | product | 679A, 680A |
| FD-9 | Where do people **approve items from every account**? | **RULED 2026-11-29 (founder): as recommended.** A new "Awaiting approval" page plus a panel on the trust dashboard, each with an Account column. The Transactions page stays one account at a time and links to the page | product | 680A |
| FD-10 | How should a **statement for a client with money on two accounts** look? | **RULED 2026-11-29 (founder): as recommended.** One "Trust accounts" table (one row per account and a total) and the movements in one table with an Account column — not a full repeated section per account. A statement with one included account looks exactly as today | product | 681B |
| FD-11 | Which accounts belong in **"Trust creditors, all accounts" for a month**? | **RULED 2026-11-29 (founder): as recommended.** Every account open at any time in that month; an account closed before the month starts, or opened after it with no entries, is left out | legal | 683A |
| FD-12 | Should Kazi **stop two accounts having the same name**? | **RULED 2026-11-29 (founder): as recommended.** No constraint; the masked number tells them apart. Warn in the create/edit dialog when name and last four digits both match another account | product | 678B |
| FD-13 | When the AI tools are **not told which account**: | **RULED 2026-11-29 (founder): as recommended.** Client balance questions answer across every account (with a row per account); account-level questions and transaction lists use the default account and say which one | product + AI | 682B |
| FD-14 | If a test proves a posting or an approval can land on a trust account that was just closed, may slice 678A re-check the account's status inside the posting lock? It refuses with the existing "Trust account is closed" wording; no ledger or cashbook SQL changes. | **RULED 2026-11-29 (founder): as recommended.** Yes. Approving a payment (`approveTransaction`, `TrustTransactionService.java:913-957`) never checks whether the account is closed, so a payment raised before the close can post after it; the record screens check only before the lock is taken. The re-check is one status read inside the existing posting lock (§20.3.1.6). If no, 678A ships the close guard without it and the race is logged as a follow-up | product | 678A |
| FD-15 | Should investment accounts appear in the account switcher on Other creditors and Reconciliation? (Requirements assumption A2 said no.) | **RULED 2026-11-29 (founder): as recommended.** Yes: each investment account is reconciled to its own bank statement and has its own Fund ledger (ADR-379), and the reconciliation wizard already offers them (`reconciliation/new/page.tsx:763-769`). If no, those two screens list banking accounts only (C7) | product | 679B |
| FD-16 | Should the Client Trust Statement list a trust account where the client now has nothing but used it in the past? | **RULED 2026-11-29 (founder): as recommended.** (a) Every account the client ever used — a complete history, but the layout changes for such a client (a second section for an old, empty account); or (b) only accounts holding money at the as-at date plus accounts with activity in the statement period. **Recommend (a)**: a CTS is a full history, and leaving out an account's history hides movements. The wording needs the attorney check (RG-2). The Statement of Account keeps its period rule either way (§20.3.6) | product + legal | 681B |

### Authorised ride-alongs (need founder OK)

Root `CLAUDE.md` §7: more than one fix in one PR needs the founder's explicit authorisation. The orchestrator asks for each row before its slice starts; if refused, the "If not authorised" column is the fallback.

| # | Slice | What rides along | Why it rides along | If not authorised | Recommendation |
|---|---|---|---|---|---|
| AU-1 | 682B | `list_trust_transactions`: the `page` null-pointer (`Math.max(page, 0)` on an optional `Integer`, `TrustTools.java:200`) and the missing `ResourceNotFoundException` catch in the same method. Reproduce first: a red `TrustToolsPagingTest`; if green, the NPE item is struck with the evidence | The slice rewrites that method body (optional `trustAccountId`, `accountUsed`), the same test class covers it, and the slice's tenant-isolation test needs a clean `not_found` for another tenant's account id | Own PR after 682B: +1 backend verify (≈ 90 min); 682B's isolation test asserts today's error shape until then | **Authorised 2026-11-29 (founder).** |
| AU-2 | 683A | Account-scope fix in `ClientTrustBalancesQuery` (firm-wide it reads every account ever opened). **This changes the existing `client-trust-balances` report and the Section 35 creditors output for firms with closed accounts:** accounts closed before the month drop out of the list, and `fullyLocked` can become true where today it never can | The new "Trust creditors, all accounts" view is built on the same assembly; shipping the view without the fix shows every closed account as "Not locked" forever, and the report and view would disagree if only one were fixed | Fix as its own PR before 683A: +1 backend verify (≈ 90 min) | **Authorised 2026-11-29 (founder).** (the removed rows are always zero) |
| AU-3 | 678A | Close refusals change from 400 `InvalidStateException` to 409 `CLOSE_BLOCKED` with a `blockers` list (C9) — an API contract change | The new close guard returns several named blockers that the Settings close dialog (678B) shows; no frontend or MCP caller of close exists today, so nothing depends on the 400 | Keep 400 with the blockers in the detail text: the dialog parses text, and the `close-check` preview carries the structured list | **Authorised 2026-11-29 (founder).** |

### Release gates

| # | Gate | Affects |
|---|---|---|
| RG-1 | A practising attorney confirms the L-1 ruling and the firm-wide monthly view's wording before release to a real firm — release gate, not build blocker | 683A, 683B |
| RG-2 | A practising attorney confirms the close guard (FD-6), the multi-account statement layout (FD-10) wording and the Client Trust Statement inclusion rule (FD-16) | 678B, 681B |

## 20.11 Capability Slices

> **Re-cut 2026-11-30 (founder):** 678B is merged into 678A and 679C into 679A; E2E-LEGAL runs at stage checkpoints only. Order: `678A → 679A → 679B → 680A → 681A → 681B → 682A → 682B → 683A → 683B → 684A` (11 slices, 9 verifies). Phase 95 runs before Phase 94. [`tasks/phase95-multiple-trust-accounts.md`](../tasks/phase95-multiple-trust-accounts.md) governs; wherever this document or an ADR says 678B or 679C, read 678A or 679A.

Seven epics, **678–684**, one per requirement epic E1–E7, cut into **13 slices** by verify cost: one PR per slice; backend and frontend together where they close one gap; a frontend-only slice where no backend changes. **Full backend verifies: 10** (678A, 679A, 679C, 680A, 681A, 681B, 682A, 682B, 683A, 683B). No backend verify: 678B, 679B, 684A (684A runs BE-VERIFY once on `main` as an exit regression — a gate run, not a slice verify).

**Build order:** `678A → 678B → 679A → 679B → 679C → 680A → 681A → 681B → 682A → 682B → 683A → 683B → 684A`

**Gates for every slice:** backend → `backend/scripts/verify.sh` (full `./mvnw verify`, never `-Dtest`), with the heavy-jobs lock; frontend → `pnpm lint && pnpm build && pnpm test` (full vitest) + `pnpm format:check` + typecheck; review pass (CodeRabbit, else two Opus reviewers) reading the diff; verify markers; observed PASS evidence (browser → backend log → DB/Mailpit/file) for behaviour claims; **PW** = legal Playwright suites (lifecycle, depth-ii, exit-month, portal e2e) from a worktree; Tier-2 scanners (`architecture/**`, `WireVocabularyContractTest`, `McpToolContractTest`, and Phase 94's MCP scanners when 94D has landed) in every slice touching their area; tenant-isolation tests for every new or changed endpoint.

| Slice | Epic (req.) | Title | Scope | Deliverables | Depends on | Tests | PW | Mig |
|---|---|---|---|---|---|---|---|---|
| **678A** | 678 (E1) | Primary rules, close guard, closed list, opened date | BE | V40; `TrustPrimaryLock`, `TrustAccountDefaults`, `TrustAccountCloseGuard`, `TrustAccountLabels`; create default + 409; make-primary; edit `openedDate`; close (guard, promote, successor; 409 `CLOSE_BLOCKED`, **AU-3**); close-check; `includeClosed`, order, `isDefault`, last4; shared `violates`; **red-first** close-vs-posting race → under-lock status re-read **only if FD-14 = yes**; otherwise 678A ships the close guard without the lock re-check and the race is logged as a follow-up; delete `getPrimaryAccount` | — (FD-4, FD-5, FD-6, FD-14) | §20.8.5 678A rows; isolation; schema test | — | V40 |
| **678B** | 678 (E1) | Settings: manage trust accounts | FE | Edit (incl. opened date), Make primary (confirm, `expectedPrimaryId`), Close (dialog with close-check, blockers, warning, promotion toast), Show closed accounts, duplicate-name warning (FD-12); `CreateTrustAccountDialog`: "Set as primary" unticked when a primary exists, pre-ticked with help text when none exists, hidden for investment | 678A | vitest Settings tab + dialogs | ✓ | — |
| **679A** | 679 (E2) | Switcher foundation + dashboard + home widget | BE + FE | `account-label`, `resolve-trust-account`, `trust-href`; `TrustAccountSwitcher`, `TrustAccountChip`, `AccountNotice`; `DashboardService` default rule + richer `TrustAccountRef`; dashboard page on `?account=`; home widget chip + "1 of N" (count lands in 680A) | 678A | resolver/label/switcher vitest; dashboard page two-account tests; `TrustPosition*IntegrationTest` updated | ✓ | — |
| **679B** | 679 (E2, E3 dialogs) | Bank-side screens + dialogs name the account | FE | Transactions, Client ledgers list/card/Print Statement, Other creditors and Reconciliation history + wizard (kind `any` if FD-15 = yes, `banking` if no; switcher replaces select), deep links everywhere, "Into / From / On" in every dialog, `no-primary-fallback.test.ts` with the §20.8.4 allow-list (`investments/page.tsx` until 679C; `TrustBalanceCard.tsx`, `clients/[id]/hero-tiles.ts` until 681A) | 679A (FD-15) | page tests with two accounts (switch, URL, notices); dialog contract test | ✓ | — |
| **679C** | 679 (E2) | Investments across funding accounts | BE + FE | `GET /api/trust-investments`; Investments page `investment-funding` kind, "All banking accounts", Funding account column; drop `investments/page.tsx` from the scan allow-list | 679A | `FirmInvestmentsIntegrationTest` + isolation; page vitest | ✓ | — |
| **680A** | 680 (E3) | Firm-wide approvals | BE + FE | `GET /api/trust-pending-approvals`; Awaiting approval page; dashboard panel; Transactions filter link; home widget firm-wide count | 679A | `PendingApprovalsFirmWideIntegrationTest` + isolation; table button-state vitest; e2e: payment on B approved from the page | ✓ | — |
| **681A** | 681 (E4, E3 Trust tabs) | Client and matter balances across accounts | BE + FE | `clientBalancesByAccount`, `ClientTrustBalancesService`, `GET /api/clients/{id}/trust-balances`; matter `accounts[]`; hero tile; `TrustBalanceCard` total + rows + account chooser + every matter client; fee transfer chooser | 679A, 679B | §20.8.5 681A rows; card/tile vitest; scan allow-list empty | ✓ | — |
| **681B** | 681 (E4) | Multi-account SoA and CTS | BE | **golden snapshot first**; `statementAccounts`; multi-account blocks; templates + pack bump + reconcile; metadata + format hints; CTS inclusion per FD-16; delete `statementAccountId`, `findByAccountTypeAndPrimaryTrue` (its last caller); update the pinned tests | 681A (FD-16) | golden (client with one included account); `MultiAccountStatementIntegrationTest`; pack reconcile tests | — | — |
| **682A** | 682 (E5) | Reports across accounts | BE + FE | `allOption`; R&P and Section 35 firm-wide; pack v5 + RECONCILE; picker with closed accounts and shared label | 678A, 681B (no code dep; ordered for pack-test churn) | report tests; picker vitest | ✓ | — |
| **682B** | 682 (E5) | MCP: list accounts and defaults | BE | **red-first** `page` NPE and RNF catch (**AU-1**); `list_trust_accounts`; defaults + `accountUsed`; client firm-wide balance; Phase 94 annotations if 94D landed; skill-doc follow-up PR in `../claude-for-legal-sa` | 678A, 681A | MCP tool tests + isolation; `McpToolContractTest` | — | — |
| **683A** | 683 (E6) | Trust creditors, all accounts | BE + FE | Scope fix in `ClientTrustBalancesQuery` (**AU-2**: changes the existing report and Section 35 creditors output); `FirmCreditorListService` + endpoint; page (uses `trustAccountLabel`, `trustHref`) | 678A, 679A | `FirmCreditorListIntegrationTest` + isolation; re-pinned report tests; page vitest | ✓ | — |
| **683B** | 683 (E6) | Persisted firm-level monthly list | BE + FE | Migration (next free); `FirmMonthlyListService.lockIfComplete` from `lock()`; reads; page shows the locked row | 683A | `FirmMonthlyListLockIntegrationTest`; isolation | ✓ | V(next) |
| **684A** | 684 (E7) | QA capstone — balanced month, two accounts | e2e / QA | Two-account seed fixture (default seed stays single-account); `trust-two-accounts.spec.ts` (deposits on A and B for one client; payment on B approved from Awaiting approval; fee transfer into the chosen account; s86(4) placement funded from B; unidentified deposit on B; reconcile A and B; the all-accounts view ties; SoA and CTS show both and the total; make B primary, close A refused while a client holds money, accepted at zero, A visible read-only); rewrite D-1; remove B-1; legal suites green; OBS evidence per epic; gap report in house format | all above | the spec; legal suites; BE-VERIFY on `main` | ✓ | — |

## 20.12 ADR Index

### 20.12.1 New

| ADR | Title | Decision in one line |
|---|---|---|
| [ADR-404](../adr/ADR-404-trust-primary-account-semantics.md) | Primary account semantics | One primary among ACTIVE banking accounts (GENERAL or SECTION_86), enforced by a CHECK + partial unique index; INVESTMENT and CLOSED never primary; per-tenant advisory lock for create/make-primary/close; close of the primary auto-promotes the only other banking account, refuses with 2+; 409 ProblemDetails, never 500 |
| [ADR-405](../adr/ADR-405-trust-account-in-view.md) | Account in view | `?account=<id>` query param; one frontend resolver with kinds `banking` / `investment-funding` / `any`; the backend default rule exposed as `isDefault` so the sides cannot disagree; unknown/foreign/wrong-type id → default + notice, closed → read-only |
| [ADR-406](../adr/ADR-406-firm-wide-vs-per-account-trust-surfaces.md) | Firm-wide vs per-account trust surfaces | Bank-side surfaces switch account; client, approval, integrity and firm-books surfaces aggregate with an account per row; new firm-wide pending-approvals read; home widget stays on the default account |
| [ADR-407](../adr/ADR-407-multi-account-client-statements.md) | Multi-account client statements | Every account the client holds money on or used in the period (D-1/D-2 generalised); flattened context (per-account summary rows + Account column + firm total) over existing `loopTable`/`conditionalBlock`; output for a client with one included account byte-identical |
| [ADR-408](../adr/ADR-408-firm-wide-monthly-trust-creditor-position.md) | Monthly trust-creditor position across accounts | Always a derived read-only view on the existing firm-wide `client-trust-balances` assembly with a fixed account scope; plus a persisted firm-level list, locked when the last account's list locks (FD-1 ruled yes, 2026-11-29) |
| [ADR-409](../adr/ADR-409-trust-mcp-default-account.md) | MCP list_trust_accounts and default account | New `list_trust_accounts`; omitted account id → the shared default for account-level reads, firm-wide rows for a client balance; every result states `accountUsed` |

### 20.12.2 Referenced

| ADR | Why it matters here |
|---|---|
| [ADR-376](../adr/ADR-376-non-client-trust-creditor-ledger.md) | Two non-client creditor ledgers per account — why Other creditors is per account |
| [ADR-377](../adr/ADR-377-trust-equation-and-where-it-is-enforced.md) | EQ-1..EQ-4; EQ-3 (s86(3) nets to nil firm-wide) used by E6 |
| [ADR-378](../adr/ADR-378-ledger-balances-derived-from-posting-effects.md) | Balances are derived from posted effects — every new read is a SUM over posted rows |
| [ADR-379](../adr/ADR-379-investment-accounting-on-the-books.md) | L7: a client's total is general + invested; investment accounts are reconciled and listed — X3 wording, C7 |
| [ADR-380](../adr/ADR-380-statement-line-classification-and-posting.md) | No new capability for trust work |
| [ADR-382](../adr/ADR-382-monthly-trust-creditor-list-locking.md) | Per-account list lock, immutable; E6 and 683B build on it |
| [ADR-385](../adr/ADR-385-take-on-architecture.md), [ADR-386](../adr/ADR-386-trust-opening-entries-in-the-registry.md), [ADR-387](../adr/ADR-387-investments-and-unidentified-deposits-at-cutover.md) | Take-on into an account with a cutover — the opened-date bound, B-1 removal |
| [ADR-356](../adr/ADR-356-pack-content-reconciliation.md) | Template and report pack bumps with reconcile entries |
| [ADR-123](../adr/ADR-123-template-clause-association-source-of-truth.md) | Template document JSON is the source of truth — the shipped bodies change, tenant edits are kept |
| [ADR-304](../adr/ADR-304-mcp-tenant-isolation-capability-gating.md) | MCP tenant binding and capability gating for the new tool |
| [ADR-346](../adr/ADR-346-matter-visibility-and-team-management.md) | Matter view access on the matter trust-balance read |
| [ADR-365](../adr/ADR-365-wire-shape-contract-pins-compliance.md) | Wire-shape pins re-recorded for the additive response fields |
| [ADR-372](../adr/ADR-372-read-only-chart-series-endpoints.md) | Trust balance trend endpoint, now on the shared default |
| [ADR-395](../adr/ADR-395-datatable-server-paged-mode.md) | Server-paged tables for approvals and the all-accounts creditor rows |
| [ADR-397](../adr/ADR-397-one-egress-guard-two-route-adapters.md), [ADR-399](../adr/ADR-399-mcp-dto-egress-classification-single-writer.md) | Phase 94 egress guard — the MCP ordering rule in §20.3.8 |
