# 680A OBS — PR #1917, head 15269ba10 (2026-12-01)

Fresh e2e mock-auth stack built from this worktree (`e2e-down.sh && e2e-up.sh`, rc 0; torn down after). Chromium through the Playwright library, node 20.11.1.
Fixtures only through the UI and public APIs (incl. `POST /internal/orgs/provision`); psql read-only. Scripts `01` … `12` in that order (`lib`, `browser`, `common` from 679B).
The `*.log` files are gitignored: every PASS / FAIL line is in `checks.txt`, the backend and frontend log figures in `log-figures.txt`.

Script checks: 350 lines, 313 PASS, 37 FAIL. Of the 37, **one is a product finding** (10 `11 1920`, F-1). The rest are observer mistakes: nine in 01 (Trust zone of the
sidebar is collapsed until opened; redone in 01b, 18/18), 21 in 05-first-run (placement posted with rate 7 instead of 0.07, so six producers instead of eight; redone, 39/39;
the 500 is F-4), three in 07 (I expected no `page` parameter; the redirect is `?page=0`, page 1 with 20 rows), two in 09 (payment dated before the deposit, cover refusal;
redone in 10) and one in 09 `10 closed api` (a zero-balance account answers the cover check first, as the brief says).
03 stopped at an observer locator and was continued as 03b; 03b stopped at its last two lines (two copies of the widget while Home streams), redone at the top of 04.

Accounts: A = Mathebula & Partners Trust Account ••••6789 (seeded primary) · B = Obs B Trust ••••2222 · D ••••5555 dual, threshold R1 000 · D2 ••••4444 dual, no threshold · C ••••7777 closed ·
L ••••8888 (100-character name, 70-character word) · I3 / I4 investment · foreign organisation `obs-foreign-680a`.

