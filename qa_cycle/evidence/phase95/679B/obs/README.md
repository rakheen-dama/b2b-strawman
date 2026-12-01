# 679B OBS — PR #1916, head 9794c52d34f347b3b7e34191cd2b53d270da2395 (2026-12-01)

Fresh e2e mock-auth stack built from this worktree by the orchestrator (`/tmp/679B-up.done` = 0; left up). Chromium through the Playwright library,
node 20.11.1. Fixtures only through the UI and public APIs (incl. `POST /internal/orgs/provision`); psql read-only. Scripts and logs `01` … `14`
(`lib.mjs`, `browser.mjs` from 679A; `common.mjs`), run in that order.

Script checks: 968 PASS, 15 FAIL of 983. The FAIL lines: 06 `6i` and 07 `7g` are observer mistakes (a CSV with an amount on the Opening Balance row; an
expected list one element short, the observed values are right); 08c `4h` is F-1; twelve in 11 are two causes (F-2, F-3), each repeated.
Three runs stopped at an observer error and were continued in a second script (05 → 05b, 06 → 06b, 08 → 08c); the console list of those three first
halves was not printed. The "390 dark" block of 11 was rendered light (theme not applied); dark was observed in 13.

Accounts: A = Mathebula & Partners Trust Account ····6789 (seeded primary) · B = Obs B Trust ····2222 (created in Settings) · C ····7777 closed, with a
completed August and a locked list · I3 / I4 investment (86(3) / 86(4)) · L ····8888, 100 characters with a 70-character word · M, N closed during the
run · foreign = ForeignFirm Trust in `obs-foreign-679b` · `obs-empty-679b`. Clients Acme, Beta (B), Gamma (A only).

| # | Check | Observed | Result | Artefact |
|---|---|---|---|---|
| 1 | Seven screens (transactions, ledgers, card, card of Gamma, other creditors, reconciliation, new) × default, A, B, foreign, unknown uuid, garbage, `all`, investment, closed | chip, notice verbatim (`role=status`), URL kept; counts, rows, balances, cards, memos = psql = API. Investment allowed on other creditors, reconciliation, new; notice elsewhere. Gamma on B: zero card. Row and list links carry the account in view. Repeated param: first wins, links name it once | PASS | 03 log, 03 png, 14 |
| 1b | Monthly list detail, three lists × seven `?account=` values | the list's own chip (Closed badge on C), no notice, no switcher; back link names the list's account; total = psql | PASS | 03 log |
| 2 | Switch A↔B on six screens | kept / dropped params as §6.2 (incl. `highlight`, `itemsPage`, `statementId` …); reload, new tab, Back, Forward; toggle off keeps the account; keyboard (Enter, typeahead, Enter); three in a row: last wins. Focus stays on the trigger, on the wizard it goes to BODY (F-679B-5, known) | PASS | 04 log, 14 |
| 3 | Ten dialogs | exact "Into / From / On: {name · ••••last4}", one `<p>` after the title, no input in it. On B also the five on A, Place on A and from All, Withdraw from All | PASS | 05, 05b, 06, 06b, 07; 05, 06 png |
| 3p | Posted on B | deposit, payment, transfer (both legs), fee transfer, refund, allocate, pay to Fund (Bob approves in the UI), place 86(4) and 86(3), withdraw (R200 back on B), statement lines (unidentified, interest, charge): every row on B in psql, every other banking account unchanged. 86(4) interest through the wizard on I4. "Record interest" dialog of the register opened, not posted (not one of the ten) | PASS | 05, 05b, 06b |
| 3c | TrustBalanceCard (matter and client Trust tab) | its three dialogs name A | PASS | 10 log, 10 png |
| 4 | Stale tabs, Back | dialog on B, M made primary in another tab: row on B; dialog on the default M, A made primary elsewhere: row on M, page then shows A; M closed elsewhere: "Trust account is closed", nothing posted, read-only after reload. Back / Forward with each of seven dialogs open: closes, nothing posted, no overlay left; a new dialog is empty. Submit held 4 s + Back: one POST, row on the account it named. URL typed: nothing posted | PASS | 08, 08c |
| 4h | Switch while a Client ID is being typed and the new page is slow | the switch is undone | FAIL, LOW F-1 | 08c log |
| 5 | Closed C, Alice, nine screens + list | notice, Closed badge; no Record / Approve / Reverse / memo / Correct / Allocate / Pay / New / Place (a memo and a draft had been put there through the API). `new?account=C`: header, notice, back link, no wizard. The draft (made through the API, D-45) is listed, no link or button in its row. The firm-wide open statements of other, open accounts keep their Discard below (A-12) | PASS | 09 log, 09 png |
| 6 | A full month on B through the wizard | October: upload, match, record ×3 (draft), November: whole month, completed, list locked; Done → B's history (3); A's history still 1, A's rows unchanged. After every step and record (server refresh) step, account and upload result are kept. I4: completed, its history shows 1 | PASS | 06, 06b, 06 png |
| 6s | Switch in the middle | step 1 without a statement: no question, period end cleared; steps 2, 3, 4 and step 1 with a statement: the text of A-3; Cancel keeps step, statement, match result, trigger text; "Show closed accounts" never asks and keeps step 4; OK: other account, step 1, empty; statement and draft stay on A; returning continues the same draft. Late upload + switch: not shown on B, stored on its account. Back link: no question (A-3). Closed account chosen: no wizard | PASS (F-4) | 07 log |
| 7 | Dashboard of B, home | Record Transaction → B's Transactions, deposit from there on B; Client Ledgers, View all carry B; integrity link opens the flagged account; home "Open reconciliation" carries A. One integrity flag existed at that moment | PASS | 09 log, 09 png |
| 8 | Filters, pagers, month | status, type, dates, client id, search, non-zero, page 2 (transactions 20/page, history, Fund ledger, unidentified items, memo year, reconciliation history 26 rows on C) keep account and closed; out-of-range link keeps it; count under all filters = psql. Typing and switching inside 500 ms, normal speed: the old account is not pushed back | PASS | 04 log, 14 |
| 9 | Other firms | one account: chip only, every screen; no account: X3 on nine URLs; investment only: X3 on banking pages, the account itself on the three `any` pages; one open + one closed: toggle without select; another tenant's id: notice | PASS | 01, 13 logs, 01, 13 png |
| 10 | 1280 / 390 with L | nine screens, ten dialogs, Place menu, switcher list: inside the viewport, no sideways scroll except F-2, F-3; ••••8888 readable; F-679A-14 (dashboard, chip wraps) and -15 (menu 390 wide, wraps) fixed, but see F-5. Dark chip and line: white on near-black | PASS except F-2, F-3, F-5 | 11, 12, 13 logs; 11, 12, 13 png |
| 11 | Print Statement | B, A and closed C download; the rows of C and of B (first page) are that account's (looked at); a switch clears typed dates | PASS (F-6) | 09 log, 09-statement png |
| 12 | Roles | Bob = Alice on nine screens × A, B, closed; Carol: reads, switches, no write button; deposit and reconciliation 403. "Same as before" is by capability, the old build was not run | PASS | 10 log |
| 13 | Console, logs | no console error, warning, page error, hydration message or HTTP >= 400 in any completed script (01–14; 12 did not print its console); backend 0 ERROR; frontend start-up lines only | PASS | log-figures.txt |
| 14 | Full account numbers | seven screens and the list detail (wizard included), all nine `?account=` values: none of seven numbers in any HTML / RSC / JSON. Pre-existing XC-2: Investments carries I3, I4 (`investmentAccounts` of Place). Server action answers of the postings were not scanned | PASS | 03 log |

