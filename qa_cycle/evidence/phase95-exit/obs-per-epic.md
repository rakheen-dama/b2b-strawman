# Phase 95 exit (684A) — observed per epic (task 684.4)

QA pass on its own fresh e2e stack ("stack O"), after the builder's run of record: the two-accounts
spec was run again first, then the OBS scripts in [`obs/`](obs/), read-only except where named,
then the race and refusal demo (684.5, [`race-demo/`](race-demo/README.md)) last.

| | |
|---|---|
| Stack | `bash compose/scripts/e2e-down.sh && bash compose/scripts/e2e-up.sh` from this worktree at `0637bc8d0` (`run-of-record/stack-head.txt`, `stack-containers.txt`); heavy lock held; nothing ran on it before the spec |
| Spec on stack O | `pnpm test:e2e:two-accounts` → **13 passed** (53.1 s), 2026-12-02 11:33–11:34 UTC (`run-of-record/two-accounts-run.txt`, `run-window.txt`). Ids: `run-of-record/state.json`. Month **November 2026**, today 2026-12-02. Tenant `tenant_7d218705360b` |
| Browser | library Playwright (`obs/browser.mjs`, Chromium headless, `en-ZA`, Africa/Johannesburg), not the Playwright MCP (profile lock; never killed) |
| Figures | public GET APIs + read-only psql (`SET default_transaction_read_only = on`) — `obs/01-figures.txt` |
| Logs (spec + OBS + race window) | backend 311 lines: **0 ERROR**; 185 WARN = 176 pdfbox "fallback font" (known) + 4 `GlobalExceptionHandler` access-denied for Carol's page loads (Xero connection, unbilled summary — her role lacks them, expected) + 2 MCP `ToolInputValidator` (the deliberate 05 call without `customerId`) + 1 tax-number-missing draft invoice (fee note set-up) + 1 "No recipients found for DOCUMENT_GENERATED" + 1 Micrometer uri-tag cap. Frontend: 10 × "The destination stream closed early." (known). `run-of-record/backend-log-run-window.txt`, `frontend-log-run-window.txt` |
| Spec screenshots | the builder's run of record, `two-accounts-run/screenshots/` (same spec, same assertions; stack O's own copies stayed in `/tmp`, not duplicated) |

