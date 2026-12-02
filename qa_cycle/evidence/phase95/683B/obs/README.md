# 683B OBS — stored firm-wide monthly trust creditors list (PR #1923, head 806062475)

Run on 2026-12-02 between 08:35 and 08:46Z by the OBS agent, on the E2E mock-auth stack the orchestrator built from this worktree. I did not rebuild or reseed it. Services: frontend :3001, backend :8081, Postgres :5433, tenant schema `tenant_7d218705360b`.

How the run was driven:
- **Browser.** The Playwright MCP browser drove everything. Alice was in the default context; Bob and Carol were each in their own isolated context.
- **Screenshot location.** The MCP server may only write under the main checkout's `.playwright-mcp/`. Screenshots and the CSV uploads were written there first and then copied here.
- **Driver scripts.** The step scripts (reconciliation wizard, deposit dialog) are in `drivers/`. They click through the real UI.
- **psql** was read-only (`SET default_transaction_read_only = on`). There were **no SQL writes**.
- **API checks.** These were GET-only. `api-snap.sh` used the browser session's own `mock-auth-token` cookie (Alice's, then Carol's) as the Bearer token.

## Fixture (all through the UI)

| Account | Label | How |
|---|---|---|
| A | Mathebula & Partners Trust Account · ••••6789 (GENERAL, primary, seeded) | Settings › Fees & Trust › Trust accounting › Edit: opened date changed from 2026-12-02 to 2026-10-01 |
| B | Conveyancing Trust Account · ••••4321 (GENERAL) | Add Account, opened 2026-10-01, number 6200004321 |
| I | Surplus Investment Account · ••••8888 (INVESTMENT, s86(3) FIRM_DISCRETION) | Add Account, opened 2026-10-01, number 6200008888 |

Entries:

| Entry | Account | Date | Amount | How | Recorded (posted_at, UTC) |
|---|---|---|---|---|---|
| Deposit OBS683B-A-OCT (Acme) | A | 5 Oct | 10 000 | Record Deposit dialog | 08:37:26 |
| Deposit OBS683B-B-OCT (Acme) | B | 12 Oct | 3 000 | Record Deposit dialog | 08:37:39 |
| s86(3) placement INV-39A77861 | A → I | 15 Oct | 2 000 | Investments › Place Investment (Alice), approved by Bob on the Approvals page | 08:38:17 |
| Deposit OBS683B-A-NOV (Acme) | A | 5 Nov | 1 000 | Record Deposit | 08:41:54 |
| Deposit OBS683B-B-NOV (Acme) | B | 12 Nov | 500 | Record Deposit | 08:42:01 |
| **Late** s86(3) placement INV-B6F1781F | A → I | 20 Nov | 1 500 | Place Investment + Bob approves, **after A's Nov lock (08:42:24)** | 08:42:42 |
| **Back-dated** deposit OBS683B-A-OCT-LATE (Acme) | A | 25 Oct | 400 | Record Deposit, **after the Oct firm row was stored** | 08:43:52 |

- **Reconciliations.** All six went through the UI wizard: period end, CSV upload, Run Auto-Match, Review, Complete. The CSVs are `01-statement-*-oct.csv` and `10-statement-*-nov.csv`. Each wizard said "Reconciliation is balanced" and "{Month} 2026 list locked". No toast or error appeared on any of them.
- **Order change, stated plainly.** I ran step 3 (November) **before** step 2 (the back-dated October entry). Had I posted the October deposit first, A's November cash book would have contained an October-dated line that A's November bank statement would also have to carry. Doing November first kept the November fixture free of that line. Step 2 still happened after the October row was stored, which is all the check needs.
- **Nothing went through REST instead of the UI.** The only non-UI calls were GET reads, used as evidence.

## Results

