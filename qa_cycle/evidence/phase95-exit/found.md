# Phase 95 exit (684A) — found while building the capstone specs

No product defect was found by 684.1–684.3: every month step, figure, refusal, notice and member
view of `trust-two-accounts.spec.ts` was observed as specified, and exit-month / take-on are green
after the D-1 rewrite and the B-1 removal (`suites/README.md`). No `test.fixme` was added.

What differed from the brief, each resolved against the product's own code (not a defect):

| # | Where | Brief said | The product does (file) | Spec now asserts |
|---|---|---|---|---|
| N-1 | Close A while the client holds R 100 000,00 | one blocker, CLIENT_BALANCES | two blockers: CLIENT_BALANCES and CASHBOOK "The cashbook still shows R100 000,00. It must be zero before the account closes." (`TrustAccountCloseGuard`) | both, exact text (attempt 5) |
| N-2 | Carol on Settings → Trust accounting | "You do not have permission to manage trust accounting settings." | the tab is not offered to a member: "You don't have access to Trust accounting — showing Rates instead." (`components/settings/settings-family-page.tsx:109`); the tab's own sentence is never reached | the settings-family notice and no `trust-accounts-section` (attempt 7) |
| N-3 | Carol on the client page | Fees → Trust via the sub-tab menu | a member's Fees group has only the Trust sub-tab, so the group trigger is the tab (no menu) | `openClientTrustTab(carol, true)` (attempt 8) |
| N-4 | take-on step 15 / 17 Mailpit (R-3) | "Mailpit unchanged" | the client deposit (recorded) and the client payment (approved) each send the portal contact "E2E Test Organization: Trust account activity" (`PortalEmailNotificationChannel`, pre-existing) | exactly those two emails (subject + recipient), then silence (D-238; take-on attempt 1) |
| N-5 | SoA / CTS previews | rows named by the account label | the per-account "Trust accounts" table **and** the activity tables both name the account in their rows | rows of the table with a "Total held in trust" column, cell by cell (attempts 1–3) |

Test-helper notes (LOW, test quality; not fixed in 684A — F-684A-1's helper is exit-month's):

| ID | Sev | What | Where | Disposition |
|---|---|---|---|---|
| F-684A-1 | LOW (test quality) | `evidenceShot` hung until the 300 s test timeout on Settings → Trust accounting after the "Show closed accounts" switch was clicked: its `waitForFunction(() => window.scrollY === 0 && window.scrollX === 0)` has no timeout and never settled there (reproduced once, attempt 6; likely a fractional scroll offset at `deviceScaleFactor: 2` — not investigated further) | `frontend/e2e/helpers/trust-balanced-month.ts:265` | the two-accounts spec takes a plain `page.screenshot` for that one capture; follow-up: bound the wait or compare with a tolerance |
| F-684A-2 | LOW (test quality, refactor) | PR #1924 review M3: the D-234 copies duplicate the posting / reconciliation helpers across the trust specs — `recordClientPosting`, `rowId`, `bobApproves`, `openTransactions`, `reconcile`, `expectRecon`, `completeAndLock` in both `trust-balanced-month.spec.ts` and `trust-two-accounts.spec.ts` (`approveAndSend` also in `day-30-billing.spec.ts`); take-on's `openTransactionsOnG` / `postOnG` are the same pattern again; `MAILPIT_URL` is redefined in `take-on.spec.ts:312` beside `helpers/take-on.ts:51`; A's label literal is in both `TWO_ACCOUNTS.a.label` (`helpers/seed.ts:43`) and exit-month's `G_LABEL` (`trust-balanced-month.spec.ts:93`) | the three specs above | Follow-up PR (not in 684A, D-234 kept): export account-aware helpers (`?account=<id>` + the expected `dialog-account-line`) from `helpers/trust-balanced-month.ts`, import them in the three specs, import `MAILPIT_URL` from `helpers/take-on.ts`, derive `G_LABEL` from `TWO_ACCOUNTS.a.label`; re-run exit-month, two-accounts and take-on on fresh stacks |

Environment note: attempt 4 never reached the app — the Docker VM disk was full
("initdb: … No space left on device" in `e2e-postgres`); dangling images and build cache older than
24 h were pruned (`docker image prune -f`, `docker builder prune --filter until=24h`) and the next
fresh stack came up.

## Found by the QA pass (684.4–684.6, stack O and the suite stacks)

No new HIGH or MEDIUM. One LOW observation. Seen in the CSV and the PDF of the stack-O export
(`03-browser.mjs` run 3), and independently in 682A's own evidence on another stack
(`$EV/682A/obs/06-s35-firm.csv`: "Firm (section 86(3)) · Investec CD-0099", the number as typed); the
line is a plain concatenation, so it is deterministic:

| ID | Sev | What | Where | Disposition |
|---|---|---|---|---|
| G95-1 | LOW (assigned), pre-existing (D-14, Phase 92) | The firm-level Section 35 Data Pack's "Section 86(4) Investments (Client Instruction)" line prints the placement's account number **in full**: CSV `Mlambo Family Trust · Standard Bank 62000000077,20000.00`, PDF the same. The spec typed investment account I's number as the placement's "Account Number", and every Phase 95 surface shows I as `••••0077`. The line is `institution + " " + accountNumber` of the `trust_investments` row, not a trust-account label | `backend/…/trustaccounting/report/Section35DataPackQuery.java:886-888`; `obs/docs/682-s35-firm.csv:50`, `obs/docs/682-s35-firm.pdf.txt:70` | Not a Phase 95 regression (682A did not change the line). XC-2 family (with F-681A-3, F-683B-2): whether an auditor's data pack may print full investment account numbers is a founder / RG-2 question. No fix in 684A; follow-up only if ruled |

Not defects (checked against the code; details in `obs-per-epic.md` and `race-demo/README.md`):
- "Trust creditors, all accounts" with `periodEnd=2026-12-31` shows November: a future month end falls
  back to the default by design (`all-accounts/page.tsx:52`); heading and picker name the month.
- 684.5 R3: the approval of the raced payment is refused by the server's cover check ("Insufficient
  trust balance … Available: R0,00") before the closed-account check — identical to 680A. The UI's
  Approve is disabled with "Trust account is closed".
- The SoA download from the matter's Statements tab never arrives on the e2e stack (presigned host
  `localhost:4567` unreachable from the frontend container; known, `test.fixme` in depth-ii).
- Seen again, already recorded: F-681B-1 (Statements tab "Trust balance held R 125 000,00" — general
  only — beside the SoA's "Total held in trust, all accounts: R145 000,00"); F-681B-3 (CTS header
  "Trust Account: E2E Test Organization — Section 86(2) trust account"); 682B obs #3 (MCP
  `list_trust_transactions` without `customerId` → "structuredContent does not match tool
  outputSchema"); XC-2 (Settings rows print `Standard Bank · 051001 · 6200009911`, visible behind the
  dialog in `race-demo/R1a-…png`).
