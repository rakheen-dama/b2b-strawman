# Phase 95 exit — gap report (684A, task 684.7)

Compiled 2026-12-02 on worktree `epic-684A/phase95-two-account-capstone` (PR #1924). Product code =
`main` `79ec8cb8b` (683B merged); the PR adds specs, helpers, config, comments and evidence only.
Sources: the builder's runs (two-accounts 13/13, exit-month 16, take-on 17, FE-GATE — `suites/README.md`),
the QA pass on stack O (two-accounts 13/13 again, OBS per epic, 684.5 demo — `obs-per-epic.md`,
`race-demo/README.md`), and the QA suite stacks L / D / P / N (lifecycle 105, depth-ii 40 + 4,
portal 34, navigation 17). BE-VERIFY on `main` @ `79ec8cb8b` (orchestrator): 8 720 / 0 / 0 / 55.
FE-GATE on the PR head `083a58359` (orchestrator): all exit 0, 591 files / 6 410 + 2 skipped
(`suites/fe-gate-review-fix.txt`).

**Final.** This register holds every finding of the 684A runs and the cross-references the brief
asked for. No product defect of HIGH or MEDIUM severity was found; no `test.fixme` was added.

## Rules applied

Severity rubric (verbatim from the Phase 92 exit register):

- HIGH: a wrong money figure or balance on an authoritative surface (ledger, cashbook,
  reconciliation, statement, monthly list, Section 35, portal), lost or corrupted data, a privacy
  leak to a client, a security or tenant hole, or a legal-compliance breach.
- MEDIUM: a wrong or misleading figure or label on a non-authoritative surface, a concurrency race
  or deadlock with no corruption, a missing refusal that allows a bad state that is detectable and
  correctable, a broken UI path for a supported task, or a lost report or audit row.
- LOW: cosmetic, a11y, wording, test quality, refactor or doc staleness.

`(src)` = the source's own severity; `(assigned)` = this rubric. **DEFERRED** = a step this run gives
no way to observe; it is never counted as PASS. Each new defect gets its own reproduce-first PR
(with BE-VERIFY when it touches the backend), never a fix inside 684A.

## Summary (all stacks)

| Severity | New, open | DEFERRED (not observable here) | Carried (known, cross-referenced) |
|---|---|---|---|
| HIGH | 0 | 0 | 1 (F-681B-19, pre-existing, not trust) |
| MEDIUM | 0 | 0 | 6 (F-678A-1, F-679B-13, F-679B-15, F-679B-22, F-681B-1, F-682B-2) |
| LOW | 3 (G95-1, F-684A-1, F-684A-2) | 6 (D-684-1 … D-684-6) | 7 (F-681B-3, F-683B-2, XC-2, 682B obs #3, D-37, D-118 / F-680A-1, D-120 / F-680A-3) |

Closed by this phase: **G93-1** (Phase 93 MEDIUM) — section C.

## A. Findings of the 684A runs

| ID | Source | Observed (repro: stack, user, step, input) | Expected (file:line / text) | Severity | Owning slice | Disposition |
|---|---|---|---|---|---|---|
| G95-1 | QA, stack O, `obs/03-browser.mjs` [682-2]; also 682A's evidence | Alice, Reports → Section 35 Data Pack, picker untouched ("All trust accounts"), year end 2026-11-30, Export CSV / PDF: "Section 86(4) Investments (Client Instruction), **Mlambo Family Trust · Standard Bank 62000000077**, 20000.00" (`obs/docs/682-s35-firm.csv:50`, `.pdf.txt:70`). The placement's "Account Number" was typed as investment account I's number, which every Phase 95 surface masks as `••••0077`. 682A's run shows the same pattern ("Investec CD-0099") | `Section35DataPackQuery.java:886-888` prints `institution + " " + accountNumber` of the `trust_investments` row in full (D-14, Phase 92). The WORDING gate (`name · ••••last4`) governs trust-account labels; this is the investment's own number, in an auditor's pack | **LOW** (assigned) — no wrong figure; a full number on an export that is meant for the auditor | none (pre-existing, 682A did not change the line) | Recorded; XC-2 family (with F-681A-3, F-683B-2). Founder / RG-2 question whether the auditor pack may print it; follow-up PR only if ruled. Not fixed in 684A |
| F-684A-1 | builder, two-accounts attempt 6 | `evidenceShot` hung until the 300 s test timeout on Settings after "Show closed accounts" was switched on: its `waitForFunction(() => window.scrollY === 0 && window.scrollX === 0)` has no timeout | `frontend/e2e/helpers/trust-balanced-month.ts:265` | **LOW** (test quality) | 684A (helper owned by exit-month) | the spec uses a plain screenshot for that capture; follow-up: bound the wait or use a tolerance |
| F-684A-2 | PR #1924 review (M3) | the D-234 copied helpers now live in three specs: `recordClientPosting`, `rowId`, `bobApproves`, `openTransactions`, `reconcile`, `expectRecon`, `completeAndLock`, `approveAndSend` (exit-month + two-accounts), `openTransactionsOnG` / `postOnG` (take-on); `MAILPIT_URL` redefined in `take-on.spec.ts:312`; A's label literal in `TWO_ACCOUNTS.a.label` and exit-month's `G_LABEL` | one exported, account-aware helper set in `frontend/e2e/helpers/trust-balanced-month.ts` | **LOW** (test quality, refactor) | 684A (D-234) | follow-up PR (`found.md` F-684A-2); not refactored in 684A |
| N-1 … N-5 | builder (`found.md`) | brief vs product: two close blockers (client ledger + cashbook); Carol gets the settings-family "You don't have access to Trust accounting — showing Rates instead."; a member's Fees group has no sub-tab menu; client postings email the portal contact (D-238); SoA/CTS activity rows also carry the account label | each checked against the code (`found.md`) | not defects | — | spec asserts the product's behaviour |
| Q-1 | QA, stack O, `race-demo/05-race.txt` [683-2] | `…/reconciliation/all-accounts?periodEnd=2026-12-31` (the current month) shows **November** ("As at 30 Nov 2026", picker November, stored list) | `all-accounts/page.tsx:52`: "An invalid or future month end in the URL falls back to the server's default (D-row)" | not a defect (the probe's expectation was wrong; the page names the month it shows) | — | none |
| Q-2 | QA, stack O, `race-demo/06-race-r3.txt` [R3-2] | the raced payment on the closed account: Alice's API approve → 400 "Insufficient trust balance for Mlambo Family Trust. Available: R0,00, Requested: R5,00" — the cover check answers before the closed-account check | 680A recorded the identical order (`$EV/680A/obs/checks.txt:344`); the refusal itself is correct | not a defect; the server's "Trust account is closed" wording is DEFERRED (D-684-5) | — | none |

DEFERRED (not observable on this run, never counted as PASS):

| ID | Clause | Why | Where it was observed |
|---|---|---|---|
| D-684-1 | 680A: an item on a closed matter refused with the message, then rejected | no closed matter in the two-account fixture | 680A OBS |
| D-684-2 | 681A: a matter with two clients | the fixture has one client | 681A OBS |
| D-684-3 | 681B: the single-account PDF unchanged | no byte comparison at exit (the single-account layout is still asserted by exit-month / depth-ii previews, both green) | 681B OBS (byte-identical, M vs S) |
| D-684-4 | 683A/683B: the month with one account locked, then both | the spec locks B, A, I and asserts the end state only; once locked the month cannot be shown half-locked | 683B OBS (`$EV/683B/obs/02-…`, `03-…`) |
| D-684-5 | 684.5 R3: the server's own "Trust account is closed" refusal of an approval | needs money on a closed account, which the close guard prevents; the cover check refuses first (Q-2) | backend test `CloseVersusPostingRaceIntegrationTest` (678A); 680A recorded the same DEFERRED |
| D-684-6 | 679A/679B: the switcher B → A, and the switcher on the other bank-side screens (only A → B on Transactions was driven, `obs/03-browser.mjs:58-73` [679-3]) | not driven at exit: A is closed by then and the switcher lists a closed account only after "Show closed accounts" is turned on, which `obs/03-browser.mjs` never does; the other screens were opened by URL (`?account=`) | 679A OBS (`$EV/679A/obs/README.md` rows 2, 3, 8, c: A → B → A by the switcher, the closed toggle); 679B OBS (`$EV/679B/obs/README.md` row 2: switch A↔B on six screens) |

## B. Carried known items (cross-referenced, not re-filed)

Re-grepped all ten `qa_cycle/evidence/phase95/*/found.md` for HIGH / MEDIUM on 2026-12-02; `git log
--all --grep` shows no fix commit for any of them.

| ID | Sev | Where recorded | One line | Seen again in 684A? |
|---|---|---|---|---|
| F-681B-19 | HIGH (src), pre-existing | `$EV/681B/found.md` | Saving a template in the editor drops every node's `attrs` (`TemplateEditorClient.tsx:115`) | not exercised |
| F-678A-1 | MEDIUM | `$EV/678A/found.md` | `DRAFT_RECONCILIATION` blocker says "Complete or discard it first." but no discard exists → D-46, FU-95-1 | not triggered (no draft left open) |
| F-679B-13 | MEDIUM, pre-existing | `$EV/679B/found.md` | A reconciliation with a recorded line cannot be taken up again → D-97 + FU-95-1 | not triggered |
| F-679B-15 | MEDIUM, pre-existing | `$EV/679B/found.md` | Printed Client Ledger Statement names neither account nor client → D-98 | not exercised |
| F-679B-22 | MEDIUM (CodeRabbit Major), pre-existing | `$EV/679B/found.md` | Review step's Back enabled while a completion runs | not exercised |
| F-681B-1 | MEDIUM, founder / RG-2 | `$EV/681B/found.md` | SoA "Total held in trust, all accounts" beside "Trust balance held" (general only), D-166 | **yes**: the matter's Statements tab row "Trust balance held R 125 000,00" for the SoA whose total is R145 000,00 (`obs/03-browser.txt` [681-2]) |
| F-682B-2 | MEDIUM, systemic | `$EV/682B/found.md` | MCP tools gated by enablement + VIEW_TRUST only; `MCP_ACCESS` not enforced (D-210) | not tested (Alice holds both) |
| F-681B-3 | note, RG-2 | `$EV/681B/found.md` | CTS header "Trust Account: {firm} — Section 86(2) trust account" whatever the accounts | **yes** (`obs/docs/cts-mlambo.pdf.txt`) |
| F-683B-2 / XC-2 / F-681A-3 | LOW / residual | `$EV/683B/found.md`, task file | full `accountNumber` on `TrustAccountResponse`; Place Investment option text; Settings rows | **yes**: Settings rows "Standard Bank · 051001 · 6200009911" (behind the dialog in `race-demo/R1a-…png`); G95-1 is the same family |
| 682B obs #3 | LOW (src), framework | `$EV/682B/obs.md:85` | `list_trust_transactions` without `customerId` → "structuredContent does not match tool outputSchema" | **yes** (`obs/mcp/05-…response`) |
| D-37, D-118 / F-680A-1, D-120 / F-680A-3 | LOW backlog | `tasks/phase95-decisions.md` | help text after unticking "Set as primary"; a dual account's first approval on a closed account; approval notifications don't name the account | not re-checked |

## C. Closed by Phase 95

| ID | Source | Closed by | Evidence |
|---|---|---|---|
| **G93-1** (MEDIUM, Phase 93) | `qa_cycle/evidence/phase93-exit/gap-report.md` § A: "no UI posts a client deposit or payment to a non-primary account" | 679A/679B (the account in view; `transactions?account=`), observed by the B-1 removal in 684A | take-on run 17/17 (`suites/runs/take-on-pre-fix.txt`): step 15 posts DEP-M-001 and PAY-M-001 from `transactions?account=G` (dialogs "Into:/From: Take-on Trust Banking Account · ••••0001"), Bob approves, both auto-match their statement lines; two-accounts steps 2–7 post to A and B by account |
| F-660A-1 (MEDIUM, Phase 93) | phase93-exit gap report | #1861 `d8aaba16a` (before Phase 95) | — (listed because the brief asked; not a Phase 95 item) |

## D. Suites (each on its own fresh stack)

| Stack | Suite | Result | Findings |
|---|---|---|---|
| builder | two-accounts (run of record) | 13 passed (`suites/runs/two-accounts-run-of-record-pre-fix.txt`) | N-1 … N-5 (spec expectations), F-684A-1 |
| builder | exit-month (portal :3002), D-1 rewritten | 16 passed (`suites/runs/exit-month-pre-fix.txt`) | none |
| builder | take-on, B-1 removed | 17 passed (`suites/runs/take-on-pre-fix.txt`) | none (D-238 recorded) |
| R | review-fix re-runs (PR #1924 review: H1, H2, CR-1 assertions added inside existing tests) | two-accounts **13**, exit-month **16** (portal :3002), take-on **17** — all passed, each on its own fresh stack (`suites/runs/{two-accounts,exit-month,take-on}.txt`, `suites/README.md` last section) | none |
| O | two-accounts again + OBS + 684.5 | 13 passed (`run-of-record/two-accounts-run.txt`); OBS table 22 rows PASS, 5 DEFERRED (D-684-1 … D-684-4, D-684-6); 684.5 table 6 rows PASS, 1 sub-check DEFERRED (D-684-5) | G95-1, Q-1, Q-2 |
| L | legal-lifecycle | 105 passed, 2.9 min (`suites/runs/legal-lifecycle.txt`) | none |
| D | legal-depth-ii | 40 passed, 4 skipped (known fixme + 3 opt-in probes), 1.8 min (`suites/runs/legal-depth-ii.txt`) | none |
| P | portal e2e (production portal :3002) | 34 passed, 14.3 s (`suites/runs/portal-e2e.txt`) | none |
| N | navigation | 17 passed, 6.8 s (`suites/runs/navigation.txt`) | none |
| — | HB-1 scan | allow-list `[]`, 28 passed (`suites/no-primary-fallback.txt`) | none |

## E. Follow-up PRs (none opened by 684A; each reproduce-first, own PR)

No new defect needs a PR. G95-1 waits for a founder / RG-2 ruling (XC-2 family). F-684A-1 is a test
helper follow-up (bound the `evidenceShot` wait). F-684A-2 is a test refactor follow-up (review M3:
export account-aware posting / reconciliation helpers from `helpers/trust-balanced-month.ts` and
import them in exit-month, two-accounts and take-on; one `MAILPIT_URL`; one label literal for A). The carried items keep their existing follow-ups
(FU-95-1..4 in the task file; F-681B-19 own PR on the founder list; F-682B-2 own PR across the MCP
catalogue).