**Reading the Status column.** PASS = observed on stack O (spec assertion or OBS script), with the
artefact named. DEFERRED = not observable on this stack or in this fixture, with the reason and
where it *was* observed (a slice's own OBS is evidence of the slice, not of this exit run).

## Observed per epic

| Epic / slice | Step(s) of the run | Screenshot | Backend log line / API | psql figure (read-only) | File | Status |
|---|---|---|---|---|---|---|
| **678A** accounts | A's opened date moved to 1 Nov with **Edit** (spec 1); B created General, "Set as primary" visible + unticked, help text; I Investment, no box (spec 1) | `two-accounts-run/screenshots/01-settings-three-accounts.png` | `GET /api/trust-accounts`: A `isPrimary,isDefault` true, `openedDate` 2026-11-01 (spec asserts) | A/B/I opened 2026-11-01 (`obs/01-figures.txt`) | spec step 1 | PASS |
| 678A | Make B primary (spec 11) | — | `01-figures`: B `primary=true default=true` | B `is_primary t` | spec 11, `obs/01-figures.txt` [678A-2] | PASS |
| 678A | **Stale tab → message**: Bob makes C primary, Alice's stale page tries D → "The primary account has changed / Someone else changed the primary trust account. Reload to see the current primary." | `race-demo/R1a-alice-stale-make-primary-refused.png`, `R1b-bob-made-C-primary.png` | 409 → `make-primary-error` | primaries `1:Second Banking…` → `1:Race Demo C Account` → unchanged after Alice's try | `race-demo/05-race.txt` [R1] | PASS |
| 678A | Close A refused **with names** while the client holds R 100 000,00 (two blockers: client ledger "Mlambo Family Trust" + cashbook, found.md N-1) | `two-accounts-run/screenshots/11-close-A-refused.png` | — | — | spec 11 | PASS |
| 678A | Closed at zero (paid out today, Bob approves) → row read-only "Closed on 2 Dec 2026", no actions | `two-accounts-run/screenshots/11-settings-A-closed.png` | — | A `CLOSED`, closed 2026-12-02, `is_primary f` | spec 11, `obs/01-figures.txt` [678A-1] | PASS |
| 678A | **Auto-promotion toast**: closing the primary C with B the only other open banking account → toast "Second Banking Trust Account · ••••9911 is now the primary account." | `race-demo/R2c-close-C-primary-ready.png`, `R2d-close-C-promotion-toast.png` | — | primaries `1:Second Banking Trust Account` | `race-demo/05-race.txt` [R2c] | PASS |
| **679A / 679B** account in view | No `?account=` → the default (B) on the dashboard | `obs/shots/679-1-dashboard-default-B.png` | — | — | `obs/03-browser.txt` [679-1] | PASS |
| 679A/B | Closed id notice "{A} is closed. Its history is read-only." on Dashboard (no Record Transaction), Client ledgers, Reconciliation (November list-locked link kept, no New Reconciliation) | `obs/shots/679-2-…`, `679-4b-…`, `679-5-…` | — | — | `obs/03-browser.txt` [679-2, 679-4, 679-5] | PASS |
| 679A/B | **Switch A→B on Transactions**: on closed A (notice, read-only, no Record Transaction) → switcher → B (chip B, Record Transaction shown, URL `account=B`); Client ledgers on B list the client (opened by URL) | `obs/shots/679-3a-transactions-A-switcher-open.png`, `679-3b-transactions-switched-to-B.png`, `679-4a-client-ledgers-B.png` | — | — | `obs/03-browser.mjs:58-73` [679-3], `obs/03-browser.txt:4-5` [679-3], `:6` [679-4] | PASS |
| 679A/B | **Switch B→A, and the switcher on the other bank-side screens** | — | — | — | — | DEFERRED (D-684-6) — not driven at exit: A is closed by then, so the switcher lists it only after "Show closed accounts" is turned on, and `obs/03-browser.mjs` never turns it on; Dashboard, Client ledgers, Reconciliation and Investments were opened by URL (`?account=`), not through the switcher. Observed at 679A (`$EV/679A/obs/README.md` rows 2, 3, 8 — switch A → B and back, the closed toggle listing a closed account, the switch keeping it — and row c, "A → B → A by the switcher") and 679B (`$EV/679B/obs/README.md` row 2, "Switch A↔B on six screens", toggle off keeps the account) |
| 679A/B | Foreign id and I's id (wrong type) → "That trust account isn't available here. Showing {B}." | — | — | — | spec 12 | PASS |
| 679A/B | Every posting dialog names its account (`Into:` / `From:` / `On:`) — deposit A, deposit B, payment B, fee transfer B, placement B, unidentified On: B; payment A; race payments on B and D | — | — | — | spec 2–7, 11; `race-demo/05-race.txt` [R0, R2a] | PASS |
| 679A/B | Investments "All banking accounts": chip, Funding account column = B | `obs/shots/679-6-investments-all.png` | — | placement funded from B into I (`01-figures` investments row) | `obs/03-browser.txt` [679-6] | PASS |
| **680A** Awaiting approval | Payment on B raised by Alice (her Approve disabled), **approved by Bob from the page** with B's label in the Account column | `two-accounts-run/screenshots/03-awaiting-approval-payment-on-B.png` | — | PAY-B-001 APPROVED | spec 3 | PASS |
| 680A | Payment on B **approved from the dashboard panel** ("Awaiting approval · 1 across 1 account") → toast "Transaction approved" | `race-demo/R0a-bob-dashboard-panel-pending.png`, `R0b-bob-panel-approved-toast.png` | — | PAY-B-PANEL `APPROVED` | `race-demo/05-race.txt` [R0] | PASS |
| 680A | Carol sees the list without the Actions column, no Record on B | `two-accounts-run/screenshots/13-carol-awaiting-approval.png` | — | — | spec 13 | PASS |
| 680A | Closed-matter item refused with the message, then rejected | — | — | — | — | DEFERRED — not in this fixture (no closed matter); observed at 680A (`$EV/680A/obs/README.md`) |
| **681A** client | Trust tab: chooser defaults to A (most held), switched to B for the deposit and the fee transfer; rows A and B; hero tile "Across 2 accounts" with each label; total R 145 000,00 (spec 2, 4, 10). After A closed: tile R 45 000,00 (B only), rows B 25 000,00 + 20 000,00 = 45 000,00 and A "Closed" 0,00 | `two-accounts-run/screenshots/10-client-trust-tab.png`, `obs/shots/681-1-client-trust-tab-after-close.png` | `GET /api/clients/{id}/trust-balances`: B general 25 000, invested 20 000, total 45 000 | per-client sums (`01-figures`) | spec 2, 4, 10; `obs/03-browser.txt` [681-1] | PASS |
| 681A | A matter with two clients | — | — | — | — | DEFERRED — not in this fixture (one client); observed at 681A |
| **681B** SoA / CTS | SoA November (spec "Preview & Save"): per-account table A 100 000,00 / B 25 000,00 + 20 000,00 = 45 000,00, "Total held in trust, all accounts: R145 000,00" — preview (spec) and **PDF** (3 pages) | `two-accounts-run/screenshots/10-soa-preview.png` | `GET /api/generated-documents/{id}/download` 302 → presigned `localhost:4567` | — | `obs/04-soa-pdf.txt`, `obs/docs/soa-november.pdf` (+ `.txt`) | PASS for the SoA's content (preview in the spec, PDF over the API, the 681B route). **Not** an observed browser download: the Statements-tab download never arrives on the e2e stack (known, D-242); `obs/03-browser.txt` [681-2] printed `PASS`, which means "known limit reproduced" (NOTE at the end of that file; the script now prints `KNOWN-LIMIT`) |
| 681B | CTS (Generate Document → Client Trust Statement): both accounts and the total — preview (spec, as at the month: R 145 000,00) and **PDF downloaded in the browser** after the close (as at today: B 45 000,00, A 0,00, "Total held in trust, all accounts: R45 000,00", all lines incl. PAY-A-002) | `two-accounts-run/screenshots/10-cts-preview.png`, `obs/shots/681-3a-cts-preview-after-close.png` | — | — | `obs/03-browser.txt` [681-3], `obs/docs/cts-mlambo.pdf` (+ `.txt`) | PASS (header line "Trust Account: E2E Test Organization — Section 86(2) trust account" = carried F-681B-3, RG-2) |
| 681B | Single-account PDF unchanged | — | — | — | — | DEFERRED — the single-account layout is asserted by exit-month/depth-ii previews, but no byte comparison was made at exit; observed at 681B (byte-identical on M vs S) |
| **682A** reports | **R&P, all banking accounts** (picker untouched = "All banking accounts"), 1–30 Nov: B 60 000 − 10 000 − 5 000 − 20 000 + 1 500 = 26 500,00; A 100 000,00 — run, **Export CSV, Export PDF** in the browser | `obs/shots/682-rp-all-banking-run.png` | — | cashbook B 26 500,00, A 100 000,00 | `obs/docs/682-rp-all-banking.{csv,pdf,pdf.txt}`, `obs/03-browser.txt` [682-1] | PASS |
| 682A | **Section 35, firm level** (picker untouched = "All trust accounts"), year end 30 Nov 2026: R&P per account (B total 26 500,00, A 100 000,00), Trust creditors total 146 500,00, "Trust creditors, all accounts" 146 500,00 = "Trust banking accounts and investment accounts" 146 500,00, Difference 0,00; s86(4) section 20 000,00; per-account reconciliation differences 0,00 | `obs/shots/682-s35-firm-run.png` | — | firm row 146 500 / 126 500 / 20 000 / 0 | `obs/docs/682-s35-firm.{csv,pdf,pdf.txt}`, `obs/03-browser.txt` [682-2] | PASS (one finding, G95-1 LOW: the s86(4) line prints the placement's account number in full — `gap-report.md`) |
| **682B** MCP | Over the real transport (`POST :8081/mcp`, initialize → `application/json` + session; `tools/call` → `text/event-stream`): `list_trust_accounts` (3 accounts, masked `••••9911/••••0077/••••6789`, A CLOSED, B `isPrimary,isDefault`); `get_trust_balance {customerId}` (no account → `trustAccountId null`, per account B 2 500 000 + invested 2 000 000 minor, A 0); `list_trust_transactions {customerId}` (default account B, `accountUsed.defaulted true`, 5 items, `clientAccountIds` [B, I, A]) | — | audit: 2 × `mcp.session.opened`, 5 × `mcp.tool.invoked` (`list_trust_transactions` with `accountDefaulted:true`, rowCount 5) | — | `obs/02-mcp.sh`, `obs/02-mcp.txt`, `obs/mcp/*.request.json|*.response|*.headers` | PASS. Precondition (a write through a public API): `POST /api/integrations/mcp/enable {"consentVersion":"popia-egress-v1"}` → 204. Full-number grep over the bodies: exit 1. `list_trust_transactions {}` without `customerId` → the known 682B LOW framework wording ("structuredContent does not match tool outputSchema"). The audit section of `02-mcp.txt` came from an ad-hoc read-only psql run by hand after **two** runs of the script (hence 2 sessions, 10 s apart), not from `02-mcp.sh`; the script now ends with that SELECT-only query, reconstructed (NOTE at the end of `02-mcp.txt`) |
| **683A / 683B** firm month | Trust creditors, all accounts (30 Nov): strip "Reconciled and locked 02 Dec 2026" for A (Closed), B, I; comparison Trust creditors 146 500,00 = banking 126 500,00 + investment 20 000,00, Difference 0,00; rows: client 125 000,00 + 20 000,00 = 145 000,00 ("3 accounts"), unidentified 1 500,00, Fund 0,00 × 3; **"Locked 02 Dec 2026" (stored)** | `obs/shots/683-1-all-accounts-november.png`, `two-accounts-run/screenshots/09-trust-creditors-all-accounts.png` | `GET /api/trust-creditors/all-accounts`: `fullyLocked true`; `GET /api/trust-firm-monthly-lists`: one row, `accountCount 3`, 146 500, locked by Alice | `trust_firm_monthly_lists` 2026-11-30: 146 500,00 / 126 500,00 / 20 000,00 / 0,00; per-account lists 100 000 / 26 500 / 20 000 | `obs/03-browser.txt` [683-1], `obs/01-figures.txt` [683-1, 683-2] | PASS |
| 683A/683B | The month with one account locked, then both | — | — | — | — | DEFERRED — the spec locks B, A, I in one step each and asserts only the end state; observed at 683B (`$EV/683B/obs/02-oct-page-A-locked-B-I-not.png`, `03-…`). A December probe falls back to November (a future month end goes to the default, by design — `all-accounts/page.tsx:52`), see `race-demo/README.md` |
| **684.5** | Race and refusal demo | `race-demo/*.png` | — | — | [`race-demo/README.md`](race-demo/README.md) | see there |

## Figures re-added by hand against the ledgers (as at 30 Nov 2026; `obs/01-figures.txt`)

Ledger rows (psql, posted, dated ≤ 30 Nov):

| Account | Entries (cashbook effect) | Cashbook = bank = adjusted bank |
|---|---|---|
| A | DEP-A-001 +100 000,00 | **100 000,00** |
| B | DEP-B-001 +60 000,00 · PAY-B-001 −10 000,00 · FT-B-001 −5 000,00 · INV-427B00F9 −20 000,00 · unidentified STMT-5-20261120 +1 500,00 | 60 000 − 10 000 − 5 000 − 20 000 + 1 500 = **26 500,00** |
| I | INV-427B00F9 (INV_RECEIVE) +20 000,00 | **20 000,00** |

- Banking 100 000 + 26 500 = **126 500,00**; investment **20 000,00**; together **146 500,00**.
- Trust creditors: client Mlambo Family Trust general A 100 000 + B (60 000 − 10 000 − 5 000 − 20 000)
  = 25 000 → **125 000,00**, invested (s86(4), on I) **20 000,00** → **145 000,00**; unidentified
  **1 500,00**; Fund 0,00 → **146 500,00**. Difference 146 500 − 146 500 = **0,00**.
- Every surface agrees: all-accounts page and API (146 500 / 126 500 / 20 000 / 0), stored firm list
  (psql and `GET /api/trust-firm-monthly-lists`), per-account locked lists (100 000 + 26 500 + 20 000
  = 146 500), reconciliations (A, B, I `COMPLETED`, bank = adjusted = cashbook), Section 35 CSV, R&P
  CSV (B running balance ends 26 500,00), SoA PDF (A 100 000,00, B 25 000,00 + 20 000,00, total
  145 000,00), client trust balances API after the close (B 25 000 + 20 000 = 45 000; A 0).
- Fee note: 4 h × R 2 000,00 = 8 000,00 + 15 % VAT 1 200,00 = 9 200,00; fee transfer 5 000,00 →
  4 200,00 outstanding (the spec asserts it in step 4).

## Scripts (in `obs/`)

| Script | Writes? | What |
|---|---|---|
| `lib.mjs`, `browser.mjs` | — | copied from `$EV/681A/obs/` (state path and import depth changed) |
| `01-figures.mjs` | no | APIs + read-only psql, by-hand sums, `01-all-accounts.json`, `01-client-trust-balances.json` |
| `02-mcp.sh` | MCP enable (precondition) | JSON-RPC over the transport; bodies in `mcp/`; session id redacted |
| `03-browser.mjs` | no (report runs and exports are reads) | the browser rows above; `shots/`, `docs/` |
| `04-soa-pdf.mjs` | no | the November SoA PDF over the API |
| `pdftext.py` | no | PDF → text (pypdf in a throwaway venv under `/tmp`) |
| `05-race.mjs`, `06-race-r3.mjs` | yes (accounts C, D, `Obs Race *`; entries dated today) | 684.5, run last |

`03-browser.mjs` was run three times on stack O (read-only): run 1 failed 681-2 (no download — then
handled as the known stack limit) and 681-3 (a check that ignored line wraps in the PDF text); run 2
failed 682-2 on the known transient double `#param-…` form (F-652E-7; a wait was added); run 3 is
the committed `03-browser.txt`, 13/13 as printed — 12 checks PASS plus [681-2], whose `PASS` means
"known limit reproduced" (D-242; the script now prints it as `KNOWN-LIMIT`). After that run (review
M-B) `must(...)` checks for the stated figures were added to [681-1] and [683-1], which had printed the
page's text without asserting it; the recorded text already shows those figures and the script was not
re-run (NOTE at the end of `03-browser.txt`).

**Count (this table, 684.4 rows only; the 684.5 row is counted in `race-demo/README.md`): 22 PASS, 5
DEFERRED** (D-684-1 … D-684-4, D-684-6 in `gap-report.md`).
