# ADR-404: One primary trust account among ACTIVE banking accounts, enforced in the database

**Status**: Accepted

**Context**:

A firm can hold several trust accounts (`trust_accounts`, type `GENERAL`, `SECTION_86` or `INVESTMENT`), and one of them is flagged `is_primary`. At `main` `c9cbef765` the rule behind that flag is weak in four ways:

- **The index is the wrong shape.** `idx_trust_accounts_primary_general` (`V1__baseline.sql:2218`) is `UNIQUE (account_type) WHERE is_primary AND account_type = 'GENERAL'`. It ignores status, so a closed primary keeps the slot, and it ignores `SECTION_86`, so a firm can have a primary GENERAL and a primary SECTION_86 account side by side.
- **The default is "primary".** The column defaults to `true` and `TrustAccountService.createTrustAccount` turns a null `isPrimary` into `true` (`TrustAccountService.java:200`); the create dialog ticks the box for every type, investment accounts included (Phase 92 F-3).
- **A second primary is a 500.** No handler translates the index violation, so a duplicate is an unhandled `DataIntegrityViolationException`.
- **Nothing moves the flag.** There is no make-primary API or UI, and closing an account leaves `is_primary = true`.

The demo seeder's only account is `SECTION_86` (`LegalDemoDataSeeder.java:174-226`), and ADR-379 treats a `SECTION_86` account as a section 86(2) trust banking account (OL-1). Phase 95 makes the primary the account every trust screen opens on ([ADR-405](ADR-405-trust-account-in-view.md)), so the rule has to hold for every firm, including one whose only banking account is `SECTION_86`.

**Options Considered**:

