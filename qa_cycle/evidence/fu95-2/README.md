# FU-95-2 OBS — discard a draft reconciliation (FU-95-1) and resume a draft with a recorded line (D-97)

Branch `fix/trust-recon-draft-resume-discard`. Fresh e2e mock-auth stacks (http://localhost:3001), Chromium through the Playwright
library (`obs/lib.mjs`), node 20.11.1, 1280x720, en-ZA. Set-up only through the UI and the public API (trust accounts created with
`POST /api/trust-accounts`); psql read-only (`SET default_transaction_read_only = on`). Lock `/tmp/kazi-heavy.lock` held for every run.

## Rule as built (after review rounds 2 and 3)

A DRAFT reconciliation can be discarded. The discard deletes the draft and, when no other reconciliation uses its statement, releases the
statement's AUTO_/MANUALLY_MATCHED lines (no money moves); EXCLUDED lines stay. It is **refused while a line it would release is RECORDED**
("A line of this draft's statement was recorded from the statement. Unmatch it first (this reverses its entry), then discard the draft.");
the user continues the draft, unmatches that line (which reverses its entry), then discards. A draft that shares its statement with another
reconciliation releases nothing and is simply deleted (round 3: beside a COMPLETED one the statement is RECONCILED and could not be
unmatched, so refusing would be a dead end). A completed reconciliation is never discarded.

## Runs

| Run | Code | Stack | Script → log | Result |
|---|---|---|---|---|
| 1 | main `f2dc6705a` (worktree detached) | fresh | `obs/01-main-dead-end.mjs` → `obs/01-main-dead-end.log` | **6/6** — the dead end reproduced |
| 2 | round 1 `121fd49c6` | `e2e-rebuild.sh backend frontend` over run 1's database (R's draft made on main) | `obs/02-branch-round1.mjs` → `obs/02-branch-at-121fd49c6.log` | 20/20 (round-1 rule: recorded entries kept on discard — **superseded**) |
| 3 | round 1 `50e15dbc1` | fresh | `obs/03-final-setup.mjs` + `obs/02-branch-round1.mjs` → `obs/02-branch-at-50e15dbc1.log` | 20/20 (round-1 rule — **superseded**) |
| 4 | round 2 `32a363468` | fresh | `obs/03-final-setup.mjs` + `obs/02-branch.mjs` → `obs/02-branch.log` | **22/22** — current behaviour; screenshots `02-*.png` are from this run |

Round 3 (`TrustReconciliationService` only: the recorded-line refusal moved inside the release branch) changes no screen and no flow of
run 4 — every account in run 4 has its statement to itself, so it takes the same branch. Its one new case (a draft beside a completed
reconciliation) is covered by `TrustReconciliationDiscardDraftIntegrationTest.aDraftSharingAReconciledStatementWithARecordedLine_isDiscarded_releasingNothing`;
the browser run was not repeated for it (DEFERRED, integration test as cover).

Accounts: R = Obs Resume Trust ••••1111, D = Obs Discard Trust ••••2222, K = Obs Close Trust ••••3333 (all non-primary, GENERAL).
Statements are one-line Standard Bank CSVs dated November 2026; period end 30 November 2026.

## Run 1 — main (before the fix): 6/6, the dead end reproduced

| # | Check | Observed | Artefact |
|---|---|---|---|
| M1 | R: wizard, upload, auto-match, review, record the interest line (Fund interest), leave; come back | step 1, nothing offers the draft (psql: draft DRAFT, line RECORDED) | `01-main-no-resume.png` |
| M2–M3 | Same period, same file | duplicate → "Replace existing statement?" → refused: "1 line of this statement was recorded from the statement and created trust entries. Unmatch it first, which reverses those entries." Unmatch lives only in step 4, which cannot be reached | `01-main-replace-refused.png` |
| M4 | Reconciliation page, Discard the statement | refused: "The draft reconciliation to 30 November 2026 uses this statement. …" | `01-main-discard-refused.png` |
| M5–M6 | `POST /api/trust-reconciliations/{id}/discard` | 404 (no such endpoint); draft and line unchanged | log |

## Run 4 — round 2 `32a363468`: 22/22 (current behaviour)

| # | Check | Observed | Artefact |
|---|---|---|---|
| R1–R2 | R (draft made through the wizard by `03-final-setup.mjs`: record a line, leave): open New Reconciliation | "Reconciliation in progress" card instead of step 1: period end 30 Nov 2026, `r-nov.csv (10 Nov 2026 – 10 Nov 2026)`, "0 matched · 1 recorded from the statement · 0 excluded · 0 unmatched", Discard draft + Continue reconciliation | `02-R-resume-card.png` |
| R3–R4 | Continue | matching step with the recorded line and its Unmatch; no second draft (psql) | `02-R-resumed-step4.png` |
| R5–R6 | Unmatch the recorded line, record it again, Complete | line UNMATCHED and its entry reversed (FUND_INTEREST REVERSED + REVERSAL); then COMPLETED, November list locked | `02-R-completed.png` |
| D1 | D: wizard, record a line (7.00 interest), leave, come back | the draft is offered with its line | — |
| D2 | Discard draft | the dialog's text: "The draft to 30 Nov 2026 is deleted and its matches are released, so the matched statement lines are unmatched again. Nothing is reversed. A line recorded from the statement must be unmatched first." | log |
| D3 | Confirm | refused in the dialog with the recorded-line sentence; draft still DRAFT, line still RECORDED | `02-D-discard-refused.png` |
| D4 | Escape → Continue → Unmatch the recorded line (reversal confirm) | FUND_INTEREST REVERSED + REVERSAL RECORDED; cashbook 0.00 | log |
| D5–D6 | Discard draft (matching step) → confirm | empty step 1; draft gone; line UNMATCHED, no classification; statement IMPORTED, matched 0; the discard moved no money (entry REVERSED, cashbook 0.00) | `02-D-discard-dialog.png`, `02-D-after-discard.png` |
| D7 | Transactions of D | the interest entry and its reversal are listed | `02-D-transactions.png` |
| D8 | Reconciliation page, Discard the statement | goes through under its existing rules → RETIRED | log |
| D9–D10 | Settings › Close D | no blocker; account CLOSED | log |
| K1–K2 | K: a draft with no money; Settings › Close | blocker "A reconciliation for 30 November 2026 is in progress. Complete or discard it first." | `02-K-close-blocked.png` |
| K3 | Carol (member, no MANAGE_TRUST) opens K's wizard by URL | the draft card, no Continue, no Discard, "Only a member who manages trust accounts can continue or discard it." | `02-K-carol.png` |
| K4–K6 | Alice discards, then Close | no blocker left; account CLOSED | `02-K-close-ready.png` |

Console / page errors / HTTP ≥ 400 in the browser: none in any run (every log ends with an empty list).

Not observed in the browser (covered by tests only): the money scenarios H1a / H1b / H2 and the shared-reconciled-statement case (round 3)
(integration tests), the refusal for section 86(4) investment interest and for a completed reconciliation (integration tests), a concurrent
create racing a discard (409, by code reading of the shared lock order), a draft whose statement cannot be read (round 4: error + Retry, no
Continue into an upload — the failure cannot be produced on the stack through the UI or public API), the next draft offered after a discard
(vitest).
