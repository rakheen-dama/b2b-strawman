# ADR-408: The monthly trust-creditor position across accounts is a derived view plus a persisted firm-level list, locked when the last account locks

**Status**: Accepted (FD-1 ruled yes, 2026-11-29: the persisted firm-level list is built)

**Context**:

Each trust account has its own monthly list of trust creditors, frozen when that month's reconciliation completes (`trust_monthly_lists`, [ADR-382](ADR-382-monthly-trust-creditor-list-locking.md)). Rule 54.15.1 compares the firm's trust creditors with its trust money. Open legal point **L-1** asks whether the LPC also needs **one firm-wide list each month**, compared with all the firm's trust money, as a formal artefact (FD-1).

Most of a firm-wide view already exists (correction C8). `ClientTrustBalancesQuery` run without `trust_account_id` (`ClientTrustBalancesQuery.java:155-224`) takes, for each account, the locked `trust_monthly_lists` row for the date if one exists, else the live list (`TrustMonthlyListService.liveList`). It merges people across accounts (general + invested), lists the Fund line per account and each open unidentified deposit, and nets s86(3) placements to nil firm-wide (EQ-3, [ADR-377](ADR-377-trust-equation-and-where-it-is-enforced.md)). Its summary carries `accounts[]`, `creditorTotal`, `bankTotal`, `investmentAccountTotal`, `difference`, `fullyLocked` and the after-lock schedule. It has a scope bug: firm-wide it reads `trustAccountRepository.findAll()`, so an account closed long ago appears in every later month as "Not locked — this account's reconciliation for the month is not complete", and `fullyLocked` is never true for a firm that has ever closed an account. It is reachable only as the `client-trust-balances` report.

**Options Considered**:

1. **Always persist a firm-level monthly list.**
   - Pros: A frozen firm-wide artefact exists whatever L-1 says.
   - Cons: It creates a legal artefact before anyone has ruled that it is needed, with an immutable table, a lock hook and audit to match. It duplicates what the per-account locks already freeze.
2. **Replace the per-account lists with one firm list.**
   - Pros: One list, one lock, one figure.
   - Cons: It contradicts per-account reconciliation (Rule 54.10) and ADR-382, under which each account's list is frozen by its own reconciliation. Investment accounts are reconciled and locked on their own (ADR-379).
3. **A brand-new firm-wide query and page.**
   - Pros: Free to design the response from scratch.
   - Cons: The assembly already exists and is tested. A parallel query would drift from the report and the Section 35 pack, and two "firm-wide" figures could disagree.
4. **Always a derived read-only view over the existing assembly with the account scope fixed; a persisted list only if L-1 = yes (chosen; FD-1 later ruled yes, so both parts are built).**
   - Pros: The firm sees the Rule 54.15 comparison across accounts now, from the same assembly as the report and the Section 35 pack. The legal artefact is built only once it is ruled necessary, and then only from locked per-account lists.
   - Cons: Two artefacts to keep consistent: the live view and the frozen firm row.

**Decision**: Kazi always builds a derived, read-only "Trust creditors, all accounts" view over the existing firm-wide `ClientTrustBalancesQuery` assembly. It runs in one snapshot and uses a fixed account scope: only accounts closed before the month starts, or opened after the as-at date with no entries, are excluded. It shows each account's locked/live status, the comparison against banking + investment accounts and the after-lock schedule, and the firm-level Section 35 pack reuses it. Because L-1 is ruled yes (FD-1 ruled yes, 2026-11-29), Kazi also writes an immutable `trust_firm_monthly_lists` row per period end (unique, CHECK difference = 0), built from locked per-account lists only, from `TrustMonthlyListService.lock()` when the last in-scope account locks, under a per-tenant `kazi:trust-firm-list` advisory lock.

**Rationale**:

