# RG-a: the closing month of a closed trust account

Investigation only, nothing fixed. Source: attorney briefing packs `qa_cycle/evidence/phase95/legal/RG-1-briefing.md` (Problem A, Q2) and `RG-2-briefing.md` (Q1). Branch `investigate/rg-a-closing-month`, run on 2026-12-05.

## Verdict: CONFIRMED in the product as the firm uses it. On the server, part (c) is refuted.

| Claim | Holds? | Evidence |
|---|---|---|
| (a) Closing stamps today's date as the close date | **Yes** | `TrustAccountService.java:631` `account.close(LocalDate.now(clock))`. `POST /api/trust-accounts/{id}/close` takes no body (`TrustAccountingController.java:90-94`). `TrustAccount.setClosedDate` (`TrustAccount.java:322`) has no caller. The close dialog has no date field (screenshot 01). |
| (b) A month that has not ended cannot be reconciled | **Yes, except on its last day** | Server: `TrustReconciliationService.java:1576-1578` refuses a period end after today ("The period end cannot be in the future"), at create and at every calculate. Screen: the wizard's date input has `max={todayInSA()}` (`ReconciliationWizard.tsx:1028`). The monthly list locks only for a month-end period end (`TrustReconciliationService` complete → `TrustMonthlyListService.isMonthEnd`, `:224`). So a month can be locked only on or after its last day. |
| (c) A closed account offers no new reconciliation | **Screens: yes. Server: no.** | Screens: `resolve-trust-account.ts:120` sets `readOnly` for a CLOSED account. `reconciliation/page.tsx:136` hides "New Reconciliation" and `reconciliation/new/page.tsx:77,96` never renders the wizard; the page shows "… is closed. Its history is read-only." (screenshot 02, and the same text on `/reconciliation/new`). Server: no CLOSED check in `importBankStatement` (`:252`), `createReconciliation` (`:1208-1214`, only `findById`), `calculateReconciliation` (`:1628`), `completeReconciliation` (`:1683`) or `TrustMonthlyListService.lock` (`:250`). D-45 as recorded. |
| Close guard only warns | **Yes, and sometimes not at all** | `TrustAccountCloseGuard.java:29-31,115-133`: the unreconciled-last-month check is a warning, never a blocker. It also returns **no warning when the account has never had a completed reconciliation** (`.findFirst…COMPLETED` → `orElse(List.of())`). In the browser the dialog showed no warning for an account that was never reconciled (screenshot 01). |

### The consequence

- **Scope.** An account closed during a month is in scope for that month (`TrustAccountRepository.java:115-134`, FD-11). The firm-wide list is stored only when every in-scope account's month-end list is locked (`FirmMonthlyListService.java:189-198`, `decide` `:132-134`).
- **Firm list blocked.** While the closed account's closing month is not locked, the firm-wide list for that month is never stored. The page shows the account as "Not locked — this account's reconciliation for the month is not complete". It gives no "Not stored" reason, because `notStoredReason` is null for `NOT_ALL_LOCKED` (`:153`).
- **No screen path to fix it.** Through the screens there is no way to lock that month after the close, so the month stays "Not locked" forever. That blocks the stored firm-wide list for **every** account that month.
- **Only safe screen sequence.** The firm reconciles to the month end **on the month's last day**, then closes the same day, so the close date is the month end. Any other close date leaves the closing month orphaned. That includes closing on the 1st of a new month with no activity in it: that month is then in scope and unlockable.
- **API path exists.** After the month ends, the closing month can be reconciled and locked through the public API: import statement → create → match → calculate → complete. The firm-wide list is then stored (test step 4). No screen offers it.
- **Wider hole seen in the browser.** The same applies to *any* earlier month left unreconciled before the close. In the browser, an account opened 1 Nov and closed 5 Dec shows November "Not locked", and November can no longer be reconciled in the screens. The guard gave no warning (see above).

## The characterisation test

`backend/src/test/java/io/b2mash/b2b/b2bstrawman/verticals/legal/trustaccounting/books/ClosedAccountClosingMonthCharacterisationIntegrationTest.java` is marked CHARACTERISATION. It runs on embedded Postgres with `TestTrustFirm` / `TrustBooksFixture` and uses public endpoints for the close, the close check, the statement import, the reconciliation create/match/calculate/complete and the all-accounts page. It adds no new Spring context key: "a day" is a fixed SA clock swapped into the `clock` field of `TrustAccountService`, `TrustAccountCloseGuard` and `TrustReconciliationService`, then restored. The story, with what was asserted and passed:

1. **February.** Client X's R500 arrives on account C. C's February is reconciled and locked.
2. **10 March.** X's R500 is paid out.
3. **15 March.** The close check returns `canClose: true` with no blockers and one warning: "The account's last reconciliation is for 28 February 2026. Reconcile the final month before you close it." Following that advice is impossible, because March has not ended. The close returns 200 with `closedDate: 2026-03-15`.
4. **20 March.** `POST …/reconciliations` for 31 March on C returns **400 "Invalid period end" / "The period end cannot be in the future"**.
5. **After March, real clock.** A's March reconciliation completes and its list locks. On the all-accounts page for March:
   - `fullyLocked: false`
   - C has `status: CLOSED`, `source: LIVE`, note "Not locked — this account's reconciliation for the month is not complete"
   - `storedList` is null and `notStoredReason` is null
   - 0 firm lists are stored
