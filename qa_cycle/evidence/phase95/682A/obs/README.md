# 682A OBS — trust reports across every account (PR #1920, head b0025295a)

Run 2026-12-02 by the OBS agent. The E2E mock-auth stack was built fresh from this worktree (`e2e-down.sh && e2e-up.sh`, exit 0). Frontend :3001, backend :8081, Postgres :5433 (tenant `tenant_7d218705360b`). Driven with the Playwright MCP browser. Exports were saved from real browser downloads. Request and response payloads were captured with a Playwright response listener. psql was used read-only.

## Fixture (UI, with public API only where noted)

| Account | Label | Type | Built through |
|---|---|---|---|
| A | Mathebula & Partners Trust Account · ••••6789 | GENERAL, primary (seeded) | seed |
| B | Conveyancing Trust Account · ••••6543 | GENERAL | UI: Settings → Fees & Trust → Trust accounting → Add Account |
| C | Estates Trust Account · ••••2321 | GENERAL, **closed** | UI Add Account; closed with the UI Close dialog after it was zeroed |
| I | Call Deposit Investment · ••••7888 | INVESTMENT, section 86(3) | UI Add Account (basis 86(3)) |

Postings, all dated 2026-12-02:
- Deposits and payments were posted through the public API with Alice's token. Every payment was approved **in the UI by Bob** on Trust accounting → Approvals.
  - A: deposits 10 000 and 2 500, payment 1 200
  - B: deposits 7 000 and 800, payment 450
  - C: deposit 1 500, payment 1 500, so its balance is 0 before closing
- Section 86(3) placements were made through the API and approved in the UI by Bob:
  - A → I: 3 000
  - B → I: 500. This one was added for the shared-sweep check.
- Bank statements were set up through the API:
  - A: a December statement with an unrecorded R 50 service fee. A reconciliation at 2026-12-02 was created and calculated (adjusted bank 8 250 vs cashbook 8 300).
  - I: a statement with interest of 20 (recorded as FUND_INTEREST) and an LPFF transfer of 1 (recorded as FUND_SWEEP).
- For check 8, a custom role "Finance viewer (no trust)" with FINANCIAL_VISIBILITY only was created and assigned to Carol through the API.

Report period used: R&P 2026-12-01..2026-12-02. Section 35 FYE 2026-12-02. The fixture is dated today because A was seeded with openedDate = today.

## Results