| # | Check | Expected | Observed | Evidence | Result |
|---|---|---|---|---|---|
| 1 | Bob records in the UI on B, then A | both listed, right account, client, matter, recorder | `Obs B Trust · ••••2222` PAY-B1 R 1 500,25 Beta; `Mathebula … · ••••6789` PAY-A1 R 2 000,00 Acme; "Bob Admin", "Needs approval"; API total 2 = psql 2; same date: order raised | 03, `03-api-two-rows.json`, 03-page-alice | PASS |
| 1p | Eight producers pending at once | eight rows, oldest first, right account, transfer legs and the deposit not listed | payment, refund, fee transfer, deposit reversal, allocation, pay to Fund, 86(4), 86(3): 18 → 25 Nov; "—" in Client and Matter of 86(3), Fund, allocation, their description under the type; all eight approved from the page; A −1 506, B −1 206 (allocation moves no cash); integrity balanced, difference 0 | 05, `05-api-eight.json`, 05-producers-1440 | PASS |
| 1m | Masking | no full account number | eight numbers in none of page, panel, Transactions, Home HTML, 285 HTML / RSC / JSON answers, 16 server action answers, API body | 05, 06 | PASS |
| 2 | Alice approves B's from the page, A's from the panel while B is in view | only the right account moves; everything follows | B 67 210 → 65 709,75, Beta on B 26 000 → 24 499,75, A untouched; then A 55 603 → 53 603, Acme on A 50 000 → 48 000, B untouched, chip stays B. Dashboard cards and both client ledgers show the same. Row left without reload; Home 2 → 1 and panel "1 across 1 account" in soft navigation; panel "2 across 2 accounts" → empty text; Pending Approvals tile stays the account's own (A 1, B 0); Home 0 | 03, 03b | PASS |
| 3 | Dual approval | two people, second status, threshold | R1 500 on D: Alice → toast "Approval recorded — 1 of 2 approvals…", "Needs a second approval", "Approved by you" disabled + "A different member must give the second approval", nothing posted, API 400 "Second approver must be different from the first approver"; Bob → APPROVED, −1 500. R1 000,00 dual; R999,99 single (Bob disabled, one approval is enough). D2: recorder Bob gives the first, Alice the second from the panel (4 → 3 across 2 accounts). Account made single after a first approval (A-3): "Needs approval", first approver may, recorder may not. 52 simultaneous approvals + DD-2: APPROVED, the completing member's list loses the row every time (DD-2: posted once, R1 100) | 04, 10, 11, 11b, `04-api-dual-first.json`, 04 png | PASS |
| 4 | Recorder in single mode; Reject | disabled, visible reason; Reject works | "A different member must approve this transaction." as title and described text; API 400 exact text; blank reason refused in the dialog; recorder rejects: row gone, REJECTED, reason stored, nothing posted | 03, 04, 03-page-bob-recorder | PASS |
| 5 | Carol | list, no Actions column, no buttons | page 3 rows, 9 columns; panel "3 across 2 accounts", no Actions; nav entry and palette; Reference link → row's account with the filter, Back returns; API list 200, approve and reject 403. Home has no trust widget for a Member (audience rule, unchanged) | 01b, 06 | PASS |
| 6 | Closed matter; two tabs | exact toast, then rejected; refusal + refresh | payment and allocation: error toast exactly "This matter is closed. Reopen it to post trust money to it.", nothing inline, row stays, rows and cash of B unchanged, Approve enabled again; Reject → REJECTED. Stale tab: toast "Transaction must be in AWAITING_APPROVAL status to be approved", list refreshed, one posting; same from the panel. Double click: one POST. Cover refusal as toast, row stays. Stale Reject: refusal inside the dialog (A-14; F-3). Transactions keeps its inline refusal | 06, 10 | PASS |
| 7 | Transactions line | n of other accounts; none when 0 | A 4, B 4 with five filter variants; D, C (closed), L 8; with 105 pending: 53 = psql; none at zero, without the filter, with status RECORDED / APPROVED; link → page; switching keeps the filter | 03, 04, 05, 07 | PASS |
| 8 | Home | firm-wide count, link; Open reconciliation keeps the default account | 0, 2, 1, 0, 8, 105, 22; href `…/approvals`; `reconciliation?account=<A>`; a custom role with VIEW_TRUST + FINANCIAL_VISIBILITY sees the count (20) | 01, 03, 04, 05, 07, 08, 09 | PASS |
| 9 | Nav, breadcrumb, palette, empty, paging | as brief | 8 Trust items, directly after Transactions, only active entry on the page and not active on Overview / Transactions / Client ledgers; breadcrumb; palette "approvals" → page; empty texts of page and panel. 23 rows: 20 + 3 = psql order, Next, Previous, Back; `?page=99`, `?page=2` → `?page=1`; abc, −1, 1.7, 99999999999999999999 no error; last row of page 2 approved, rejected, or stale → page 1. 105 rows: API size clamp 100, sort ignored, 105 distinct ids = psql order; panel 5 rows, "23 across 2 accounts", "105 awaiting approval" over 100 | 01, 01b, 07 | PASS |
| 10 | Closed account race; no capability; isolation | closed row disabled; 404; not listed | raise and close at once (first try): Closed badge, Approve disabled "Trust account is closed", Reject enabled and works; API approve 400 (cover check first); its Transactions read-only. Role without VIEW_TRUST: API 403, page HTTP 404 "Page not found", no panel, nav or palette entry. VIEW + APPROVE role: approves. Other organisation: 0 rows, the id is 404 | 06, 09, 09-closed-account-row | PASS |
| 11 | 1440, 1280, 1024, 390, light and dark, with L | no page-level scroll; sticky Actions | no sideways page scroll on page, dashboard, Transactions, Home (32 measured); Approve / Reject and the reason always in the frame (first run; after the fix not at the widths in "Residual" below, D-122); L wraps, digits readable; Home row fits at 390; axe 4.11.3: 0 violations on page and panel (10 runs). First run: Amount and Approval were under the sticky Actions, **FAIL (F-1)**. After the fix (13, below): Amount and the Approval badge whole at 1280, 1366, 1440, 1920, page and panel, Alice and Bob, with and without L; Amount never covered by Actions at rest at any of 261 window widths; axe 0 violations (7 runs) | 08, 09, 10, 12 png; 13-* | PASS (after the fix) |
| 11k | Keyboard | reachable | Tab: reference, Approve, Reject per row, disabled Approve skipped (its reason is visible text); Enter approves, opens the dialog; focus see F-2 | 08 | PASS |
| 12 | Console, logs | clean | no console error but `MockAuthContextProvider: failed to fetch userinfo` (mock-auth fetch cut by the script's own navigation, seen on Home) and the expected 404 of the no-capability page; backend 2 ERROR, both F-4 (my wrong rate); frontend: one expected 403 line. API 9–21 ms for size 1 and 100 | `log-figures.txt`, 12 | PASS |

DEFERRED: module off (a vertical module cannot be switched off by the public API; IT); constant SQL count (no statement statistics in the stack; IT); the exact
"Trust account is closed" from the server (needs money on a closed account); read failure texts A-9 / A-25 and the unknown outcome A-24 (vitest).

## Findings
- **F-1 MEDIUM, new, FIXED in PR #1917** (after-evidence below; original finding unchanged) An approver cannot see all nine columns at any width: the table is 1 224 px or more, the frame 918 (1280), 1 078 (1440) or 1 182 (1920, content is capped), and the
  sticky Actions column (115 px; 171 px when a reason is shown) lies over the right end. Ordinary data, Alice, page **and** panel (12 log): 1024: Amount, Recorded by, Approval and Matter hidden;
  **1280: Amount is cut: R 250 000,00 reads "R 2", R 18 500,00 "R", R 400,00 nothing, right beside Approve** (with data that needs a wider Amount column, 06 png: R 400,00 reads "R 4");
  1366 Amount visible; 1440: Recorded by and Approval hidden (Recorded by partly); 1920: the Approval badge is cut
  ("Needs appr"). So "Needs a second approval" (the point of the column) needs a sideways scroll at every width. The scroll works. The Transactions register, same sticky pattern, shows every column from 1280 and its Amount at 1024.
  Repro: any pending row, viewport 1280 × 720, `/trust-accounting/approvals`. `PendingApprovalsTable.tsx` (column floors, order). 390: 308 px frame, 137–193 px left beside Actions; one column at a time. 12, 10, 06, 09-390 png.
- **F-2 LOW, mostly older** After Approve / Reject the row leaves and focus falls to BODY; Escape from the reject dialog also ends on BODY (no DialogTrigger in `ApprovalBadge`: same on Transactions, same code on origin/main). The list that empties under the keyboard is new.
- **F-3 LOW, new surface** A refused Reject (row already answered elsewhere) says so inside the dialog, but after Cancel the row stays listed until the next refresh (Approve's refusal does refresh). As designed in A-14. 06 log.
- **F-4 LOW, pre-existing** `POST /api/trust-accounts/{id}/investments` with `interestRate` above the check constraint (7 instead of 0.07) answers 500 (`chk_trust_invest_rate`), not 400. The UI divides by 100. Not in the diff.
- Note: a payment above the account's money can be raised (cover is checked at approval); unchanged.

## F-1 after the fix (2026-12-01)
Fresh e2e stack from this worktree (torn down after), fixtures `13-fixtures.mjs` (public API; amounts to R 9 999 999,99, single, "Needs a second approval", disabled reasons, an allocation, L),
probe `13-probe.mjs`: `13-before.txt` (15269ba10, reproduced), `13-after.txt` (the fix), `13-widths.txt` (before and after side by side). Node 20.11.1.

| Window (frame) | Alice, page: table before → after | Amount before → after | Approval before → after | Amount and Approve together |
|---|---|---|---|---|
| 1920 (1182) | 1314 → 1182 | full → full | hidden → full | at rest |
| 1440 (1078) | 1314 → 1078 | full → full | hidden → full | at rest |
| 1366 (1004) | 1314 → 1004 | cut → full | hidden → full | at rest |
| 1280 (918) | 1314 → 918 (floor 899) | hidden (Alice), cut (Bob) → full | hidden → full | at rest |
| 1024 (662) | 1314 → 899 | hidden → full; Actions not sticky | hidden → after scrolling | before: at scroll 408; after: at 234 (end of the scroll 237) |
| 390 (308) | 1314 → 899 | outside → outside, sticky as before | outside | before: at 762; after: at 428 |

The panel measures the same. Nine columns, X3 labels and order, none hidden; no page-level scroll. Sweep of 261 window widths 360 … 1920 (page and panel, Alice and Bob, with and without L):
covered by Actions at rest 0, never together 0, anything not whole from 1280 up 0, page scroll 0.
Residual, as any wide table: at windows about 660–714 and 930–996 the frame's own edge (not Actions, Approve is then out of view) cuts Amount at rest. At windows about 658–767 and 938–1145 (Actions not sticky) Approve needs a sideways scroll. From about 1146 to somewhere below 1280 Actions (sticky) covers the Approval badge at rest (seen at 1152), never Amount. Widths are of light mode; in dark the frame is 8 px wider, so the limits come 8 px earlier.
The shared metas and `STICKY_ACTIONS_CLASS` are unchanged (comment only in `trust-cells.tsx`), so the Transactions register and Recent Transactions are as they were.
Axe 4.11.3: 0 violations (page and panel at 1440, 1024, 390 light; page 1440 dark). Backend 0 ERROR, frontend 0 error lines.
PNG: `13-approvals-{1920,1440,1280,1024,390}`, `13-approvals-390-scrolled-dark`, `13-panel-1280`, `13-panel-dark-1280-L`.