*The scope fix (683A, always).* An account is in scope for `asOf` unless it provably holds nothing in that month: `NOT (closed_date IS NOT NULL AND closed_date < date_trunc('month', asOf))` and (`opened_date <= asOf` or a posted entry dated on or before `asOf` exists). A closed account is excluded only for months after the one it closed in; the close guard proved it empty ([ADR-404](ADR-404-trust-primary-account-semantics.md), §20.3.1.5) and writes are refused afterwards. An account before its opened date is excluded only if it has no posted entry by then, so money is never dropped (FD-11). The fix lives in the shared assembly, so the existing `client-trust-balances` report and the Section 35 creditors part change too for firms with closed accounts: accounts closed before the month drop out, and `fullyLocked` can become true. Because it changes existing outputs, it rides along in 683A only with the founder's OK (AU-2). The rows it removes were always zero and "Not locked". The `ClientTrustBalancesQuery` tests are re-pinned.

*The view (683A, always).* `GET /api/trust-creditors/all-accounts?periodEnd=` (`VIEW_TRUST` + module; rows paged default 50, max 200; totals always cover every row) is served by a new `FirmCreditorListService`. It calls the assembly, refactored to a package-visible `assembleFirmWide(LocalDate)`, inside one `TrustSnapshotReads.read`, so a posting between account A's and account B's live reads cannot produce a false firm difference. The page (`$F/trust-accounting/reconciliation/all-accounts/page.tsx`) shows a status strip per account ("Reconciled and locked {date}" / the existing `LIVE_NOTE`), the comparison (trust creditors vs trust banking accounts + investment accounts, difference, "Trust cash is not recorded in Kazi"), the creditor rows and the after-lock schedule. It has no switcher because it is a firm-wide surface ([ADR-406](ADR-406-firm-wide-vs-per-account-trust-surfaces.md)). Nothing is stored. The firm-level Section 35 pack's closing line ("Trust creditors, all accounts" vs "Trust banking accounts and investment accounts", difference) comes from the same assembly and is the input to L-1.

*The persisted list (683B).* After `saveAndFlush` of an account's list, `TrustMonthlyListService.lock(completed)` calls `FirmMonthlyListService.lockIfComplete(periodEnd, lockedBy)`. That method takes the per-tenant advisory lock `kazi:trust-firm-list:<schema>`, computes the in-scope set with the scope above, and inserts one `trust_firm_monthly_lists` row when every in-scope account has a locked list for `periodEnd` and no firm row exists yet. The row is built from the locked lists only, never live figures, and freezes the account set. `uq_trust_firm_monthly_list_period` backs up the lock; a violation is a no-op. `chk_trust_firm_monthly_list_balanced` (`difference = 0`) holds because each per-account list balances and s86(3) placements net to nil (EQ-3). No update or delete path exists, as for `trust_monthly_lists`. A later back-dated entry appears in the after-lock schedule, and an account added to the month afterwards is shown as "Not in the locked list", never folded in.

**Consequences**:

- Positive:
  - The firm can see the Rule 54.15 comparison across every account today, from figures that agree with the per-account lists, the report and the Section 35 pack.
  - `fullyLocked` can finally become true for a firm that has closed an account.
  - The firm-level list is immutable, built from frozen inputs only, written exactly once per month, and needs no new user action.
- Negative:
  - Before every in-scope account has locked for the month, the firm-wide figure is only the view: it moves if a back-dated entry lands. Once the last account locks, the frozen firm row is the record.
  - The scope fix changes the existing report and Section 35 output for firms with closed accounts (rows that were always zero disappear), so tests are re-pinned.
  - 683B adds a new table, a next-free tenant migration, an audit event (`trust_firm_monthly_list.locked`, registry pin +1) and a hook on the per-account lock path. Roughly 1–1.5 days.
  - The founder's L-1 ruling (made without the legal advisor) and the view's wording need a practising attorney before release to a real firm (RG-1).
- Related: [ADR-382](ADR-382-monthly-trust-creditor-list-locking.md), [ADR-377](ADR-377-trust-equation-and-where-it-is-enforced.md) (EQ-3), [ADR-379](ADR-379-investment-accounting-on-the-books.md), [ADR-376](ADR-376-non-client-trust-creditor-ledger.md), [ADR-406](ADR-406-firm-wide-vs-per-account-trust-surfaces.md), [ADR-404](ADR-404-trust-primary-account-semantics.md), [ADR-395](ADR-395-datatable-server-paged-mode.md); [architecture §20.2.3, §20.3.9, §20.4.6, §20.7.3](../architecture/phase95-multiple-trust-accounts.md); slices 683A, 683B (conditional); FD-1, FD-11; AU-2.