DEFERRED: Carol without VIEW_TRUST (unchanged gate, 679A check 20); a HELD unidentified deposit or a pending payment on a closed account (the close guard
does not let one exist; vitest); a PayToFund over one year old. Not observed: a comparison with the base build.

## Findings
- **F-1 LOW, new** Transactions: on B type a Client ID, within 500 ms choose A while A's page takes longer than the rest of the 500 ms (2.5 s in 08c). The timer
  fires before B's filters unmount, pushes `account=<B>&customerId=…` and cancels the switch; chip, URL and dialogs say B (nothing posts wrongly). At normal
  speed it does not happen (04 `8l`). `transaction-filters.tsx`: the timer is cleared on unmount only.
- **F-2 LOW, pre-existing** 390 px, `reconciliation/new` scrolls sideways (432) with any name, also A's: the step indicator. Same markup at c16cadb38 (`new/page.tsx:683-`).
- **F-3 LOW, pre-existing** 390 px, monthly list detail with the long unbroken name: the description under the title runs out (954). The text is
  unchanged (c16cadb38 `lists/[listId]/page.tsx:69`); A's and B's lists: 390. 12 png.
- **F-4 MEDIUM, pre-existing, easier to reach now** A reconciliation with a line recorded from the statement cannot be taken up again in the UI. Wizard on A, period
  30 Nov, upload, match, record one line, switch, OK, switch back, same period, upload: "1 line of this statement was recorded from the statement and
  created trust entries. Unmatch it first, which reverses those entries." Unmatch exists only in the step that can no longer be opened; Discard is
  refused ("The draft reconciliation to … uses this statement"). A statement to another end date is accepted and takes the draft over, but the rows matched
  before are not offered (0 of 3 lines). The same without any switch by leaving the page (06 → 06b), and no backend file is in the diff. Before, the
  account could only be changed on step 1; the question's "This reconciliation starts again from the first step" does not hold once a line is recorded. 07 `7i2`, 06b, 13 loose end 3, 06-replace-refused png.
- **F-5 LOW, new look of F-679A-14** the chip on five lines: the rounded-full Badge clips the corners, the "O" of "Obs L" is cut and one of the four dots (digits readable). 11 png.
- **F-6 MEDIUM, pre-existing** the printed Client Ledger Statement names neither the trust account nor the client (title, period and rows only), so the statements of
  one client on two accounts are told apart by their rows alone; the file name has the client id and dates (F-679B-7). 09-statement-closed png. Backend, not in the diff.
- **F-7 LOW, pre-existing** an account with an imported, unreconciled statement can be closed (N: 200); its statement is then in no list (open statements are of open
  accounts, as at base) while an unresolved line keeps its integrity flag and leads to the closed, read-only history (seen on C). 09 log, 13 loose end 1.
- **F-8 LOW, pre-existing** Carol (no MANAGE_TRUST) can open the wizard by URL; the upload is refused ("Insufficient permissions for this operation"). 13 loose end 2.
- F-679B-3, -5 seen as written in found.md.
- Observation: a client's Trust Statement document used A among four accounts (backend WARN `ClientTrustStatementContext`), seen in the log only.

Round 2 (head fe882bb0f): [round2/README.md](round2/README.md).
