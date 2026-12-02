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

Test-helper note (LOW, test quality; not fixed here — the helper is exit-month's):

| ID | Sev | What | Where | Disposition |
|---|---|---|---|---|
| F-684A-1 | LOW (test quality) | `evidenceShot` hung until the 300 s test timeout on Settings → Trust accounting after the "Show closed accounts" switch was clicked: its `waitForFunction(() => window.scrollY === 0 && window.scrollX === 0)` has no timeout and never settled there (reproduced once, attempt 6; likely a fractional scroll offset at `deviceScaleFactor: 2` — not investigated further) | `frontend/e2e/helpers/trust-balanced-month.ts:265` | the two-accounts spec takes a plain `page.screenshot` for that one capture; follow-up: bound the wait or compare with a tolerance |

Environment note: attempt 4 never reached the app — the Docker VM disk was full
("initdb: … No space left on device" in `e2e-postgres`); dangling images and build cache older than
24 h were pruned (`docker image prune -f`, `docker builder prune --filter until=24h`) and the next
fresh stack came up.