6. **Same day.** C's March reconciliation through the public endpoints, with C still CLOSED: create **201**, match 200, calculate 200 (balanced), complete **200** with `monthlyListId`. The all-accounts page then shows `fullyLocked: true` and `storedList` set, and 1 firm list is stored.

Result: `Tests run: 1, Failures: 0, Errors: 0` (`test-run.log`). The architecture scanners (`architecture/**` + `WireVocabularyContractTest`, 34 tests) also pass with the new test present. No production code changed.

## Browser (E2E mock-auth stack, http://localhost:3001, Alice/owner, today 2026-12-05)

1. **Close.** In Settings → Fees & Trust → Trust accounting, I added "RG-a Closing Account" (opened 2026-11-01) and clicked **Close**. The dialog has no date field and showed no warning (screenshot `01-close-dialog-no-date-no-warning.png`). After **Close account**, the database (read-only psql) shows `CLOSED`, `closed_date = 2026-12-05`.
2. **Reconciliation screen.** With that account in view: no "New Reconciliation" button, "RG-a Closing Account · ••••4821 is closed. Its history is read-only.", 0 reconciliations (`02-…png`). On `/reconciliation/new?account=…` the same notice appears, with no date or file input (0 inputs).
3. **"Trust creditors, all accounts".**
   - `?periodEnd=2026-12-31` falls back to **30 Nov 2026**. The month picker has `max=2026-11`, so the closing month cannot be shown until it ends.
   - For November the closed account is listed "Closed · Not locked — this account's reconciliation for the month is not complete" (`03-…png`). Nothing on the screens can lock it any more.
   - DB afterwards: 0 reconciliations, 0 monthly lists, 0 firm lists (`browser-db-readonly.txt`).
4. **Not observable in the browser.** The closing month (December) after it ends: the stack's clock is real, and a month cannot pass. The test covers that part.

## Fix options (rough size includes tests)

| Option | What it takes | Size | Money / legal |
|---|---|---|---|
| **(i)** Allow a final reconciliation of a closed account, up to the end of its closing month | Server already permits it. Add a guard: a CLOSED account may import a statement and reconcile only to period ends ≤ the end of its closing month (and only months not yet locked). Screens: allow the wizard and "New Reconciliation" on a closed account while such a month is unlocked; tell the firm in the close dialog that the final month is reconciled after month end. Reverses D-45 for reconciliation only. | ~1 day (server ~3 h, screens + e2e ~5 h) | Every month, including the last, gets a real bank reconciliation and a locked list (rule 54.10). The close date stays the true date. Until it is done, the firm list stays visibly "Not locked", so nothing is silently skipped. |
| **(ii)** Block the close until the last month is reconciled | Turn the warning into a blocker | ~2 h | **Unworkable alone.** The current month cannot be reconciled before it ends. Closing after the month end stamps the next month as the close date, which is then unreconciled again. Only works together with (iv). |
| **(iii)** Treat an account closed at nil as locked at nil for its closing month in the firm list | Change `assembleFirmWide` / `decide` / the frozen-accounts shape and the page text | ~5 h | **Weakest.** The closing month usually holds the final payments out (here R500 on 10 March). Those would never be bank-reconciled, so rule 54.10 is not met, just hidden. |
| **(iv)** Let the close date be chosen at a month end | Optional `closedDate` on close: a month end, ≥ last entry and opened date, ≤ today, no entries after it. Close-dialog date field. Best combined with (ii): refuse the close unless the list for the close date's month is locked. | ~1 day with (ii) | Safe: every month is locked before the close, and closed accounts stay fully read-only (D-45 kept). Cost: the Kazi close date is a month end, not the bank's actual closure date (record that in notes), and the firm waits until the month after the final payment to close. |

**Recommendation: (i), bounded by the server guard.**

- It is the only option that reconciles the final month while keeping the true close date.
- The server already allows the work, so the change is mostly screens plus a tightening guard.
- Unlike (iii), nothing is waived.

**Alternative: (iv) + (ii),** if the founder prefers closed accounts to stay strictly read-only.

**Do not ship (ii) alone or (iii).**

**Related follow-up, not in scope here.** The guard gives no warning for an account that was never reconciled. Closing also orphans *any* earlier unlocked month (the November case). Whichever option is chosen should cover every unlocked month up to the close, not only the last one.

## Files

- `test-run.log`: Maven output of the characterisation test
- `01-close-dialog-no-date-no-warning.png`, `02-reconciliation-closed-account-no-new-button.png`, `03-all-accounts-dec-request-falls-back-nov-closed-not-locked.png`
- `browser-db-readonly.txt`: read-only row counts after the browser run
