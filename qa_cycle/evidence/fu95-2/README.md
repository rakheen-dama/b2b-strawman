# FU-95-2 OBS — discard a draft reconciliation (FU-95-1) and resume a draft with a recorded line (D-97)

Branch `fix/trust-recon-draft-resume-discard`. One fresh e2e mock-auth stack (http://localhost:3001), Chromium through the Playwright
library (`obs/lib.mjs`), node 20.11.1, 1280x720, en-ZA. Set-up only through the UI and the public API (three trust accounts created
with `POST /api/trust-accounts`); psql read-only (`SET default_transaction_read_only = on`). Lock `/tmp/kazi-heavy.lock` held.

1. `e2e-down` + `e2e-up` with the worktree detached at **main `f2dc6705a`** → `obs/01-main-dead-end.mjs` (log `obs/01-main-dead-end.log`).
2. Worktree back on the branch (`121fd49c6`), `e2e-rebuild.sh backend frontend` (database kept, so R's draft made on main is
   still there) → `obs/02-branch.mjs`: 20/20 PASS (log kept as `obs/02-branch-at-121fd49c6.log`).
3. After the review round, on the **final code head `50e15dbc1`**: `e2e-down` + `e2e-up` (fresh stack), `obs/03-final-setup.mjs`
   (fresh R, D, K; R's draft made through the branch's wizard: record a line, leave) → `obs/02-branch.mjs` again: **20/20 PASS**,
   log `obs/02-branch.log`, screenshots `02-*.png` are from this run.

4. **Review round 2** (orchestrator ruling: the discard is refused while a line is RECORDED; only matched lines are released), code head
   `32a363468`: `e2e-down` + `e2e-up`, `obs/03-final-setup.mjs` → `obs/02-branch.mjs` with the D flow rewritten: **22/22 PASS**
   (log `obs/02-branch.log`; the round-1 script and its run on `50e15dbc1` are kept as `obs/02-branch-round1.mjs`,
   `obs/02-branch-at-50e15dbc1.log`). D now: Discard with a recorded line → refused in the dialog ("A line of this draft's statement was
   recorded from the statement. Unmatch it first (this reverses its entry), then discard the draft.", `02-D-discard-refused.png`), draft
   and line unchanged → Continue → Unmatch the recorded line (reversal confirm): FUND_INTEREST REVERSED + REVERSAL, cashbook 0 → Discard
   draft → empty step 1, draft gone, line unmatched, statement matched 0, no money moved → Transactions lists the entry and its reversal →
   the statement's own Discard goes through (RETIRED) → **account D closes** (no blocker, CLOSED). R and K unchanged and PASS.
   The D rows of the table below describe round 1 (D2–D8 there: the entry was kept on discard) — superseded by this paragraph.

Accounts: R = Obs Resume Trust ••••1111, D = Obs Discard Trust ••••2222, K = Obs Close Trust ••••3333 (all non-primary, GENERAL).
Statements are one-line Standard Bank CSVs dated November 2026; period end 30 November 2026.

## Main (before the fix) — 6/6 PASS, the dead end reproduced

| # | Check | Observed | Artefact |
|---|---|---|---|
| M1 | R: wizard, upload, auto-match, review, record the interest line (Fund interest), leave; come back | step 1, nothing offers the draft (psql: draft DRAFT, line RECORDED) | `01-main-no-resume.png` |
| M2–M3 | Same period, same file | duplicate → "Replace existing statement?" → refused: "1 line of this statement was recorded from the statement and created trust entries. Unmatch it first, which reverses those entries." Unmatch lives only in step 4, which cannot be reached | `01-main-replace-refused.png` |
| M4 | Reconciliation page, Discard the statement | refused: "The draft reconciliation to 30 November 2026 uses this statement. …" | `01-main-discard-refused.png` |
| M5–M6 | `POST /api/trust-reconciliations/{id}/discard` | 404 (no such endpoint); draft and line unchanged | log |

## Branch — 20/20 PASS

| # | Check | Observed | Artefact |
|---|---|---|---|
| R1–R2 | R (draft recorded on main in run 2; through the branch's wizard in run 3): open New Reconciliation | "Reconciliation in progress" card instead of step 1: period end 30 Nov 2026, `r-nov.csv (10 Nov 2026 – 10 Nov 2026)`, "0 matched · 1 recorded from the statement · 0 excluded · 0 unmatched", Discard draft + Continue reconciliation | `02-R-resume-card.png` |
| R3–R4 | Continue | matching step with the recorded line and its Unmatch; no second draft (psql) | `02-R-resumed-step4.png` |
| R5–R6 | Unmatch the recorded line, record it again, Complete | line UNMATCHED and its entry reversed (FUND_INTEREST REVERSED + REVERSAL); then COMPLETED, November list locked | `02-R-completed.png` |
| D1 | D: wizard, record a line (7.00 interest), leave, come back | the draft is offered with its line | — |
| D2 | Discard draft | the dialog's text (wording list in the PR) | `02-D-discard-dialog.png` |
| D3–D6 | Confirm | empty step 1; draft row gone; the entry stays `FUND_INTEREST RECORDED 7.00`, unlinked; line `UNMATCHED`, no classification; statement `IMPORTED`, matched 0; cashbook 7.00; audit `trust_reconciliation.discarded` with `released_line_count 1`, `kept_transaction_ids` = the entry | `02-D-after-discard.png`, log |
| D7 | Transactions of D | the 7.00 interest entry (FU952-INT-D) is listed | `02-D-transactions.png` |
| D8 | Reconciliation page, Discard the statement | goes through under its existing rules → RETIRED | log |
| K1–K2 | K: a draft with no money; Settings › Close | blocker "A reconciliation for 30 November 2026 is in progress. Complete or discard it first." | `02-K-close-blocked.png` |
| K3 | Carol (member, no MANAGE_TRUST) opens K's wizard by URL | the draft card, no Continue, no Discard, "Only a member who manages trust accounts can continue or discard it." | `02-K-carol.png` |
| K4–K6 | Alice discards, then Close | no blocker left; account CLOSED | `02-K-close-ready.png` |

Console / page errors / HTTP ≥ 400 in the browser: none in either run (both logs end with an empty list).

Not observed in the browser (covered by tests only): a refused discard of a completed reconciliation and of a draft with a line recorded as
section 86(4) investment interest (integration tests), an unidentified deposit released and matched back (integration test), a concurrent
create racing a discard (409, by code reading of the shared lock order), a draft whose statement cannot be read, the next draft offered after a
discard (vitest).