| # | Check | Expected | Observed | Result | Evidence |
|---|---|---|---|---|---|
| 1a | Live before the last lock | Live view, no "Locked", no "Not stored" | With none locked, then A locked, then A+B locked: strip shows "Reconciled and locked 02 Dec 2026" / "Not locked — …"; neither `Locked {date}` nor "Not stored" is present. Comparison: creditors 13 000 / banking 11 000 / investment 2 000 / difference 0 | PASS | `01-oct-live-none-locked.png`, `02-oct-page-A-locked-B-I-not.png`, `03-oct-page-A-B-locked-I-not.png`; `trust_firm_monthly_lists` count 0 before I completed |
| 1b | Last completion (I, Oct) stores the row | Completion succeeds; page shows "Locked {date}", frozen rows and totals | I's wizard: "October 2026 list locked — R 2 000,00 …", no toast. The page shows "Locked 02 Dec 2026" (`data-testid=firm-list-stored`). All 3 accounts read "Reconciled and locked 02 Dec 2026". Comparison 13 000 / 11 000 / 2 000 / 0. Rows: Acme Corp · Client · 2 accounts · 13 000, plus 3 Fund lines at 0 | PASS | `04-I-oct-reconciliation-complete.png`, `05-oct-page-stored.png` |
| 1c | DB: exactly one row | 1 row for 2026-10-31; creditor_total = Σ rows = Σ per-account lists | One row `48f7f1ee…`: creditor_total 13 000.00, bank_total 11 000.00, investment_account_total 2 000.00, difference 0.00, locked_at 08:40:08.62. Σ lines.total = 13 000; Σ accounts.creditorTotal = 8 000 + 3 000 + 2 000 = 13 000. The frozen accounts carry the per-account `monthlyListId`s | PASS | `05-db-oct-stored.txt`, `17-db-oct-row-after-backdated-entry.txt` (sum query) |
| 1d | Ties to the per-account locked lists | The figures agree | A's list: Acme 10 000, Fund 0, s86(3) placements −2 000, **total 8 000**. B's list: Acme 3 000, **total 3 000**. I's list: held for the firm's trust creditors 2 000, **total 2 000**. Firm Acme 13 000 = 10 000 (A) + 3 000 (B). The ±2 000 placement nets to nil firm-wide, which matches the page note. Bank 11 000 = A adjusted 8 000 + B 3 000; investment 2 000 = I | PASS | `06-{A,B,I}-oct-monthly-list.png`, `05-db-oct-stored.txt` |
| 1e | Audit `trust_firm_monthly_list.locked` | Present | Audit trail UI: "Firm-wide monthly trust creditor list locked · Alice Owner · Firm-wide monthly trust creditor list 48f7f1ee". DB: one event, details `{period_end 2026-10-31, account_count 3, creditor_total 13000.00, actor_name Alice Owner}` | PASS | `07-audit-log-firm-list-locked.png`, `05-db-oct-stored.txt` |
| 2 | Back-dated October entry after storing | Shown under the after-lock schedule; stored row unchanged | Page (Oct) still shows "Locked 02 Dec 2026" and the frozen 13 000 figures. "Entered after a list was locked" lists: A · ••••6789, 25 Oct 2026, entered 02 Dec 2026 10:43, Deposit, Acme Corp, OBS683B-A-OCT-LATE, R 400,00. DB row identical: same scalars and locked_at 08:40:08.621801, count still 1. `GET /api/trust-firm-monthly-lists/{id}` body is **byte-identical** before and after (diff empty). A's own October list also shows the entry and "now R 8 400,00, a change of R 400,00" | PASS | `16-oct-page-stored-after-backdated-entry.png`, `17-db-oct-row-after-backdated-entry.txt`, `08-…-api.txt` vs `18-…-api.txt`, `20-A-oct-list-after-backdated-entry.png` |
| 3a | Late entry between two locks: every completion succeeds | No error toast; all COMPLETED | A Nov (9 000), B Nov (3 500) and I Nov (3 500): each says "November 2026 list locked …", with no toast. DB: all 6 reconciliations COMPLETED, 6 `trust_monthly_lists` rows | PASS | `10-A-…`, `12-B-…`, `13-I-nov-reconciliation-complete.png`, `15-db-nov-not-stored.txt` |
| 3b | No row for 2026-11-30 | 0 rows | `count(*) where period_end='2026-11-30'` = 0. Only one `trust_firm_monthly_list.locked` audit event exists in total (October's) | PASS | `15-db-nov-not-stored.txt` |
| 3c | November page sentence | Exactly "Not stored: an entry dated in or before this month was recorded after one of the accounts was locked." | `data-testid=firm-list-not-stored` text is exactly that sentence. `firm-list-stored` is absent. Live view: 14 500 / 12 500 / 3 500 / **−1 500** (the P-1 s86(3) case, matching the characterisation). The after-lock schedule lists the A-side placement INV-B6F1781F −R 1 500,00. API: `fullyLocked` true, `storedList` null, `notStoredReason` = the sentence | PASS | `14-nov-page-not-stored.png`, `18-alice-after-nov-and-backdate-api.txt` |
| 4a | Carol (member, VIEW_TRUST) | View allowed, per the capability model; 683A OBS recorded Carol at 200 | Carol opens both months: October shows "Locked 02 Dec 2026" and 13 000; November shows the "Not stored" sentence. There are no buttons in `main`. API as Carol: list 200, `/{id}` 200, unknown id 404. This is consistent with 683A (Member has VIEW_TRUST; only VIEW_TRUST is required) | PASS | `19-carol-page-2026-10-31.png`, `19-carol-page-2026-11-30.png`, `19-carol-api.txt` |
| 4b | GET list / `{id}` / unknown id / no session | Stored row; 404 ProblemDetail; 401 | `GET /api/trust-firm-monthly-lists` returns 200, a bare array with 1 summary (periodEnd 2026-10-31, accountCount 3, creditorTotal 13000.00, lockedByName Alice Owner, lockedOn 2026-12-02). `/{id}` returns 200 with accounts, comparison and rows paged (default size 50, 4 rows); `size=2` gives 2 pages of 2. Unknown id returns 404 `{"title":"TrustFirmMonthlyList not found","detail":"No trustfirmmonthlylist found with id 00000000-…","status":404,"instance":…}`, as D-230 specifies. No session returns 401 | PASS | `08-alice-oct-stored-api.txt` |
| 5 | Labels `name · ••••last4`; no full account number | No full number on the page or in responses | Page labels: "Mathebula & Partners Trust Account · ••••6789", "Conveyancing Trust Account · ••••4321", "Surplus Investment Account · ••••8888". No full number (`0123456789`, `6200004321`, `6200008888`) in the DOM of either month or in any of the 79 HTML/RSC/JSON responses the page loaded. The API snapshots (Alice ×2, Carol) have 0 matches; the jsonb holds `accountNumberLast4` only | PASS | in-browser scan (recorded here), `api-snap.sh` grep output (0) in `08`/`18`/`19` |
| 6 | Backend log clean; "not stored" line has ids only | No ERROR or stack trace; ids only | Run window: 0 ERROR lines and no stack traces. The only WARNs are 4 `security.auth_failed` lines on `/api/trust-firm-monthly-lists`, all from my deliberate no-session probes. Hook line (INFO): `Firm monthly list for 2026-11-30 not stored: an entry was recorded after a lock (accounts [a2e70c23…, ed66bee8…, 4149eb65…])`. It has no amounts and matches D-228 word for word. Nothing was logged for the October store or the non-last completions, as D-228 says. Frontend container: 0 error lines | PASS | `21-backend-log-scan.txt`, `15-backend-log-nov-not-stored.txt` |

## Figures

| | A | B | I | Firm (stored row) |
|---|---|---|---|---|
| Oct per-account locked list `creditor_total` | 8 000 (client 10 000, s86(3) −2 000) | 3 000 | 2 000 (s86(3) held) | **13 000** (Acme 13 000 + 3 Fund lines at 0) |
| Oct money side | 8 000 | 3 000 | 2 000 | bank 11 000 + investment 2 000; difference 0 |
| Nov per-account locked list | 9 000 | 3 500 | 3 500 | not stored; live 14 500 / 12 500 / 3 500 / −1 500 |

Stored row `48f7f1ee-87fa-40f7-8317-064605687f72`: period_end 2026-10-31, creditor_total 13000.00, bank_total 11000.00, investment_account_total 2000.00, difference 0.00, locked_by `b75cffee…` (Alice), locked_at 2026-12-02 08:40:08.621801+00. accounts md5 `92eae8f3…`, lines md5 `4fbd9802…`, both taken after the back-dated entry. The scalar columns were unchanged from the read straight after storing.

## Observations (no defect filed)

| # | What | Assessment |
|---|---|---|
| O-1 | Before the last November lock (I still open), the page showed the late placement in the after-lock schedule but **no** "Not stored" line. The line appeared only once every in-scope account was locked | As designed: the brief's test "one of two locked → no row and no reason" |
| O-2 | The hook's INFO line lists **all** in-scope account ids, not only the account holding the late entry | Matches D-228 ("accounts [ids]"); ids only, so P-1 is met |
| O-3 | The Place Investment dialog's investment-account picker reads "Surplus Investment Account (Standard Bank 6200008888)", which is the full account number | Outside 683B. It is not on the all-accounts page or the firm-list API. It is earlier picker behaviour (648A), and the settings page shows full numbers too. Recorded for awareness only |
| O-4 | An s86(3) placement on a single-approval account still needed a second member (Bob) to approve it ("A different member must approve this transaction.") | Existing product rule; not 683B |

## Defects

None found in 683B. O-3 was later filed by the orchestrator in `../found.md` as F-683B-2 (LOW, pre-existing, since 648A).

## Not done / DEFERRED

Nothing in the brief is DEFERRED. A "not tied" store failure (the second sentence) can't be reached through the product UI, as the PR notes. I did not try to force one.