| # | Check | Result | Evidence | Observed vs expected vs psql |
|---|---|---|---|---|
| 1 | R&P picker | **PASS** | `01-rp-picker-open.png`, `01-picker-network-no-full-number.txt` | Empty trigger: "All banking accounts", which is also the first item (checked). Options: `Mathebula & Partners Trust Account · ••••6789`, `Conveyancing Trust Account · ••••6543`, `Call Deposit Investment · ••••7888`, `Estates Trust Account · ••••2321 (Closed)`. None of the four full numbers appears in the page HTML or in any of the 33 document/RSC/server-action responses (the picker's server action response included). Running with nothing chosen sent `{"trust_account_id":"","dateFrom":"2026-12-01","dateTo":"2026-12-02"}` |
| 2 | Other pickers | **PASS** | `02-other-pickers.txt`, `02-picker-*.png` | section-35-data-pack, client-trust-balances, trust-position, trust-interest-charges-schedule and unidentified-deposits-age-analysis read "All trust accounts", shown first. client-ledger-statement, trust-reconciliation and investment-register read "Select a trust account…" with no all item; Run with nothing chosen gives "Trust Account is required" |
| 3 | R&P figures, A / B / all | **PASS** | `03-rp-all-run.png`, `03-rp-A.png`, `03-psql-rp-per-account.txt`; all-run `summary.blocks` captured from the browser's server-action response | The all-run has blocks A, B, C (C was used in the period, then closed). There is no block for I, though I's own run shows its 3 000 capital received. Receipts / payments / count per block, each equal to the account's own run and to psql: A 12 500 / 4 200 / 4; B 7 800 / 450 / 3; C 1 500 / 1 500 / 2. Grand total 21 800 / 6 150 / 9 = sum. First on-screen column: "TRUST ACCOUNT". Each block's running balance starts from 0 |
| 4 | R&P all-accounts exports | **PASS** | `04-rp-all-accounts.csv`, `04-rp-all-accounts.pdf` (+ `.pdf.txt`) | CSV header `Trust Account,Date,Reference,Type,Ledger,Client,Credit,Debit,Balance`; all 9 rows name their account. PDF has an `<h2>` per account label, that account's rows, "Total" (A 12 500 / 4 200; B 7 800 / 450; C 1 500 / 1 500) and "By ledger". It ends with "All banking accounts": Client 21 800 / 3 150, Section 86(3) investment 0 / 3 000, Total 21 800 / 6 150. No full number in either file |
| 5 | Closed account C | **PASS** | `05-rp-closed-C.png`, `03-psql-rp-per-account.txt` | Picker trigger: "Estates Trust Account · ••••2321 (Closed)". Own run: 1 500 / 1 500 / net 0 / 2 rows. psql: DEPOSIT 1 500 RECORDED, PAYMENT 1 500 APPROVED, account CLOSED 2026-12-02 |
| 6 | Section 35 firm-level, PDF + CSV | **PASS** (one LOW observation, OBS-1) | `06-s35-firm.{csv,pdf,pdf.txt}`, `06-s35-firm-with-sweep.{csv,pdf,pdf.txt}`, `06-s35-firm-run.png`, `06-client-trust-balances-firmwide.png`, `06-psql-s35-firm.txt` | See "Check 6 detail" below |
| 6b | Shared investment account's sweep printed once | **PASS** | `06-s35-firm-with-sweep.*` | I is funded from A and B. Its sweep STMT-2-20261202 (−1,00) appears once, under "Fund sweeps and their statement lines (Rule 54.14.16) — Call Deposit Investment · ••••7888" (CSV 1 occurrence, PDF 1). A, B and C each print "None in the financial year" |
| 7 | Section 35 for A only, unchanged vs main | **PASS** | `07-s35-A-only.{csv,pdf,pdf.txt,png}`, `07-s35-A-vs-golden.txt` | Parts in the golden order, part names without labels, schedule rows with the bare account name, the creditors part is A's own (Acme 11 300 + placements −3 000 = 8 300), and there are no firm comparison rows. Differences come only from the fixture: 86(3) here vs 86(4) in the golden, and a reconciliation exists here |
| 8 | Roles | **PASS** (one pre-existing LOW observation, OBS-2) | `08-carol-s35.png`, `08-roles-carol-api.txt`, `08-no-view-trust-s35.png` | Carol (Member: VIEW_TRUST, no FINANCIAL_VISIBILITY) sees "You don't have access to Reports" on /reports, /reports/trust-receipts-payments and /reports/section-35-data-pack. The API gives her 403 (FINANCIAL_VISIBILITY gate). With the no-VIEW_TRUST role, all six firm-wide calls (R&P and S35: execute, CSV, PDF) return **403 "This report requires the VIEW_TRUST capability"**. Alice gets 200 on all six |
| 9 | Clean run | **PASS** for 682A paths | `09-backend-log-scan.txt` | Backend ERROR-level lines: 0 after the seed; 1 at the end. That 1 is my own malformed fixture call (investment `interestRate: 7.25` → DB check → 500; OBS-3, not a report path). There are zero ERROR lines from any picker, run or export. Browser console: one error, only on the no-VIEW_TRUST deep link (OBS-2); none in any Alice or Bob session |

### Check 6 detail (second run, after the sweep fixture; the first run matches apart from the sweep and B's placement)

- **Part (1)**: "Trust Receipts & Payments — {label}" for A, B, C, in account order. Each block has its own rows and Total (A 8 300, B 6 850, C 0,00).
- **Part (2)**: one "Trust creditors (Rule 54.15)" section.
  - Rows: Acme Corp 18 650, then four "Legal Practitioners' Fidelity Fund — interest and charges" lines (19, 0, 0, 0). Total 18 669.
  - After the Total: "Trust creditors, all accounts" 18 669, "Trust banking accounts and investment accounts" 18 619, **"Difference" 50,00** (= first − second).
  - The client-trust-balances run in the browser (all accounts, as at 2026-12-02) agrees: `creditorTotal 18669`, `bankTotal 15100`, `investmentAccountTotal 3519`, `difference 50`. The first run, before the sweep: 18 650 / 18 600 / 50, the same in both reports.
  - psql agrees:
    - Creditors 18 669: Acme 11 300 on A + 7 350 on B + 0 on C, plus the Fund 20 − 1.
    - Held 18 619: A's adjusted bank 8 250 + B's cashbook 6 850 + C 0 + I 3 519.
  - P-10, expected until 683A: the closed account C is in the creditors note ("Estates Trust Account · ••••2321: Not locked…") and has a Fund line. The Fund lines carry no account name (the firm-wide client-trust-balances rows as they are today).
- **Part (3)**: "Trust Reconciliation — {label}" for A (full breakdown, −50 differences), B and C ("No reconciliation found on or before financial year end").
- **Part (4)**: "Section 86(3) Investments (Firm Discretion)", once. CD-0099 3 000 and CD-0100 500, each once. Total 3 500.
- **Part (5)**: one schedule section with one block per account (B, C, A, I). Labels carry `· ••••last4`.
- **Part (6)**: one heading pair per banking account (A, B, C, in account order), then per investment account (I).
- **Part (7)**: once.
- No full account number in either CSV or PDF.

## Observations (none blocks 682A)

| # | What | Repro | Scope / severity |
|---|---|---|---|
| OBS-1 | The firm-level Section 35 pack lists accounts in two different orders. Parts (1), (3) and (6) use the account order: A (primary), B, C, then I. Part (5), the schedule, uses section then name: Conveyancing, Estates, Mathebula, then Call Deposit. The creditors note follows the client-trust-balances `accounts` order (Call Deposit, Conveyancing, Estates, Mathebula). D-198 calls part (5)'s list "the banking accounts in the account order", but `TrustInterestChargesScheduleQuery.blocks` (unchanged, `:228-235`) re-sorts it. The figures are right; only the order differs | Firm with a primary account whose name sorts after another banking account's; run Section 35 with "All trust accounts"; compare the order of the part (1) headings with the part (5) rows (`06-s35-firm.pdf.txt` lines 4/11/17 vs 61+) | 682A's new firm pack shows it; the sort itself is old. LOW, presentation. Orchestrator call: accept, or follow up |
| OBS-2 | A user with FINANCIAL_VISIBILITY but no VIEW_TRUST who deep-links to `/reports/section-35-data-pack` gets the "Something went wrong" crash panel (React #441 in the console), not the permission page. `GET /api/report-definitions/{slug}` returns 403 VIEW_TRUST and `handleApiError` throws. The page only pre-checks FINANCIAL_VISIBILITY | Custom role with FINANCIAL_VISIBILITY only; open `/org/{slug}/reports/section-35-data-pack` (`08-no-view-trust-s35.png`; frontend log "ApiError: This report requires the VIEW_TRUST capability") | Pre-existing: `reports/[reportSlug]/page.tsx` and the backend gate are unchanged on this branch. Out of 682A scope. LOW. Same class as K-64 |
| OBS-3 | `POST /api/trust-accounts/{id}/investments` with `interestRate: 7.25` returns 500: the DB check `chk_trust_invest_rate` (0..1) fires instead of a 400 validation error | API call as in the repro; backend log ERROR at 02:04:27Z | Pre-existing, outside 682A (investments API; the UI form presumably sends a fraction). LOW |
| OBS-4 | After a run, changing the picker (for example back to "All banking accounts") without re-running and then pressing Export downloads the **last run's** parameters (observed: a CSV for Call Deposit Investment while the trigger read "All banking accounts"). `ReportRunner` exports `currentParams` from the last run | Run R&P for one account, choose "All banking accounts", press Export CSV without Run | Pre-existing (`report-runner.tsx` unchanged). LOW, UX |

## Not done

- Nothing in the OBS script is DEFERRED. The optional non-zero Difference sub-check and the shared-sweep sub-check were both run.
