# RG-d — attorney-pack wording: trust statements, close dialog, all-accounts page (evidence)

Founder ruling 2026-12-05, RG-d: "every wording change the briefing packs list" (`tasks/handover-2026-12-05b-attorney-pack-batch.md` §4, and the RG-d notes under items 1b, 2 and 3). Packs: `qa_cycle/evidence/phase95/legal/RG-1-briefing.md`, `RG-2-briefing.md`; caveats `RG-e-source-recheck.md` D-1, D-2.
Branch `fix/rg-d-attorney-pack-wording`. Red `2f7500148`, code head `880980b21` (`./mvnw spotless:apply` changed nothing). The string table (old → new, source) is in the PR body.

## Gates (observed)

| Gate | Result | File |
|---|---|---|
| Red: the new/changed tests on main's code (legal-za v19, main's Java and TSX) | backend 200 run / 52 failures; vitest 110 run / 4 failures | `01-red.txt` |
| Green, targeted: the red set + every class that pins a changed string or imports a changed class | backend 280 / 0 / 0; vitest 3 files, 110 / 0 | `02-green-targeted.txt` |
| Full backend verify @ `880980b21` (`bash scripts/verify.sh`) | 8908 `<testcase>` / 0 failures / 0 errors / 55 skipped (1012 XML files), BUILD SUCCESS 43:25 min, 20:55:20Z–21:38:46Z (main 8901 / 0 / 55; +7 new tests) | `verify-backend-excerpt.txt` |
| Frontend gate, one `&&` chain, node v20.11.1 | lint 0 errors / 74 warnings; typecheck, prettier clean; vitest 596 files, 6495 passed + 2 skipped (main 6491; +4); build OK; exit 0, 21:39:26Z–21:44:16Z | `verify-frontend-excerpt.txt` |
| Portal | not touched (`git diff --name-only origin/main...HEAD -- portal` is empty); no portal gate run | — |
| e2e, each on a fresh stack from this worktree | legal-lifecycle 105 passed (3.1 min); legal-depth-ii 40 passed + 4 skipped (2.1 min); two-accounts 13 passed (1.1 min); exit-month 16 passed (1.5 min, portal :3002); take-on 17 passed (2.8 min) | `raw/e2e-summary.txt` |
| OBS, part T (take-on stack) | 3 / 3 PASS, exit 0 | `obs/obs-takeon.txt` |
| OBS, part M (own fresh stack) | 14 / 14 PASS, exit 0 | `obs/obs-main.txt` |

No e2e spec asserted an old string, so no spec was updated in this run. The branch's one spec edit (`trust-two-accounts.spec.ts`) is a comment naming the new column header; the spec asserts the table's cells, not its header.

## OBS — what the browser showed

Both scripts import Playwright from this checkout's `frontend/node_modules`, exit 1 on any failed check (or when none ran), and close every browser context in `finally`. No SQL anywhere. The trust steps run through the UI (mock IDP session tokens, as every e2e suite does). The invested client's fixtures (F3) go through the public API, as in `rg-c/obs`, and so do the stored-PDF downloads. The e2e frontend container cannot reach the presigned LocalStack host (see the rg-c README), so the PDF is fetched through the API redirect from the host.

**Part T, `obs/obs-takeon.mjs`.** This runs right after `test:e2e:take-on` passed, on that suite's stack. The suite takes a firm on into account G ("Take-on Trust Banking Account", opened two years back) with cutover 31 October 2026 and two open unidentified deposits. The script only reads. It opens G's close dialog and dismisses it, and `finally` checks that G is still ACTIVE.

| Check | Screenshot | Observed |
|---|---|---|
| T1 all accounts, September 2026 | `obs/takeon/01-all-accounts-before-take-on.png` | G: "Before take-on: this account's records for this month are in the firm's previous system. The totals below do not include it." |
| T2 all accounts, October 2026 (cutover on its last day) | `obs/takeon/02-all-accounts-take-on-month.png` | G: "… The totals below include only its take-on balances at 31 October 2026." |
| T3 G's close dialog | `obs/takeon/03-close-dialog-unidentified-blocker.png` | "2 unidentified deposits totalling R2 750,00 are still open. Allocate them, or pay them to the Fund when section 87(4) allows." |

**Part M, `obs/obs-main.mjs`.** This runs on its own fresh stack on 7 Dec 2026 (SA). Last month is November 2026. December 2026 is Closer's closing month.

