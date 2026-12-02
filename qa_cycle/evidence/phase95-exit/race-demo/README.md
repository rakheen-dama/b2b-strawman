# Phase 95 exit (684A) — race and refusal demo (task 684.5)

Run **last** on stack O (`../obs-per-epic.md`), after the two-accounts spec (13 passed) and the
read-only OBS, so it never disturbs the spec's month: every account it adds is opened today and
every entry it makes is dated today (2 December 2026), after the locked November.

- Scripts: [`../obs/05-race.mjs`](../obs/05-race.mjs) (log `05-race.txt`) and
  [`../obs/06-race-r3.mjs`](../obs/06-race-r3.mjs) (log `06-race-r3.txt`, R3 again — why below).
- Two browser contexts (library Playwright): **Alice** (owner) and **Bob** (admin). Every account,
  money, approval, rejection and close action is a click in the UI, except R3's raise-vs-close race,
  which is the 680A public-API loop: two requests in the same instant cannot be produced by clicking.
- Read-only psql before and after each step (`primaries`, statuses); no SQL writes.

| # | Demo | What was done | Observed | Evidence | Status |
|---|---|---|---|---|---|
| R0 | 680A: approve from the panel | Alice records PAY-B-PANEL R 100,00 on B (dialog "From: Second Banking Trust Account · ••••9911"); Bob opens the trust dashboard on B | panel "Awaiting approval · 1 across 1 account · View all"; Bob's Approve in the panel → toast "Transaction approved"; psql APPROVED | `R0a-bob-dashboard-panel-pending.png`, `R0b-bob-panel-approved-toast.png` | PASS |
| R1 | **Make-primary conflict** (stale tab) | Alice adds C and D (General, "Set as primary" unticked); both open Settings with B primary; **Bob** makes C primary ("Make Race Demo C Account · ••••0031 the primary account?"); **Alice**, her page still saying B is primary, makes D primary (dialog: "… Second Banking Trust Account · ••••9911 will no longer be primary.") | Alice's dialog: **"The primary account has changed" / "Someone else changed the primary trust account. Reload to see the current primary."**; primaries `1:Second Banking…` → `1:Race Demo C Account` (Bob) → still `1:Race Demo C Account` (Alice refused); after a reload Alice's Settings shows C Primary | `R1a-alice-stale-make-primary-refused.png`, `R1b-bob-made-C-primary.png` | PASS |
| R2a | **Close blocked** | Alice records PAY-D-PENDING R 50,00 on D (dialog "From: Race Demo D Account · ••••0042"; accepted AWAITING_APPROVAL, the client holds nothing on D — the cover check runs at approval); Alice opens Close on D | "This account can't be closed yet" — "1 transaction on this account is awaiting approval. Approve or reject it first."; no "Close account" button | `R2a-close-D-refused-pending.png` | PASS |
| R2b | **… then allowed** | Bob rejects it from Awaiting approval (row: "Race Demo D Account · ••••0042 · Payment · Mlambo Family Trust · PAY-D-PENDING · R 50,00 · Alice Owner · Needs approval"); Alice opens Close on D again | "Close Race Demo D Account · ••••0042?" → Close account → psql D `CLOSED 2026-12-02`; no toast (D was not primary) | `R2b-close-D-ready.png` | PASS |
| R2c | Close the primary, one other open banking account | Alice closes C (primary; B is the only other open banking account) | ready dialog "Close Race Demo C Account · ••••0031? A closed account can't take new entries. Its history stays available, read-only."; toast **"Second Banking Trust Account · ••••9911 is now the primary account."**; primaries `1:Second Banking Trust Account` | `R2c-close-C-primary-ready.png`, `R2d-close-C-promotion-toast.png` | PASS |
| R3 | **Approval of a payment on an account closed in between** | 680A loop: a fresh account `Obs Race n` (opened today), then at once Bob `POST …/transactions/payment` R 5,00 for Mlambo and Alice `POST …/close`. Hit on the **first try** both times (05: `Obs Race 0`; 06: `Obs Race 100`): payment 201 AWAITING_APPROVAL **and** close 200 CLOSED | Awaiting approval row: account label + **"Closed"** badge, **Approve disabled — "Trust account is closed"**, Reject enabled (as Bob in 05 and as Alice in 06). Server: Alice's `POST /api/trust-transactions/{id}/approve` → **400** "Insufficient trust balance for Mlambo Family Trust. Available: R0,00, Requested: R5,00" (the cover check runs before the closed-account check). Rejected in the browser → REJECTED. Nothing moved | `R3a-approvals-row-on-closed-account.png`, `R3-2a-alice-approvals-row-on-closed-account.png`, `R3-2b-after-reject.png` | **PASS** — the approval is refused in the UI and by the server. **Sub-check DEFERRED**: the server's own "Trust account is closed" refusal is not reachable — it needs money on a closed account, which the close guard prevents; the same as 680A (`$EV/680A/obs/checks.txt:344`, README "needs money on a closed account"); covered by backend tests (`CloseVersusPostingRaceIntegrationTest`, 678A) |

## Notes on the logs (read before the PASS/FAIL lines)

- `05-race.txt` **[683-2] FAIL is a wrong expectation, not a product defect.** The probe opened
  "Trust creditors, all accounts" with `periodEnd=2026-12-31` (the current month) to show a month
  with nothing locked. The page treats a future month end as invalid and falls back to the default
  month — "As at 30 Nov 2026", the month picker on November, the stored list shown
  (`00-all-accounts-december-not-locked.png`). That is by design:
  `frontend/app/(app)/org/[slug]/trust-accounting/reconciliation/all-accounts/page.tsx:52` "An invalid
  or future month end in the URL falls back to the server's default (D-row)", and the heading and the
  picker say which month is shown. The "one account locked, then both" sequence stays DEFERRED
  (`../obs-per-epic.md`).
- `05-race.txt` **[R3] PASS** is too generous on one point: its API approval was made by **Bob**, who
  raised the payment, so the 400 was the self-approval refusal and proved nothing about the closed
  account. `06-race-r3.mjs` repeats R3 with Alice (an eligible approver) approving.
- `06-race-r3.txt` **[R3-2] FAIL** is the script's strict expectation (`detail === "Trust account is
  closed"`, taken from the brief) against the product's order of checks: the approval *is* refused
  (400), with the cover-check reason. Read with 680A's identical result, the status is the table's:
  PASS for "refused", DEFERRED for the server's closed-account wording.
- The `Obs Race 0` / `Obs Race 100` accounts' last four digits read `••••0000` / `••••0100` (the loop's
  numbers `8880010000` / `8880010100`).

## After the demo (psql: `05-race.txt` tail, plus `06-race-r3.txt` for Obs Race 100 / RC-100)

Accounts: A CLOSED, B ACTIVE **primary**, I ACTIVE, C CLOSED, D CLOSED, Obs Race 0 CLOSED, Obs Race
100 CLOSED. Entries dated today: PAY-A-002 APPROVED (spec), PAY-B-002 REJECTED (spec), PAY-B-PANEL
APPROVED, PAY-D-PENDING REJECTED, RC-0 REJECTED, RC-100 REJECTED. The November firm list is
unchanged: 146 500,00 / 126 500,00 / 20 000,00 / 0,00.