1. **Service-only check (keep today's model and add `if` statements).**
   - Pros: No migration. No change to the schema tests.
   - Cons: This is how today's 500 and the duplicate GENERAL + SECTION_86 primaries came about. Any write path that forgets the check, or two concurrent requests that both pass it, breaks the rule silently.
2. **Primary restricted to GENERAL accounts (keep the index's type filter, add status).**
   - Pros: Smallest change to the existing index. Matches the old dashboard rule ("primary GENERAL").
   - Cons: A firm whose banking accounts are all `SECTION_86`, the demo firm among them, could never have a primary. It contradicts OL-1, under which a `SECTION_86` account is a trust banking account like a general one (FD-4).
3. **DB constraints plus row locks: `SELECT … FOR UPDATE` on the firm's banking rows before moving the flag.**
   - Pros: Uses ordinary row locks with no new lock type.
   - Cons: The first-account race has no rows to lock: two concurrent creates of the firm's first banking account both see "no primary" and both default to primary. Locking every banking row also takes locks that postings take as `FOR SHARE`, which adds edges to the posting lock graph and a lock-order risk.
4. **DB constraints plus a per-tenant advisory lock for every flag move, with a constraint→409 backstop (chosen).**
   - Pros: The database makes INVESTMENT and CLOSED primaries, and a second primary, impossible whatever the code does. The advisory lock covers the zero-row case, costs one round trip and is never taken by postings. Every conflict is a 409 ProblemDetail.
   - Cons: A new lock helper and a global lock order to keep. A migration clears existing bad rows. Callers have to send `expectedPrimaryId` to get stale-view protection.

**Decision**: Exactly one primary is allowed among ACTIVE `GENERAL`/`SECTION_86` accounts. It is enforced by `CHECK chk_trust_account_primary_banking` (primary ⇒ ACTIVE and banking) and `UNIQUE uq_trust_accounts_one_primary ON (is_primary) WHERE is_primary`. Create, make-primary and close take `TrustPrimaryLock` (a per-tenant `pg_advisory_xact_lock`) before re-reading the state they act on, and any constraint violation is translated to a 409 ProblemDetail.

**Rationale**:

*Schema (V40, slice 678A).* `V40__phase95_trust_primary_active_banking.sql` (V41 if Phase 94's migration lands first; next free at build) does six things in order. It clears `is_primary` on CLOSED rows and on INVESTMENT rows. Where several ACTIVE banking primaries exist, it keeps the earliest (`opened_date`, `id`, the default rule's order) and clears the rest. It sets the column default to `false`, adds the CHECK, drops `idx_trust_accounts_primary_general` and creates `uq_trust_accounts_one_primary`. Taken together, the CHECK and the unique index mean "at most one ACTIVE banking primary". Every step is idempotent, as the backend migration rules require: the data `UPDATE`s change nothing on a second run, the CHECK is added inside a `DO $$` block guarded by `pg_constraint` joined to `pg_namespace` with `nspname = current_schema()` (the `V33__phase93_trust_take_on.sql` pattern), the old index is dropped with `IF EXISTS` and the new one created with `IF NOT EXISTS`. The migration promotes nothing: a firm left without a primary is served by the default rule's fallback ([ADR-405](ADR-405-trust-account-in-view.md)), and making an existing account primary is a user action recorded in the audit log (the create default below is the one automatic route, and the dialog says so). No tenants are in production (Phase 94 FD-1), so the data fixes only have to be safe on dev, e2e and demo schemas.

*The lock.* `TrustPrimaryLock.acquire()` runs `SELECT pg_advisory_xact_lock(hashtextextended('kazi:trust-primary:' || current_schema(), 0))`. Advisory locks are per database, so the key includes the schema and tenants never wait on each other (schema-per-tenant). The global lock order is `TrustPrimaryLock` → `trust_accounts` row `FOR UPDATE` → the implicit row locks of the UPDATE that clears the old primary. Postings take only `FOR SHARE` on an account row and never take the advisory lock, so there is no cycle. If a write ever slips past the lock, `uq_trust_accounts_one_primary` raises it and the house pattern (`TrustReconciliationService.java:1240-1255`, `:1316-1324`) turns it into 409 `PRIMARY_CHANGED`. `violates(...)` moves to a shared `$B/exception/ConstraintViolations` so reconciliation, interest memos and accounts share one copy.

*Operations.*
- **Create.** INVESTMENT with `isPrimary = true` is refused with 400 ("Investment accounts can't be primary"). For a banking account the service takes the lock and checks `existsPrimary()`. An explicit `isPrimary = true` when a primary already exists is refused with 409 `PRIMARY_EXISTS`. A null `isPrimary` becomes `!hasPrimary`: `true` only when no ACTIVE primary banking account exists, which in practice means the firm's first banking account, and `false` otherwise. An explicit `false` is honoured.
- **Make primary.** `POST /api/trust-accounts/{id}/make-primary` takes the lock and `findByIdForUpdate`. An INVESTMENT target is refused with 400 "Investment accounts can't be primary" and a CLOSED target with 400 "A closed account can't be primary". If the target is already primary the call returns 200 with no audit row, so the same target twice is idempotent. If `expectedPrimaryId` does not match the primary just re-read, the call fails with 409 `PRIMARY_CHANGED`. Otherwise the old flag is cleared and flushed before the new one is set, so the index never sees two primaries, and the service audits `trust_account.primary_changed`.
- **Close.** The service takes the lock, then `findByIdForUpdate`, then runs the close guard (409 `CLOSE_BLOCKED`). `TrustAccount.close(LocalDate)` clears `is_primary` in the same UPDATE that sets `CLOSED`, so the CHECK holds. When the primary is closed, the number of other ACTIVE banking accounts decides what happens: with exactly one, it is promoted and audited with `reason: "closed_previous_primary"`; with two or more, the close fails with 409 `PRIMARY_NEEDS_SUCCESSOR` (FD-5); with none, the firm has no primary.

**Consequences**:

- Positive:
  - INVESTMENT and CLOSED primaries, and two primaries at once, cannot exist in any tenant schema, whatever code path writes the row.
  - A duplicate primary is a 409 ProblemDetail (`PRIMARY_EXISTS` / `PRIMARY_CHANGED`) with plain-English copy, never a 500.
  - A firm whose only banking account is `SECTION_86` has a primary.
  - Two people acting on the same stale Settings page get one success and one 409. The same click twice is idempotent and writes one audit row.
- Negative:
  - The firm can still have no primary (the first account created with `isPrimary = false`, V40 clearing a closed primary, closing the last banking primary). Screens rely on the default rule's fallback, not on a primary existing.
  - A firm that has banking accounts but no primary (for example the primary was closed with no other open banking account, or V40 cleared it) gets its next new banking account as primary unless the user unticks "Set as primary". The create dialog shows the tick pre-set, with text explaining that the account will become the primary.
  - V40 silently stops a second ACTIVE primary (the later one) from being primary. A user must make it primary again.
  - *Amended in 678A (decision D-41, PR #1914): an omitted or null `expectedPrimaryId` means "there was none" and is refused with 409 `PRIMARY_CHANGED` when a primary exists.* The Settings UI always sends it.
  - `setPrimary` callers are restricted by a Tier-2 scan (`TrustPrimaryWritersScanTest`), and `TrustAccountingSchemaTest` is re-pinned for the new CHECK, the new index and the dropped one.
  - The close guard's 400 → 409 change (`CLOSE_BLOCKED`) is an API contract change that needs the founder's OK (ride-along AU-3). It affects no existing caller, because no UI or MCP tool calls close.
  - Re-checking the account's status inside the posting lock (so a posting or an approval cannot land on an account that was just closed) touches the posting path and ships only if the race test is red and the founder agrees (FD-14).
- Related: [ADR-405](ADR-405-trust-account-in-view.md) (the default rule that runs when no primary exists), [ADR-379](ADR-379-investment-accounting-on-the-books.md) (OL-1: SECTION_86 is a banking account), [ADR-382](ADR-382-monthly-trust-creditor-list-locking.md), [ADR-385](ADR-385-take-on-architecture.md); [architecture §20.2.1, §20.3.1, §20.7.2, §20.10 X5](../architecture/phase95-multiple-trust-accounts.md); slices 678A, 678B; FD-4, FD-5, FD-14; AU-3.