| Check | Screenshot / file | Observed |
|---|---|---|
| A1–A2 accounts and November entries (UI) | — | One, Two, Closer (General, opened 1 Nov); Invest (s86(4), opened 7 Dec); Acme Corp R 100 → One, R 200 → Two, R 100 in and out of Closer (Bob approves) |
| B1 close dialog, Invest (s86(4)) | `obs/main/02-close-dialog-investment-account.png` | The final-month reminder only. No rule 54.16.1 line, per RG-e D-1. Dismissed, not closed |
| B2 close dialog, Closer (s86(2)) | `obs/main/01-close-dialog-banking-account.png` | Both reminders, below #1947's two-month warning; then closed |
| C1 Closer's Reconciliation page | `obs/main/03-final-reconciliation-notice.png` | "… December 2026 can be reconciled from 31 Dec 2026. Record the refund of any bank charge, and any payment to the Fund, before you lock December 2026. Once it is locked they cannot be recorded on this account; explain any balance left on it to your auditor." |
| D1 all accounts, November, before any lock | `obs/main/04-all-accounts-final-reconciliation-note.png` | Closer: "Not locked — its final reconciliation (November 2026) is not complete". One and Two: the plain sentence. Comparison: the widened trust-cash sentence |
| E1–E3 Closer, then One locked; late R 50 into One; Two locked | `obs/main/05-all-accounts-stored-timing-sentence.png`, `obs/main/statement-*.csv` | Stored (Locked 07 Dec 2026). With the late entry counted: R 350,00 / R 350,00, difference R 0,00, so the timing sentence shows and no warning. Trust-cash sentence shown |
| F1 Acme Corp SoA, November (three accounts) | `obs/main/acme-soa-preview.{png,txt}`, `acme-soa.pdf(.txt)` | "Opening general balance" header; "Of the total held in trust, held in the trust banking accounts (not invested): R350,00"; no "general trust money" |
| F2 Acme Corp CTS | `obs/main/acme-cts-preview.{png,txt}`, `acme-cts.pdf(.txt)` | "Trust accounts: 3, listed below"; no "Section 86(2) trust account"; "Opening general balance" |
| F3 SoloInvest fixtures (API) | — | R 20 000 into the primary account, R 5 000 placed in Invest under s86(4), 7 Dec |
| F4 SoloInvest SoA, December | `obs/main/soloinvest-soa-preview.{png,txt}`, `soloinvest-soa.pdf(.txt)` | "Held in the trust banking account (not invested): R15 000,00", "Invested on your instruction (section 86(4)): R5 000,00", "Total held in trust: R20 000,00" |
| F5 SoloInvest CTS (one banking account) | `obs/main/soloinvest-cts-preview.{png,txt}`, `soloinvest-cts.pdf(.txt)` | Header unchanged for one account: "Trust Account: E2E Test Organization — Section 86(2) trust account"; "Held in trust: R20 000,00" |

### Not reachable in a browser (covered by tests only)

- **The surplus sentence and the shortfall warning** (the other two of the three cases). Each posting moves money and trust creditors alike (rg-b README), so a late entry always leaves the position tied. A late s86(3) placement also ties: its bank leg is counted and the investment account's list already holds the money (`FirmMonthlyListDecisionTest.theTimingSentence_onlyWhenThePositionWithTheLateEntriesCountedTies`). The surplus sentence is covered by `FirmMonthlyListDecisionTest.aSurplusWithTheLateEntriesCounted_isNoDeficit_butDoesNotAddUp_theSurplusSentence` and the page's vitest (`firm-creditor-list-page.test.tsx`). The shortfall warning (text unchanged) is covered by `FirmMonthlyListDecisionTest`, `FirmMonthlyListLockIntegrationTest`, `FirmMonthlyListServiceStoreTest` and the page's vitest.
- **The "No locked firm-wide list for this month. … (rule 54.14.10)." sentence** (totals that do not tie, no late entry). This is unreachable for the same reason. It is covered by `FirmMonthlyListDecisionTest.totalsThatDoNotTie_withNoLateEntry_isNotTied` and the page's vitest.
- **"Not locked — its final reconciliation ({month}) is not complete" for an account *carried* past its closing month.** On the e2e stack the clock is real and a close stamps today (rg-a README), so a closing month is always the current month. Only the in-month case (D1) is shown. The carried case is covered by `FirmCreditorListIntegrationTest.aClosedAccountBeforeItsFinalReconciliationLocks_namesThatMonth`.
- **The optional "carried from {month}, account closed" label** was not built.

## Files

| File | What it is |
|---|---|
| `01-red.txt`, `02-green-targeted.txt` | Red and targeted green (from the first builder) |
| `verify-backend-excerpt.txt`, `verify-frontend-excerpt.txt` | The two full gates on `880980b21` |
| `raw/e2e-summary.txt` | Every suite's result line, start / exit / end; the OBS runs' times |
| `obs/lib.mjs` | Shared helpers: Playwright, mock-IDP sessions, public API, stored-PDF fetch, `pdftotext` |
| `obs/obs-takeon.mjs`, `obs/obs-takeon.txt`, `obs/takeon/*.png` | Part T |
| `obs/obs-main.mjs`, `obs/obs-main.txt`, `obs/main/*` | Part M (screenshots, previews as text, stored PDFs and their text, the three bank CSVs uploaded) |
| `raw/*.start`, `*.end`, `*.exit`, `*.done`, `fe.node` | Start / end / exit markers of the detached runs (backend verify, frontend gate, each suite, each OBS run) |
| `raw/*.log` (not committed, `*.log` is gitignored) | Full logs: backend verify, frontend gate, the five suites, stack up/down, portal, OBS consoles. They stay in the builder worktree |
