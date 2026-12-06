# Phase 95 — More Than One Trust Account: See, Post, Approve and Reconcile Every Account

**Status: COMPLETE — 11/11 slices (2026-12-02; exit PASS, qualified — see the 684A closure).** Breakdown written 2026-11-30 against `main` @ `bb8201604` (code as at `650cbca3b`, #1913; docs only since). A Kazi firm can already hold several trust accounts and the backend already works per account. The firm app does not show it: ten files pick `isPrimary ?? [0]`, no posting dialog names its account, an approval raised on a second account is invisible, and the Statement of Account (SoA) and Client Trust Statement (CTS) print one account. This phase makes the account **visible and choosable** without changing how money is posted: one enforced primary, an account switcher in the URL on every bank-side screen, firm-wide approvals, client balances and statements across accounts, firm-wide reports and MCP defaults, and a firm-wide monthly trust-creditor list. The exit bar is 684A: one balanced month with two accounts, driven in the browser on a fresh stack.

**Sources.** Architecture: [`architecture/phase95-multiple-trust-accounts.md`](../architecture/phase95-multiple-trust-accounts.md) (Section 20: §20.2 model, §20.3 flows, §20.4 API, §20.6 surfaces and URL rules, **§20.7 migrations**, §20.8 file tables and tests, §20.9 permissions and audit, §20.10 X1–X5 and founder rulings FD-1..FD-16, AU-1..AU-3, RG-1/RG-2, **§20.11 slices**). ADRs [404](../adr/ADR-404-trust-primary-account-semantics.md) · [405](../adr/ADR-405-trust-account-in-view.md) · [406](../adr/ADR-406-firm-wide-vs-per-account-trust-surfaces.md) · [407](../adr/ADR-407-multi-account-client-statements.md) · [408](../adr/ADR-408-firm-wide-monthly-trust-creditor-position.md) · [409](../adr/ADR-409-trust-mcp-default-account.md) (all Accepted). Requirements: [`requirements/claude-code-prompt-phase95.md`](../requirements/claude-code-prompt-phase95.md) (founder decisions 1–5, L-1, A1–A5, E1–E7). **Migrations:** two tenant migrations, 678A and 683B, each the next free number at build (**V40** today for 678A; tenant latest on disk is `V39__d135_court_date_outcome_before_outcome.sql`). No global migration. **Packs:** `legal-za` template pack v16 → next (681B; v17, or v18 if 676A lands first), trust report pack v4 → **v5** (682A). **Line numbers in the architecture are HEAD `c9cbef765`; the trust posting files moved since ([Drift](#drift-since-c9cbef765)). Re-grep every file:line.**

**Sequencing.** No code dependency on Phase 94. **Phase 95 runs before Phase 94** (founder 2026-11-30, P-3); do not interleave their slices. §20.11's 13 slices are **11 here**: 678B is merged into 678A (M-1) and 679C into 679A (M-2). **678B and 679C no longer exist as slices**; where the architecture or an ADR names them, read 678A and 679A.

**Founder rulings in force (2026-11-29, 2026-11-30).** FD-1..FD-16 are **RULED**, AU-1..AU-3 **AUTHORISED**. RG-1 and RG-2 are **release gates** (attorney sign-off before release to a real firm); they never stop a build, a merge or the runner. Standing protocol (founder 2026-11-18, memory `feedback_no_founder_questions_mid_phase`): slice agents never stop to ask. They apply the ruling or the documented default, log a row in `tasks/phase95-decisions.md` (the first slice that logs a decision creates it), and continue. A hard stop is reserved for irreversible loss of real-tenant data, a security hole, or a legal-compliance question with no safe default. **Nothing is OPEN.** Ruled 2026-11-30: P-1 = (a); M-1, M-2 and M-6 applied; Phase 95 before 94.

**Founder rulings 2026-12-01 (after 678A; "go with your recommendations").** D-45: the backend stays as built; reconciliation create / calculate / complete on a closed account is **not** refused by the server. The closed-account screens are read-only as §20.6.3 says, so **679B** hides start / edit / complete of a reconciliation on a CLOSED account with the other writes, and adds no backend check and no new text. D-46: a "discard draft" action for a draft reconciliation is wanted, as **its own follow-up PR after this phase, outside the run order** (FU-95-1); no slice builds it, and the sentence "Complete or discard it first." stays. D-41: refusing a stale make-primary is accepted. D-32, D-37, D-43: accepted as built; D-37's help text after unticking "Set as primary" goes to the LOW backlog. RG-2's question to the attorney includes D-45 and D-46.

**Founder ruling 2026-12-05 (RG-a, Option 1, after the attorney briefing packs) — supersedes D-45 (and D-73) for the reconciliation of a closed account only.** A closed account's closing month could never be reconciled (the close stamps today; a period end in the future is refused; the screens made a closed account read-only), so the firm-wide list for that month was never stored (draft PR #1946). Now: on a CLOSED account, statement import, reconciliation create / calculate / complete and the monthly-list lock are allowed only for period ends up to and including the last day of the month it closed in, and only in months not yet locked; a later period end or a locked month is refused (400, plain words). Every other write on a closed account stays refused as before. Screens: the closed account's Reconciliation page shows "Final reconciliation" while any of its months up to the closing month is unlocked (otherwise the read-only notice stays), and the wizard offers only those months (one not yet ended is listed but cannot be chosen before its last day). Close check: warns about every month up to now that is not reconciled, an account never reconciled included, and says they can still be reconciled after the close — still a warning, never a blocker. Lock order and reconciliation paths unchanged. Months before a take-on cutover are not offered (P-11 unchanged).

**Founder ruling 2026-12-05 (RG-b, P-1 reversed after the attorney briefing packs and the RG-e source re-check) — supersedes P-1 (a).** When every in-scope account's list for a month is locked, the firm-wide monthly list is always stored, also when entries dated in or before the month were recorded between the accounts' locks. Those late entries are frozen with the list (tenant `V42`, the next free number: `late_entries` jsonb, and `CHECK (difference = 0)` relaxed to "difference = 0 or the list has late entries"), and the stored list shows the locked figures, the late entries beside them and the position with them counted. Display rule: rule 54.14.8 tests the money against the accounting records, so the position with the late entries counted decides the sentence — "The difference shown comes from that timing, not from a shortfall" (RG-1 §4's proposed text) only when that position shows no deficit; otherwise a plain warning that it may be a shortfall that must be reported (rule 54.14.10). Totals that do not tie with no late entry: unchanged (nothing stored, the "Not stored: the accounts' locked lists do not add up to the trust money held." sentence). HB-12 (a completion never fails because of the firm list), the advisory lock and the lock order are unchanged; #1948's carry-forward is unchanged (a waiting later month stored when a closed account's closing month locks now carries its late entries too). No back-fill (P-12): a month whose last list locked before this change stays unstored. Built in branch `fix/rg-b-store-firm-list-with-late-entries`.

**Founder rulings 2026-12-01, second set (after 679B; "go with your recommendations").** Accepted as built: D-52 (100 investments a page), D-53 (Back leaves the page after a switch), D-57 (empty dashboard for a firm with only investment accounts open), D-72 (the question on switching mid-reconciliation), D-77 (shorter empty-state texts on read-only accounts). **Follow-ups after this phase, outside the run order, in this order; no slice builds them:** (1) D-97, resume a draft reconciliation that has a recorded line, together with FU-95-1 (discard draft), one PR; (2) D-98, the printed Client Ledger Statement names its account and client, own PR; (3) F-679B-22, the wizard Back button while a reconciliation completes, own PR.

**Founder rulings 2026-12-01, third set (after 680A).** Accepted as built: D-116 (matter names on the awaiting-approval page for a VIEW_TRUST member who may not open the matter), and the new texts D-105, D-107, D-108, D-117, D-121. D-118 (the server accepts a dual account's first approval after the account closed; the final approval is refused) goes to the LOW backlog; no slice builds it. D-120 (approval notifications do not name the trust account) goes to the backlog (founder 2026-12-01); no slice builds it.

**Founder rulings 2026-12-01, fourth set (after 681A; "go with your recommendations").** Accepted as built: D-124 (Trust tab balances are undated; statements, 681B, still pass a date), D-132 (quick actions need MANAGE_TRUST), D-133 and D-135 (preselected account, "Client" selector). D-130 / F-681A-1 (the server accepts a client deposit on an INVESTMENT account): follow-up (4) after this phase, own PR, the server refuses it; it joins the end of the follow-up list of the second set; no slice builds it.

**Founder 2026-12-02: "don't worry about existing client data".** There is no real-tenant data to protect, so existing data is not a reason for a `STOP` in this phase. This changes nothing else: migrations stay forward-only and tested on a populated schema (R-3), the books must stay correct for data the product creates, the FROZEN list and the gates hold, and no one deletes data outside local and e2e stacks on the strength of this line. The other two hard stops (security hole; legal question with no safe default) stand.

**Founder ruling 2026-12-02 (after 683B): D-231 keep as is.** The firm-wide list is saved in the same transaction as the last account's lock (ADR-408, §20.3.9.3); an unexpected database failure there fails that completion, as it would fail the completion's own writes. No `AFTER_COMMIT` / `REQUIRES_NEW` change.

**Founder rulings 2026-12-02, after the phase closed ("go with your recommendations").** (1) D-166 / F-681B-1: relabel the Statement of Account's "Trust balance held" (general money only) so it reads as the general part of "Total held in trust, all accounts"; own PR, wording also goes to RG-2. (2) Follow-up PRs after Phase 95, one at a time, each reproduce-first, in this order: **1** F-681B-19 template editor save drops node attrs (HIGH, pre-existing) — **Done** 2026-12-02, PR #1925 (`c7433648d`): `DocumentEditor` hands out `structuredClone(getJSON())`; CodeRabbit Minor on `qa_cycle/evidence/f681b19/obs.mjs:237` (exit code) to the LOW backlog · **2b** stale-tab record guard — **Done** PR #1927 · **2c** investments "Record interest" from a line needs a draft (orchestrator ruling, option d; reverses 648B, for founder review) — **Done** PR #1928 · **2** D-97 resume a draft reconciliation with a recorded line + FU-95-1 discard draft — **Done** 2026-12-02/03, PR #1926 (5 review rounds): discard refused while a line it would release is RECORDED; resume card; unreadable statement → Retry; `createReconciliation` refuses re-pointing a draft off a statement with a RECORDED line unless a COMPLETED reconciliation keeps it. **Founder 2026-12-03: the orchestrator runs the remaining follow-ups without the founder, one at a time, same gates; decisions logged, one summary at the end. New follow-up 2c (MEDIUM, pre-existing, money; runs after 2b, before 3): the investments "Record interest" picker lists UNMATCHED lines from every non-retired statement, including one a draft has left, so interest can be recorded on a statement no draft uses (cannot be reversed from the investments screen; blocks the statement discard).** **New follow-up 2b (MEDIUM, pre-existing; founder 2026-12-03: next, before 3):** a stale tab can Record / manually match a line on a statement no draft uses any more (after a re-point or discard) — `recordFromLine`/`manualMatch` should refuse unless a DRAFT uses the line's statement · **3** D-98 printed Client Ledger Statement names account and client — **Done** 2026-12-03, PR #1929 (trust-reports pack v6; CSV meta line escaped) · **4** D-166 relabel — **Done** 2026-12-03, PR #1930 · **5** F-679B-22 wizard Back during completion — **Done** 2026-12-03, PR #1931 · **6** D-130 refuse a client deposit on an INVESTMENT account — **Done** 2026-12-03, PR #1932 · **7** (Done 2026-12-04, PR #1933 — screens/API masked; Section 35 auditor export keeps full numbers by legal opinion, founder sign-off pending) G95-1 + XC-2 family: mask full account and investment numbers (Section 35 export, Place Investment option, Settings rows, `TrustAccountResponse`) in one PR · **8** (Done 2026-12-04, PR #1934; Member role loses AI tools until granted — 8b) F-682B-2 enforce MCP_ACCESS on every MCP tool, before or inside Phase 94 · **9** (Done 2026-12-04, PR #1935) F-682A-8 invoice timer test flake · **10** (Done 2026-12-04, PR #1936) F-682B-1 paging crash in the activity and audit MCP tools · **10b** (Done 2026-12-04, PR #1937) unexpected MCP tool/resource errors sanitised to `internal_error` + `mcp.tool.failed` audit in `McpFrontDoor`. · **7c** (Done 2026-12-04, PR #1938) take-on reports readable only with MANAGE_TRUST + VIEW_TRUST (stored renders unchanged). · **8b** (Done 2026-12-04, PR #1939 + claude-for-legal-sa #24) "MCP access" / "MCP write" grantable in the role dialog and member overrides; default Member role unchanged; `connect-kazi` step 3 explains a `forbidden` ping. · **7b** (Done 2026-12-04, PR #1940) Section 35 pack and investment register need MANAGE_TRUST + VIEW_TRUST, each generation audited `containsFullAccountNumbers`, outputs marked "CONFIDENTIAL — contains full trust bank and investment account numbers. Share only with the firm's trust auditor." (wording to the founder list) · **7d** (Done 2026-12-04, PR #1941, `93e2321ca`; founder ruling 2026-12-04) the Section 35 pack names each trust account with its full number (`{name} · {number}`), banking and investment accounts, both modes; every other surface stays masked; fix round 1 updated the exit-month e2e Step 18 schedule labels. (3) G95-1 is masked in item 7 (the pack itself unmasked by 7d). (4) D-184, D-187, D-199 accepted as built.

**Slicing rule (founder ruling 2026-11-04; Phase 92/93 lesson).** One slice is one PR, built by one builder from a pre-written brief and sized by PR cost. File estimates are **main · test · frontend** from greps at `650cbca3b` (± 25 %; the commands are in [Cost estimate](#cost-estimate)). Each builder re-counts in its scout task and records the count in the PR body.

**Shape.** 7 epics (678–684), **11 slices**, **9 certain backend verifies** + conditional ones (one per capstone defect-fix PR, outside the run order). Estimated **≈ 69 h** by the cost model (flagged above 40 h; M-1, M-2 and M-6 applied). TASKS.md carries the Phase 95 header row and rows 678–684.

**Path shorthands.**
- **Backend:** `$B` = `backend/src/main/java/io/b2mash/b2b/b2bstrawman`, `$T` = `$B/verticals/legal/trustaccounting`, `$BT` = `backend/src/test/java/io/b2mash/b2b/b2bstrawman`, `$TT` = `$BT/verticals/legal/trustaccounting`, `$MIG` = `backend/src/main/resources/db/migration/tenant`, `$RES` = `backend/src/main/resources`, `$TRES` = `backend/src/test/resources`. (`$T` is main code, as in the architecture.)
- **Frontend:** `$FA` = `frontend/app/(app)/org/[slug]`, `$C` = `frontend/components`, `$CT` = `$C/trust`, `$FL` = `frontend/lib`, `$FX` = `frontend/__tests__`, `$E2E` = `frontend/e2e/tests/legal-lifecycle`.
- **Evidence:** `$EV` = `qa_cycle/evidence/phase95` (one folder per slice; the capstone's is `qa_cycle/evidence/phase95-exit/`).

Branch convention: `phase95/<nn><slice-letter>-<slug>` (e.g. `phase95/78A-primary-rules`).

## Conventions and gates (stated once; every slice references them)

| Gate | What it is |
|---|---|
| **BE-VERIFY** | `cd backend && ./mvnw spotless:apply && bash scripts/verify.sh`: the **full** suite, never a narrowed `-Dtest` as the merge bar (root `CLAUDE.md` §1, §5). Run it detached with a marker file (memory `background_bash_timeout_full_verify`) and hold `/tmp/kazi-heavy.lock`. **One verify at a time on the machine.** Kill stale Maven JVMs first; never while an e2e run is in progress. Count `<testcase>` elements. Inner-loop runs cover the changed class's package **and every package that imports it**: for `TrustAccountService` / `TrustAccount` that is `trustaccounting/**`, `dashboard/**`, `takeon/**`, `verticals/legal/statement/**`, `mcp/**`, `integration/ai/skill/**`. Order inside a slice: build → reviews + fixes → FE-GATE → OBS / E2E → **then** the single BE-VERIFY on the final head. Only docs and evidence are pushed after it. |
| **TIER-2** | Whole-codebase scanners run in the inner loop of every backend slice (memory `feedback_tier2_include_architecture_package`): `$BT/architecture/**`, `$BT/project/WireVocabularyContractTest`, `$BT/mcp/McpToolContractTest`; from 678A `TrustPrimaryWritersScanTest`. If Phase 94's 674B has landed: `McpDtoEgressClassificationTest`, `McpObjectMapperUseScanTest`, `McpEgressWriterCoverageTest` in 682B. |
| **FE-GATE** | `cd frontend && rm -rf .next && SHELL=/bin/bash NODE_OPTIONS="" pnpm lint && pnpm typecheck && pnpm format:check && pnpm test && pnpm build`: full vitest, never narrowed. pnpm by absolute path on nvm node 20 (memory `env_homebrew_node26_localstorage`).  |
| **E2E-LEGAL** | On fresh stacks (`bash compose/scripts/e2e-down.sh && bash compose/scripts/e2e-up.sh`; reseed does not wipe), from a **worktree**, `PLAYWRIGHT_BASE_URL=http://localhost:3001`: `pnpm test:e2e:legal-lifecycle`, `pnpm test:e2e:legal-depth-ii`, portal e2e (portal on :3002), and `pnpm test:e2e:exit-month` **on its own fresh stack**. **Runs only at the stage checkpoints (M-6): 678A, 679B, 681A, 683B and the capstone 684A.** 679A, 680A, 682A and 683A skip it; their UI is checked at the next checkpoint, and a regression found there is triaged against every slice since the last one. A skipping slice still runs FE-GATE and OBS in full. Slices 678A, 679B and 684A also run `pnpm test:e2e:take-on` on its own fresh stack. No `--` before flags; restore the tree afterwards (memory `env_playwright_legal_configs_dirty_tree`, `env_pnpm_double_dash_playwright`). Counts at or above the 678.1 baseline. **It never overlaps a BE-VERIFY**; one stack at a time. Required for every slice marked PW. |
| **OBS** | The slice's behaviour observed in a real browser via Playwright MCP on :3001 (Alice owner, Bob admin, Carol member), checked against the backend log and the database. Read-only `psql` on :5433 is evidence only; fixtures go through the UI and public APIs (memory `feedback_no_sql_shortcuts_in_qa`). From 679A every OBS uses **two** banking accounts, A (seeded primary) and B. Screenshots and figures in `$EV/<slice>/`, linked in the PR body. PASS means observed; unfinished is `DEFERRED`; merged but unobserved is `MERGED-AWAITING-VERIFY` (root `CLAUDE.md` §3). |
| **WIRE-PIN** | ADR-365. Every new or changed trust DTO is pinned on **both** sides in the slice that introduces it: `$TT/TrustWireContractTest` + `$TRES/wire/trust-contract.json` + `$FX/trust-wire-shapes.test.ts`. The frontend test imports the backend JSON, so a backend-only change to a pinned record turns `pnpm test` / `pnpm typecheck` red. |
| **WORDING** | Text is exactly §20.10 X3. One term per concept: "Total held in trust". The account label is `name · ••••last4` everywhere, through `TrustAccountLabels` (backend) and `trustAccountLabel` (frontend). Reviewers grep the diff for a full account number on any new surface. |
| **MARKERS** | `.claude/markers/verify-{backend,frontend}.json` per touched area, checked by `scripts/check-verify-markers.sh`. The merge gate reads them from the main checkout's working tree; commit them from a temp worktree (memory `feedback_no_commits_in_shared_main_checkout`). PR body files need unique paths. |
| **REVIEW** | CodeRabbit, one round (rate-limited → `## CodeRabbit: DEFERRED — …`), plus two `feature-dev:code-reviewer` passes with **`model: "opus"`**. They read the diff and the changed files in context, independently re-verify every OBS figure, and check the [Hard boundaries](#hard-boundaries-to-verify-at-review). Delta review after any fix push. The PR body carries the audit-trail block required by `.claude/hooks/pre-pr-merge-gate.sh`; the hook is never bypassed. **Opus builders** for 678A (its reviewers read by commit: backend, then screens), 681B, 683B (locking, golden output, immutable legal artefact). |

Rules that bind every slice:
- Read `backend/CLAUDE.md` and `frontend/CLAUDE.md` first.
- **Reproduce before fix.** Where a slice changes existing behaviour, its first task is a red or characterisation test on `main`, pasted in the PR (root `CLAUDE.md` §4).
- **One PR per slice.** A defect found outside the slice goes to `$EV/<slice>/found.md`, is reported and re-specced, and is never added to the slice. The only ride-alongs are AU-1..AU-3.
- **No posting SQL changes.** `TrustPostingService` effects, posting-side queries in `TrustLedgerQueryRepository` and `TrustTransactionType` are untouched. The one exception is the FD-14 status re-read (678A, only if red).
- Scenario files under `qa/testplan/` are not edited (root `CLAUDE.md` §6); this phase needs no amendment.
- Legal questions go to a Fable legal-adviser agent with cited sources, and the founder signs off. UI questions go to the Vercel/Next.js skills.

Backend conventions: plain `@Entity`, no Lombok, bare `UUID` references; controllers are one-liners with `@RequiresCapability`; inject `Clock`; every refusal is a semantic exception → ProblemDetail; each service method starts with `moduleGuard.requireModule("trust_accounting")` unless §20.3.11 says otherwise; every client/matter read that combines figures uses `TrustSnapshotReads.read`; tenancy is schema-per-tenant only (another tenant's id is 404).

Test conventions: the standard annotation set on embedded Postgres, own tenant with a unique `ORG_ID`, **no new Spring context key**; reuse `TrustBooksHarness` / `TrustBooksFixture`, `TestTrustInvestmentAccountHelper`, `TestMatterLockHelper` (new in #1911, for race tests); scope assertions by id; drive the endpoints the UI uses, no row inserts by SQL except DDL CHECK tests and migration walks. Frontend: existing tests that mock one primary are **changed** to the two-account fixture, not duplicated. `searchParams` is a Promise (Next 16); no functions as props across the server/client boundary (the switcher's `confirmSwitch` is passed only from the client-side wizard).

---

## Drift since c9cbef765

The architecture was verified at `c9cbef765`. Merged since: #1908 (court-date lock, `284021fba`), **#1910** (closed matter takes no trust money, `98f5a83a5`), **#1911** (KEY SHARE guard, `b735ead61`), **#1912** (work and billing lock, `71536071c`), **#1913** (override close, `650cbca3b`). No change to `TrustAccount*`, `TrustLedgerQueryRepository`, `report/**`, `books/**`, `ledger/**`, `dashboard/**`, `mcp/**`, `template/**` or migrations (V39 is still the latest). No SQL statement the phase builds on changed.

| # | What moved | Where (HEAD `650cbca3b`) | Consequence | Slices |
|---|---|---|---|---|
| D-1 | **A matter lock joins the posting lock order**: own rows → **matter(s) `FOR KEY SHARE`** (`requireMatterOpen`, `requireMattersOpen` in ascending UUID order) → client anchors → account. Every posting method repeats the check as a backstop | `TrustPostingService` class Javadoc, `:162-187`; native `ProjectRepository.findStatusForKeyShare` / `lockForUpdate` | **X5 still has no cycle.** Closing an account = primary lock → account row, reading the rest. Matter closure = matter `FOR UPDATE` → gates (reads) and takes no trust lock. Neither takes the other's lock, and no posting takes the primary lock. 678A adds the account-management order to that Javadoc (P-6) | 678A, 683B |
| D-2 | **Closed or archived matter refuses trust money** (400 "This matter is closed. Reopen it to post trust money to it."), including approvals (first and final), both transfer legs, reversals, unmatch, allocation and s86(4) place / withdraw / interest / reverse. Rejections and reads stay open | `TrustTransactionService.approveTransaction` `:928-978` (matter check before the account is loaded), `UnidentifiedDepositService` `:327`, `TrustInvestmentService` `:326, :651, :889, :1026`, `TrustOpeningPositionPlanner` | Refusal order: recording checks the closed **account** first (an unlocked read, `:418`) and then the matter; approvals and the under-lock re-check see the closed **matter** first. In the race test every matter stays open so the account refusal is the one seen. On the firm-wide approvals list an item on a closed matter can be rejected but not approved (P-7); the `PENDING_APPROVALS` blocker text "Approve or reject them first" stays true | 678A, 680A, 681A |
| D-3 | **Line shifts in the posting path.** Closed-account checks `TrustTransactionService` :418, :502, :663, :742, :861, :1565 (were :418, :499, :657, :733, :849, :1536); `UnidentifiedDepositService` :635 (:622); `TrustInvestmentService` :897 (:883); `StatementLinePostingService` :194 (same). `AWAITING_APPROVAL` producers :691, :809, :889 (were :682, :797, :874). `postedNow` `TrustPostingService:517`, `findByIdForShare` call `:525`, five call sites :221, :288, :306, :323, :442 | as listed | Re-grep in the scouts. `postedNow` runs after the matter check, so the new status read comes last | 678A, 680A |
| D-4 | `TrustPostingService` constructor gained `ProjectLifecycleGuard`; `TrustOpeningPositionPlanner` gained `TrustPostingService` | constructors; `TrustPostingServiceRecord{Opening,WithPair}Test` | Unit tests that construct it by hand already pass the new argument; 678A adds no constructor argument (it already holds `trustAccountRepository`) | 678A |
| D-5 | **`TrustBalanceCard` gained `projectStatus`** and a locked note that hides the quick actions on a closed matter; `resolvedAccountId` fallback is now `:96-99` (was :81-84) | `$CT/TrustBalanceCard.tsx`; `$FA/matters/[id]/page.tsx` trust panel `:388` (was :367-368); new `$FX/trust/trust-balance-card-closed-matter.test.tsx` | 681A keeps the note and the hidden actions (in matter mode the chooser is not rendered either) and converts the sixth card test file | 681A |
| D-6 | Hibernate 7.2.7 `PESSIMISTIC_WRITE` emits `FOR NO KEY UPDATE` (D-144), so `findByIdForUpdate` on `trust_accounts` does **not** conflict with the FK `FOR KEY SHARE` of an inserted row. It **does** conflict with the posting lock (`FOR SHARE`) | `ProjectRepository` Javadoc; `TrustAccountRepository:20-33` | The close-vs-posting reasoning holds. X5's "close vs a payment being raised: not prevented" stays true and now has a second reason. No slice may claim that the account lock blocks inserts | 678A |
| D-7 | `$FA/settings/…`, `$C/dashboard`, home widget, reports picker, MCP files: untouched | — | none | — |

### Corrections to the architecture found while planning

| # | Architecture says | HEAD says | Handled in |
|---|---|---|---|
| AC-1 | §20.3.1.1: "Postings take only `FOR SHARE` on one banking row" | Final approvals of payments/refunds/fee transfers/placements/pay-to-Fund take `findByIdForUpdate` for the cashbook check (`TrustTransactionService:1257`); placement requests and s86(3) approvals take it too (`TrustInvestmentService:347, :361, :529`) and then the investment account. Still no cycle: at most one banking row each, never the primary lock | 678A Javadoc and race test |
| AC-2 | §20.3.1.1 `SELECT pg_advisory_xact_lock(…)` via `getSingleResult()` | It returns `void`, which JPA cannot map. House form: `SELECT 1 FROM pg_advisory_xact_lock(hashtextextended(… || current_schema() …, 0))` (`BankStatementRepository:54-57`) | P-6; 678A, 683B |
| AC-3 | §20.3.1.6: `postedNow` takes the refusal title from its caller | `record`, `recordWithPair`, `postOnApproval`, `postReversal`, `postReversalOnApproval`, `recordOpening` have ≈ 28 call sites in six services plus the test harness | P-8 |
| AC-4 | §20.8.4: "At HEAD these match the eleven copies (eight bank-side pages, `reconciliation/new/page.tsx`, …)" | The three regexes match **ten files**: eight bank-side pages **including** `reconciliation/new`, `TrustBalanceCard.tsx`, `clients/[id]/hero-tiles.ts` — and nothing else | 679B (the allow-list is unaffected) |
| AC-5 | §20.8.2 assigns the `TrustAccount` type changes to 678B (now 678A)/679A; §20.11 marks 678A BE only | `TrustAccountResponse` and `CreateTrustAccountRequest` are wire-pinned and the frontend test reads the backend JSON | P-5: 678A carries the type, the pin and (M-1) the screens |
| AC-6 | §20.8.5 lists only `TrustAccountingSchemaTest` as changed in 678A | Also `StatementBuilderClosedPrimaryAccountIntegrationTest:206-208` (asserts closing **leaves** `is_primary`), `TrustAccountServiceTest` (400 refusals, primary default), `TrustInvestmentServiceIntegrationTest` and other callers of close, `AuditEventTypeRegistryTest`, the wire pin | 678.2 |
| AC-7 | X4: the exit-month spec is touched only in 684A | `trust-balanced-month.spec.ts:428-432` expects "Set as primary trust account" **ticked** in the create dialog, which 678A removes for investment accounts; `take-on.spec.ts:422-424` reads that checkbox for two investment accounts, where 678A hides it | 678A fixes these two steps; 684A keeps D-1 / B-1 |
| AC-8 | §20.3.9.3 / ADR-408: `difference = 0` "holds because each per-account list balances and s86(3) placements net to nil" | **Not when the lists lock at different times.** Back-dated entries in a locked month are always recorded (ADR-382), so a s86(3) placement dated in the month but posted after account A's list locked is missing from A's frozen list and present in the investment account's. The firm rows drop `INTER_ACCOUNT` lines (`ClientTrustBalancesQuery`, `case INTER_ACCOUNT` / `summary.difference`), so the total is off by the placement. The CHECK would then fail **inside `TrustMonthlyListService.lock()`** and the reconciliation could not be completed. A s86(4) placement in the same window balances but is counted twice on both sides | **P-1 (RULED (a))**; 683B |
| AC-9 | — | The `> **Phase 95 (2026-11):**` note line was missing from `architecture/ARCHITECTURE.md` (the architecture's header asks for it) | Done with this breakdown (2026-11-30) |

---

## Open questions

**How to read the Status column.** `RULED` and `DEFAULT-ACCEPTED` rows never stop anything. `PLANNING (engineering default)` is a build choice with no product or legal content; the builder applies it and the founder need not rule. `OPEN — blocks <slice>` stops that slice from **starting** until the founder rules. **No row is OPEN** (P-1 ruled 2026-11-30). Release-gated rows are in [Release gates](#release-gates-attorney--not-build-blockers).

### Founder decisions FD-1..FD-16 (§20.10)

| # | Question | Ruling | Kind | Slices | Status |
|---|---|---|---|---|---|
| FD-1 | One firm-wide list of trust creditors each month (L-1)? | Yes: read-only view (683A) **and** stored, locked list (683B). Advisor not consulted | legal | 683A, 683B | RULED (founder 2026-11-29); release-gated by RG-1 |
| FD-2 | Does a client's trust balance include s86(4) money? | Yes: "Total held in trust" = general + invested, both lines shown | product | 681A, 681B | RULED (founder 2026-11-29) |
| FD-3 | Clients/matters list "Trust" column (general only) | Leave it this phase | product | — | RULED (founder 2026-11-29) |
| FD-4 | Can a Section 86 account be primary? | Yes | product + legal | 678A | RULED (founder 2026-11-29) |
| FD-5 | Closing the primary | 1 other open banking account → promoted; 2+ → refuse, pick first; 0 → no primary | product | 678A | RULED (founder 2026-11-29) |
| FD-6 | What stops a close besides money? | Every client ledger, held investments, pending approvals, draft reconciliation, open unidentified deposits, cashbook. Unreconciled last month → warn only | product + legal | 678A | RULED (founder 2026-11-29); release-gated by RG-2 |
| FD-7 | Reports with an "all accounts" option | Receipts & payments ("All banking accounts") and Section 35 (firm-level); reconciliation, client ledger statement and investment register stay per account | product | 682A | RULED (founder 2026-11-29) |
| FD-8 | Home trust widget | Default account with its name; firm-wide approvals count; link to the dashboard | product | 679A, 680A | RULED (founder 2026-11-29) |
| FD-9 | Where to approve items from every account | "Awaiting approval" page + dashboard panel, Account column; Transactions stays per account and links to it | product | 680A | RULED (founder 2026-11-29) |
| FD-10 | Layout of a two-account statement | One "Trust accounts" table + total; one movements table with an Account column; one included account → unchanged | product | 681B | RULED (founder 2026-11-29); release-gated by RG-2 |
| FD-11 | Accounts in the firm-wide month | Every account open at any time in the month; closed before it, or opened after it with no entries → out | legal | 683A, 683B | RULED (founder 2026-11-29); release-gated by RG-1 |
| FD-12 | Duplicate account names | No constraint; warn when name and last four both match | product | 678A | RULED (founder 2026-11-29) |
| FD-13 | AI tools with no account given | Client balance → across all accounts; account-level and transactions → the default, stated | product + AI | 682B | RULED (founder 2026-11-29) |
| FD-14 | Re-check account status inside the posting lock | Yes, only if `CloseVersusPostingRaceIntegrationTest` is red | product | 678A | RULED (founder 2026-11-29) |
| FD-15 | Investment accounts in the Other creditors / Reconciliation switchers | Yes (kind `any`; overturns A2) | product | 679B | RULED (founder 2026-11-29) |
| FD-16 | CTS account inclusion | (a) every account the client ever used | product + legal | 681B | RULED (founder 2026-11-29); release-gated by RG-2 |

### Ride-alongs AU-1..AU-3 (root `CLAUDE.md` §7)

| # | Slice | What rides along | Status |
|---|---|---|---|
| AU-1 | 682B | `list_trust_transactions`: the `page` null-pointer and the missing `ResourceNotFoundException` catch (red first) | AUTHORISED (founder 2026-11-29) |
| AU-2 | 683A | Account-scope fix in `ClientTrustBalancesQuery`: changes the `client-trust-balances` report and the Section 35 creditors output for firms with closed accounts | AUTHORISED (founder 2026-11-29) |
| AU-3 | 678A | Close refusals 400 → 409 `CLOSE_BLOCKED` with `blockers` | AUTHORISED (founder 2026-11-29) |

### Cross-cutting items §20.10 leaves deferred or residual

| # | Item | Source | Default | Slices | Status |
|---|---|---|---|---|---|
| XC-1 | Every X1 surface row | X1 | All RULED in the architecture; nothing deferred | — | RULED (X1) |
| XC-2 | Full `accountNumber` still reaches every `VIEW_TRUST` member on `TrustAccountResponse` | X4, §20.6.7 | Not widened, not narrowed; follow-up | — | DEFAULT-ACCEPTED (X4; founder accepted the architecture 2026-11-29) |
| XC-3 | `client-trust-balances` list-column definitions (FD-3) | FD-3 | Follow-up, ≈ 2 h, only if the founder asks | — | RULED (FD-3) |
| XC-4 | `trust-reconciliation` skill doc in `../claude-for-legal-sa` (call `list_trust_accounts` first) | §20.3.8 | Follow-up PR in the sibling repo after 682B; never in this repo, never in the run order | — (after 682B) | DEFAULT-ACCEPTED (§20.3.8) |
| XC-5 | A posting started after an `openedDate` edit may be dated before it | X5 | Accepted: postings do not check the opened date | 678A | DEFAULT-ACCEPTED (X5) |
| XC-6 | A client-level trust read has no client-visibility check | X1 | Kept as today, flagged | 681A | RULED (X1) |

### Planning questions this breakdown found

| # | Item | Source | Proposed default | Slices | Status |
|---|---|---|---|---|---|
| P-1 | **When the accounts' lists lock at different times, the stored firm-wide list may not balance** (AC-8). Example: A's October list locks on 3 November; on 4 November a s86(3) placement dated 30 October moves R100 000 from A to investment account I; I's list locks on 5 November with it. A's frozen list still has the R100 000, I's has it too: the firm list is R100 000 out. As designed, the `difference = 0` CHECK fails and **I's reconciliation cannot be completed** | ADR-382 vs ADR-408, §20.2.3, §20.3.9.3 | **(a)**: completing a reconciliation is never blocked. The firm list is stored only when the totals tie exactly **and** no in-scope account has an entry recorded after its list locked and dated on or before the month end (`adjustmentsSinceLock` is empty for every in-scope list). Otherwise nothing is stored: that month has no stored firm list, ever, and the all-accounts page keeps showing the live view with the line **"Not stored: an entry dated in or before this month was recorded after one of the accounts was locked."** (if the totals do not tie for any other reason: **"Not stored: the accounts' locked lists do not add up to the trust money held."** plus a `log.error` with ids only). `CHECK (difference = 0)` stays as the backstop and is evaluated **before** the insert, so it never fires. Both sentences are new text (not in X3) and go to RG-1. The other option (always store, with the late entries beside it) was not chosen | 683B | **RULED (founder 2026-11-30): (a)**; release-gated by RG-1 — **SUPERSEDED 2026-12-05 by RG-b (P-1 reversed: always store, with the late entries beside it; see the header)** |
| P-2 | **Migration numbers.** Tenant latest `V39`; global `V7`. Phase 94's 671A also plans the next free number (its file says V38, which is taken) | §20.7.1; `ls $MIG` | Next free at build (memory `feedback_migration_numbers_next_free`): 678A **V40** (V41 if 671A lands first); 683B the next after that. Say which in the PR. The data-fix test is named after the number actually taken. No global migration | 678A, 683B | RULED (project rule; C1) |
| P-3 | **Phase 94 vs 95 order.** Both are ready | §20.6.6 | **95 first.** Nothing here waits on 94. Finish one phase before starting the other: they collide on the migration number, the audit registry pin (102 today: 94 → 110, 95 → +2), the `legal-za` template pack version, `tool-contract.json` and `TrustTools.java`. Each builder takes the number it finds. 95 first: 674B's DTO census becomes 24+. 94 first: 682B adds `@EgressField` (≈ +4 files) | 678A, 681B, 682B, 683B | RULED (founder 2026-11-30): 95 first, so 678A takes V40 and 674B later finds 24+ DTOs |
| P-4 | **Interim between 678A and 678B.** The create dialog still pre-ticks "Set as primary", so adding a second banking account answers 409 `PRIMARY_EXISTS` (today: 500) and a ticked investment account answers 400 | §20.3.1.2 vs `CreateTrustAccountDialog` | No interim: M-1 ships both in 678A | 678A | MOOT (M-1, founder 2026-11-30) |
| P-5 | **678A changes pinned records** (AC-5) | ADR-365 | 678A also edits `$FL/types/trust.ts` (+`isDefault`, `accountNumberLast4`; `closedDate`/`openedDate`/`status` if missing), `$FL/schemas/trust.ts` if it mirrors the record, and `$FX/trust-wire-shapes.test.ts`, and runs FE-GATE. The screens follow in the same PR (M-1) | 678A | PLANNING (engineering default): keeps `main` green |
| P-6 | **Advisory-lock SQL and lock-order documentation** (AC-1, AC-2, D-1) | §20.3.1.1 | House form `SELECT 1 FROM pg_advisory_xact_lock(hashtextextended('kazi:trust-primary:' \|\| current_schema(), 0))` in a `@Query(nativeQuery = true)` returning `int`, wrapped by `TrustPrimaryLock`; same for `kazi:trust-firm-list:` (683B). 678A adds to the `TrustPostingService` Javadoc: "account management: `TrustPrimaryLock`, then the account `FOR UPDATE`, then the UPDATE of the other primary; never taken by a posting". 683B adds: "the firm-list advisory lock comes after the account row and takes no row lock" | 678A, 683B | PLANNING (engineering default) |
| P-7 | **Approvals on a closed matter** (D-2). The firm-wide list can show an item whose matter closed after it was raised; Approve answers 400 "This matter is closed. Reopen it to post trust money to it."; Reject works | #1910; X3 has no text for it | Show the server's message in the existing error toast; no new column, badge or wording. One integration case and one vitest case pin it | 680A | PLANNING (engineering default): existing behaviour, existing wording |
| P-8 | **Refusal titles for the under-lock re-check** (AC-3): passing a title through ≈ 28 call sites widens the posting API for a message | §20.3.1.6; FD-14 | Keep the posting signatures. `postedNow` derives the existing title from what it is stamping: first posting → by `transaction_type` ("Cannot record deposit", … — the §20.3.1.6 list), approval paths → "Cannot approve transaction", reversal → "Cannot reverse transaction"; unidentified-deposit, statement-line and investment types → the title their own service already uses for its closed-account refusal. No new title is invented. Detail always "Trust account is closed". One table-driven test covers every type | 678A | PLANNING (engineering default): same words the user sees, smaller diff |
| P-9 | **Statement choice between 678A and 681B.** Closing a primary GENERAL now clears the flag, so `statementAccountId`'s tie-break no longer prefers a closed primary | `ClientTrustStatementContext:210` | Accepted and improved by it; `StatementBuilderClosedPrimaryAccountIntegrationTest:206-208` flips to `isFalse()`; its other assertions must not change (if one does, stop and report). 681B removes the tie-break | 678A, 681B | PLANNING (engineering default) |
| P-10 | **682A before 683A.** The firm-level Section 35 creditors part uses the firm-wide assembly before AU-2 fixes its scope, so for two slices it lists closed accounts as "Not locked" | §20.11 order | Keep §20.11's order. 682A's tests avoid closed accounts in that part; 683A re-pins. Running 683A before 682A is possible (no code dependency) and saves ≈ 20 min of re-pinning; not taken, no evidence that it must | 682A, 683A | PLANNING (engineering default) |
| P-11 | **Taken-on account in months before its cutover.** FD-11 read literally: it was open then, so it is in scope, and those months show it "Not locked" and never get a stored firm list | FD-11; Phase 93 | Apply FD-11 literally (conservative: no incomplete list is frozen); no new wording. Log it in `phase95-decisions.md` and name it in RG-1's question | 683A, 683B | RULED (FD-11) |
| P-12 | **Backfill of firm lists** for months whose per-account lists all locked before 683B ships | §20.3.9.3 is silent | None: rows are written only by a lock that happens after 683B. Earlier months show the derived view. No live tenants (Phase 94 FD-1) | 683B | PLANNING (engineering default): moot without live tenants |
| P-13 | **Golden for the single-account statement must be captured on unchanged code** | ADR-407 | 681B's **first commit** adds `SingleAccountStatementGoldenTest` + snapshot files generated on `main`; later commits may not edit them. Fixed `Clock`, fixed ids; volatile values normalised in the test, not in the product | 681B | PLANNING (engineering default) |
| P-14 | **679B ≈ 58 files** (0 main · 0 test · 58 FE), the second largest, just under ~60; `trust-reconciliation.test.tsx` alone is 150 KB with 10 `account-select` assertions | grep | Not split (a split would be +1 slice, no verify, ≈ +70 min, with two screens half-switched). Three commits: pages + actions · dialogs + contract test · scan + e2e selectors. Stop and report past ≈ 75 | 679B | PLANNING (engineering default): Phase 93 P-6 precedent |
| P-15 | **The switcher is hidden when one account is eligible**, so `day-45-recon-prescription.spec.ts:70` (one banking account in the default seed) can no longer use `account-select` | §20.6.2 | Those steps assert the chip instead; `take-on.spec.ts:1072` and `trust-balanced-month.spec.ts:561` use the switcher's test id `trust-account-switcher`. `investment-account-select` (PlaceInvestmentDialog) is a different control and stays | 679B | PLANNING (engineering default) |
| P-16 | **Capstone spec location** | Phase 93/94 precedent | `$E2E/trust-two-accounts.spec.ts` as its **own Playwright project** `two-accounts` in `playwright.legal-lifecycle.config.ts` (`testIgnore` on chromium), script `test:e2e:two-accounts`, alone on a fresh stack; the second account comes from an opt-in fixture so the default seed stays single-account | 684A | PLANNING (engineering default) |
| P-17 | **Cost ≈ 69 h, above ~40 h** | [Cost estimate](#cost-estimate) | M-1, M-2 and M-6 applied; M-3, M-4, M-5 not taken | — | RULED (founder 2026-11-30) |

---

## Release gates (attorney — not build blockers)

**Neither blocks building, merging or the runner.** Each blocks *release* to a real firm. The question goes to a Fable legal-adviser agent with cited sources, then a practising attorney, then the founder. Evidence goes to `$EV/legal/RG-n.md`.

| RG | What must be signed off | FDs | Release of | Signed off by |
|---|---|---|---|---|
| RG-1 | The L-1 ruling (one firm-wide list each month), the accounts in scope (FD-11, incl. P-11), the treatment of entries posted between two accounts' locks (P-1 ruled (a): no stored list for that month, with the two "Not stored" sentences), and the wording of "Trust creditors, all accounts" | FD-1, FD-11 | 683A, 683B | attorney + founder |
| RG-2 | The close guard, the multi-account statement layout and wording, and the CTS inclusion rule | FD-6, FD-10, FD-16 | 678A, 681B | attorney + founder |

---

## Changes from §20.11

| # | §20.11 slice | Change | Reason | Cost |
|---|---|---|---|---|
| 1 | 678B, 679C | **Merged**: 678B into 678A (M-1), 679C into 679A (M-2, so it now builds before 679B). Nothing split, renamed or otherwise reordered. 11 slices | Founder 2026-11-30: saves ≈ 70 + ≈ 90 min; removes the P-4 interim | −2 slices, −1 verify, ≈ −160 min |
| 2 | 678A | Also `$FL/types/trust.ts` + `trust-wire-shapes.test.ts`; runs FE-GATE (P-5) | The wire pin is two-sided | 0 verifies, ≈ +10 min |
| 3 | 678A | Also the create-dialog steps of `trust-balanced-month.spec.ts` and `take-on.spec.ts` (AC-7); runs the take-on suite | Otherwise exit-month and take-on go red at the 678A checkpoint | 0 |
| 4 | 678A, 680A, 681A | Tests and behaviour for the closed-matter lock (D-2, D-5) | Merged after the architecture | 0 |
| 5 | 678A | Baseline statement as task 678.1 | Phase 92/93/94 precedent | 0 (≈ +60 min once, in the build estimate) |
| 6 | 684A | Spec is its own Playwright project (P-16); no product code | House pattern | 0 |

| 7 | every PW slice | E2E-LEGAL only at the stage checkpoints 678A, 679B, 681A, 683B, 684A (M-6) | Founder 2026-11-30 | ≈ −4 h real time |

**Net: 11 slices, 9 certain verifies.**

## Authorisations requested

**Founder rulings 2026-11-30:** AU-1..AU-3 stay **AUTHORISED**. **M-1** (678A + 678B) and **M-2** (679A + 679C) are **AUTHORISED and APPLIED** (root `CLAUDE.md` §7); **M-6** (E2E-LEGAL at the stage checkpoints only) is **APPLIED**. M-3, M-4 and M-5 are not taken and would need a new authorisation.

Each slice is one gap of one requirement epic as cut in §20.11, which the founder ruled on. Slices that touch two epics do so for one behaviour: 679B (the account in view reaches the page *and* its dialogs), 681A (client and matter balances *and* the Trust tab that shows them), 679A (the switcher foundation is observable only on its first screen).

---

## Epic Overview

| Epic | Name | Scope | Deps | Effort | Slices | Status |
|------|------|-------|------|--------|--------|--------|
| 678 | Trust Account Management — One Enforced Primary, Close Guard, Closed Accounts, Opened Date (E1) | Backend + Frontend (together) | — | XL | 678A (1 verify) | **Done** (PR #1914) |
| 679 | Account In View — Switcher Foundation, Bank-Side Screens, Posting Dialogs, Investments (E2 + E3 dialogs) | Backend + Frontend | 678A | XL | 679A, 679B (1 verify) | **Done** (PR #1915, #1916) |
| 680 | Firm-Wide Approvals — Awaiting Approval Page, Panel and Home Count (E3) | Backend + Frontend (together) | 679A | M | 680A (1 verify) | **Done** (PR #1917) |
| 681 | Clients Across Accounts — Balances, Trust Tabs, Statement of Account and Client Trust Statement (E4 + E3 Trust tabs) | Backend + Frontend; packs | 679A, 679B | L | 681A, 681B (2 verifies) | **Done** (681A PR #1918, 681B PR #1919) |
| 682 | Reports and MCP Across Accounts (E5) | Backend + Frontend; Backend | 678A; 681A for 682B | M | 682A, 682B (2 verifies) | **Done** (682A PR #1920, 682B PR #1921) |
| 683 | Trust Creditors, All Accounts — Monthly View and Stored Firm List (E6) | Backend + Frontend (together) | 678A, 679A | M | 683A, 683B (2 verifies) | **Done** (PRs #1922, #1923) |
| 684 | QA Capstone — A Balanced Month With Two Accounts (E7) | e2e + QA / Docs | every slice merged | L | 684A (0 verifies; +1 per defect-fix PR) | **Done** (PR #1924) |

**Slice count: 11. Full backend verifies: 9 certain** (678A, 679A, 680A, 681A, 681B, 682A, 682B, 683A, 683B) **+ conditional: one per capstone defect-fix PR** (reproduce-first, outside the run order). No backend verify: 679B, 684A (684A runs BE-VERIFY once on `main` as an exit regression: a gate run, not a slice verify).

### Architecture slice → task-file slice(s)

§20.11 678A + 678B → **678A**; 679A + 679C → **679A**; every other slice keeps its id, scope and place (Changes #1). Additions are listed in [Changes from §20.11](#changes-from-2011).

---

## Cost estimate

Model (Phase 92/93 lesson): ≈ **90 min fixed overhead** per backend-verify slice (scout 15, reviews 30, OBS/E2E 12, verify 22, CI + merge + bookkeeping 15); ≈ **70 min** without a verify; **plus** each slice's build effort.

| Slice | Verify | Files (main · test · FE) | Overhead (min) | Build (min) | Why |
|---|---|---|---|---|---|
| 678A | yes | 18 · 27 · 19 ≈ 64 | 90 | 510 | V40 + schema and data-fix tests; advisory lock; make-primary with stale-view 409; six-blocker close guard, promotion, successor 409; opened-date bounds; three latch-based race tests incl. red-first close vs posting; scan test; baseline 678.1; plus (M-1) two dialogs, make-primary confirm, closed rows, create-dialog rule, duplicate warning, two e2e specs, take-on suite |
| 679A | yes | 7 · 7 · 32 ≈ 46 | 90 | 310 | Resolver with every id rule, label, href, switcher, chip, notice; dashboard page on `?account=`; default rule in `DashboardService`; widget chip; plus (M-2) firm-wide investments endpoint and page |
| 679B | no | 0 · 0 · 58 ≈ 58 | 70 | 330 | Seven pages and their actions, ten dialogs, deep links, scan, dialog contract, ≈ 17 page/table tests moved to two accounts, 5 e2e files (P-14) |
| 680A | yes | 6 · 5 · 17 ≈ 28 | 90 | 210 | Paged read with approval mode; new page, panel, table with button states; filter link; widget count; closed-matter case |
| 681A | yes | 8 · 8 · 22 ≈ 38 | 90 | 270 | Two grouped reads with parity tests; card headline, rows, chooser, every matter client; hero tile; 6 card test files |
| 681B | yes | 8 · 24 · 0 ≈ 32 | 90 | 330 | Golden first; two context builders; two templates; pack bump + reconcile (≈ 8 pack tests); 10 tie-break tests re-pinned |
| 682A | yes | 5 · 16 · 7 ≈ 28 | 90 | 210 | `allOption`; R&P and Section 35 firm-wide; pack v5 + V4 snapshot; picker |
| 682B | yes | 5 · 11 · 0 ≈ 16 (+4 if 94 landed) | 90 | 180 | Red-first paging; new tool; defaults; contract re-pin; isolation |
| 683A | yes | 6 · 10 · 10 ≈ 26 | 90 | 210 | Scope SQL; assembly refactor; service, endpoint, page; re-pins |
| 683B | yes | 10 · 8 · 6 ≈ 24 | 90 | 180 | Immutable table; lock hook; concurrency; page reads the frozen row (P-1) |
| 684A | no | 0 · 0 · 8 + evidence | 70 | 420 | Two-account fixture; month script in the browser; D-1 rewrite; B-1 removal; five suites; gap report; closure |
| **Total** | **9** | **≈ 368** (73 · 116 · 179; files edited by several slices count in each) | **950** | **3 160** | **≈ 4 110 min ≈ 69 h** |

Fan-out greps used (at `650cbca3b`; union of file lists, a file hit twice counts once; main files from §20.8 added):

```bash
BT=backend/src/test/java/io/b2mash/b2b/b2bstrawman; FE='frontend portal packages'   # -rlE, ts/tsx, no node_modules/.next
# 678A: new TrustAccount(            -> 14 test files, one GENERAL primary or INVESTMENT false per tenant: scout confirms no edit
#       INSERT INTO .. trust_accounts -> 18 test files, every one names is_primary explicitly: default change breaks none
#       .setPrimary(                  -> 0 callers (main or test) | TrustAccountStatus.CLOSED -> 4 | /close, closeTrustAccount -> 10
#       "/api/trust-accounts" create  -> 34 test files, all set isPrimary; 2 hard-code true, rest false or parameterised
#       idx_trust_accounts_primary_general -> TrustAccountingSchemaTest + baseline snapshot (frozen) | violates( -> 2 main
# 679A: TrustAccountRef|trust-position|trust-balance-trend -> 2 integration tests + wire JSON; FE 5
# 679B: ten Record*/Place*/Allocate*/PayToFund/Withdraw dialogs -> 22 FE files; trust-accounting/<page> -> 71; account-select -> 9; isPrimary -> 37
# 680A: pending-approvals -> 7 BE, 2 FE | 681A: MatterTrustBalanceResponse|/trust-balance" -> 6; TrustBalanceCard -> 13 FE; hero-tiles -> 14 FE
# 681B: ClientTrustStatementContext|StatementOfAccountContextBuilder -> 17; pack version 16 -> 5 tests; template slugs -> 28
# 682A: TrustReportPackSeeder|trust-receipts-payments|section-35-data-pack|.. -> 25; reportSlug|trust_account_id -> 13 FE
# 682B: TrustTools|McpTrust*|tool names -> 11 | 683A: ClientTrustBalancesQuery|client-trust-balances -> 12 | 683B: TrustMonthlyList* -> 16
```
Portal and packages: **no file** reads a trust account type, label or `isPrimary` (the one hit is `portal/e2e/helpers/firm-api.ts`, which posts a deposit to the only account).

**Flag: above ~40 h.** Real time is higher: E2E-LEGAL (with exit-month on its own stack) takes ≈ 60 min, not the model's 12; at five checkpoints that is ≈ +3 to 4 h. 678A at ≈ 64 files is above the ~60 founder-look line: taken knowingly with M-1 (splitting it back costs ≈ +70 min). Merge options and their status:

| Option | Saves | Risk it adds |
|---|---|---|
| **M-1** 678A + 678B | −1 slice, ≈ −70 min | ≈ 64 files; the locking review shares a PR with dialogs. Removes the P-4 interim and the split wire pin. **APPLIED (founder 2026-11-30)** |
| **M-2** 679A + 679C (679C moves before 679B) | −1 verify, ≈ −90 min | ≈ 46 files; Investments ships with the foundation, so a switcher fault shows on two screens at once. Low. **APPLIED (founder 2026-11-30)** |
| **M-3** 683A + 683B | −1 verify, ≈ −90 min | ≈ 45 files; a frozen legal record reviewed together with the live view; not taken |
| **M-4** 682A + 682B | −1 verify, ≈ −90 min | ≈ 44 files, two unrelated features (report pack, MCP) in one PR; not taken |
| **M-5** 680A + 681A | −1 verify, ≈ −90 min | ≈ 66 files over two features; the client-money read and the approvals page reviewed together. Not taken |
| **M-6** E2E-LEGAL at stage checkpoints only: 678A, 679B, 681A, 683B, 684A (as ruled for Phases 92 and 94) | ≈ −4 h real time (679A, 680A, 682A, 683A skip it) | A UI regression is triaged at the next checkpoint. **APPLIED (founder 2026-11-30)**; 679B (58 files) is itself a checkpoint |

40 h is not reachable without cutting scope (e.g. the stored firm list or firm-level Section 35), and this breakdown does not propose that.

---

## Dependency Graph

```
FROZEN / never done by any slice:
  both V1__baseline.sql files and their snapshots; any global migration; TrustTransactionType, posting effects and
  posting-side SQL; trust_monthly_lists rows; the portal API and UI; qa/testplan/**; ../claude-for-legal-sa (XC-4);
  any "move money between accounts" endpoint; any uniqueness on account name or number (FD-12).
ADDITIVE / owned: tenant V40-or-next (678A) and V(next) (683B); audit trust_account.primary_changed (678A) and
  trust_firm_monthly_list.locked (683B), registry 102 -> 103 -> 104 (110 -> 112 if 671A landed);
  packs legal-za v17-or-next (681B), trust report pack v5 (682A). No new capability.

[V] = full backend verify   [PW] = E2E-LEGAL checkpoint (M-6)   [T2] = Tier-2 scanners touched   [MIG] = tenant migration

 678A [V][PW][T2][MIG] (AU-3, M-1)  primary rule + lock, make-primary, close guard, closed list, opened date, default
   |      rule; Settings: Edit, Make primary, Close, Show closed accounts, create rule
   |
 679A [V] (M-2)  label, resolver, href, switcher, chip, notice; dashboard on ?account=; home widget chip;
   |      GET /api/trust-investments; Investments "All banking accounts"
   |
   +--> 679B [PW]  bank-side pages + dialogs name the account; no-primary-fallback scan (allow-list 2)
   |       |
   +--> 680A [V]  GET /api/trust-pending-approvals; page, panel, home count
   |       |
   |     681A [V][PW]  client + matter balances per account; card, chooser, hero tile          (allow-list 0)
   |       |
   |     681B [V]  SoA / CTS across accounts (golden first), legal-za pack bump
   |       |
 682A [V]  reports "all accounts", pack v5       682B [V][T2] (AU-1)  MCP list + defaults (needs 681A)
   |
 683A [V] (AU-2)  "Trust creditors, all accounts"
   |
 683B [V][PW][MIG]  stored firm list (P-1 ruled (a))
   |
 684A [PW fresh]  two-account month, D-1 rewrite, B-1 removal, five suites, gap report, closure
```

Cross-slice facts a builder must not rediscover:
- **`TrustAccountDefaults`** (678A) is the only default rule; first read by `listTrustAccounts` (`isDefault`), then `DashboardService` (679A) and `TrustTools` (682B). The frontend only reads `isDefault`.
- **`TrustAccountLabels`** (678A) and **`trustAccountLabel`** (679A) are the only label/masking code.
- **`resolveTrustAccount` / `trustHref`** (679A) are used by 679A (Investments), 679B, 680A, 681A, 682A (label), 683A.
- **The dialogs' `account` prop** (679B) changes `TrustBalanceCard`'s calls too; until 681A the card passes its resolved account (allow-listed).
- **`clientBalancesByAccount`** (681A) is reused by 681B (inclusion rule) and 682B (client balance).
- **`findByAccountTypeAndPrimaryTrue`** is deleted in 681B, not 678A. `getPrimaryAccount` is deleted in 678A.
- **`assembleFirmWide`** (683A) is reused by 683B; 682A's Section 35 part reads the old firm-wide mode until then (P-10).

---

## Implementation Order
<!-- run-order: 678A 679A 679B 680A 681A 681B 682A 682B 683A 683B 684A -->

**This repo runs slices sequentially: one PR open at a time, one BE-VERIFY at a time, one e2e stack at a time, and never a Playwright run overlapping a Maven verify.** "Could run in parallel" below means *no code dependency* only; if the founder allows parallel builders, `/tmp/kazi-heavy.lock` covers every verify, E2E and OBS (memory `parallel_builders_heavy_lock`).

| Stage | Slices (in order) | What must be green before each merge | Could run in parallel (no code dependency) |
|---|---|---|---|
| **0 — Baseline** | 678.1 (task inside 678A) | BE-VERIFY `<testcase>` total, FE-GATE vitest total, counts of legal-lifecycle, depth-ii, exit-month, take-on, portal e2e on fresh stacks, audit registry count, next free migration, recorded on `main` in `$EV/baseline/README.md` | — |
| **1 — Accounts** | 678A **Done** (PR #1914) | BE-VERIFY · FE-GATE · **E2E-LEGAL + take-on (checkpoint)** · OBS by API, then in the browser: edit opened date, make B primary (stale tab → message), close refused with names, closed at zero, auto-promotion toast, closed row read-only | — |
| **2 — Account in view** | 679A **Done** (PR #1915) → 679B **Done** (PR #1916) | BE-VERIFY (679A) · FE-GATE ×2 · **E2E-LEGAL + take-on at 679B only (checkpoint)** · OBS: switch A↔B on every bank-side screen, foreign/closed/investment id notices, dialog lines, All banking accounts | 679B ∥ 680A after 679A |
| **3 — Approvals** | 680A **Done** (PR #1917) | BE-VERIFY · FE-GATE · (no E2E-LEGAL, M-6) · OBS: payment raised on B approved from the page and from the panel; Carol sees it without buttons; closed-matter item refused with the message, then rejected | 680A ∥ 679B |
| **4 — Clients** | 681A **Done** (PR #1918) → 681B **Done** (PR #1919) | BE-VERIFY ×2 · FE-GATE (681A) · **E2E-LEGAL (681A, checkpoint, covers 680A)** · OBS: client with money on A and B: tile, tab, chooser default, matter with two clients; SoA and CTS PDFs with both accounts, single-account PDF unchanged | 681B ∥ 682A |
| **5 — Reports and MCP** | 682A **Done** (PR #1920) → 682B **Done** (PR #1921) | BE-VERIFY ×2 · FE-GATE (682A; no E2E-LEGAL, M-6) · OBS: R&P all banking accounts, firm-level Section 35 exported; MCP calls over the real transport, bodies saved | 682A ∥ 682B (tests share no pack) |
| **6 — Firm month** | 683A **Done** (PR #1922) → 683B **Done** (PR #1923) | BE-VERIFY ×2 · FE-GATE ×2 · **E2E-LEGAL at 683B only (checkpoint, covers 682A, 683A)** · OBS: month with one account locked, then both; stored row shown; totals tie to the per-account lists | — |
| **7 — Capstone** | 684A **Done** (PR #1924) | fresh stacks: two-accounts spec + the five suites green; BE-VERIFY once on `main`; gap report; closure | Serial, last |

Merge-conflict hotspots (the serial order removes them; a rebase re-greps): `TrustAccountService.java` (678A, 681A); `TrustLedgerQueryRepository.java` (681A; posting side untouched); `TrustTransactionService.java` (680A); `ClientTrustBalancesQuery.java` (683A, read by 682A); `AuditEventTypeRegistryTest` (678A, 683B, and 671A); `$TRES/wire/trust-contract.json` + `trust-wire-shapes.test.ts` (678A, 679A, 680A, 681A, 683A, 683B); `$FA/trust-accounting/page.tsx` (679A, 680A); `TrustBalanceCard.tsx` (679B, 681A); `trust-position-widget.tsx` (679A, 680A); `lib/types/trust.ts` (every FE slice); `TrustTools.java`, `tool-contract.json` (682B and 674A/674B); `legal-za/pack.json` (681B and 676A).

---

## Hard boundaries to verify at review

Every reviewer checks each line against the diff and the changed files. A boundary a slice cannot affect is marked "n/a — reason" in the PR's review block, never left blank.

| # | Boundary | How it is proved | First slice that must prove it |
|---|---|---|---|
| HB-1 | **No `isPrimary ?? [0]` / `accounts[0]` / `banking[0]` in frontend trust code**; one resolver | `no-primary-fallback.test.ts`, allow-list 3 → 2 → 0 (AC-4); it also fails when an allow-listed file no longer matches | 679B; empty from 681A |
| HB-2 | **Every posting dialog names its account** ("Into / From / On"), as text, never an input | dialog contract test over the ten dialogs | 679B (Trust tab chooser 681A) |
| HB-3 | **No posting SQL or rule changed** | diff of `TrustPostingService` effects, `TrustTransactionType`, posting-side queries is empty; the only `postedNow` change is the status re-read, and only with the red output pasted | 678A, then every backend slice |
| HB-4 | **A closed account is never offered for posting, and money never lands on one** | read-only switcher mode hides actions; `CloseVersusPostingRaceIntegrationTest`; approve-after-close refused | 678A (backend), 679B (UI) |
| HB-5 | **One primary among ACTIVE banking accounts, in the database** | CHECK + `uq_trust_accounts_one_primary`; `TrustAccountingSchemaTest`; `TrustPrimaryWritersScanTest` (three callers, each acquiring the lock first) | 678A |
| HB-6 | **Never a 500 on a duplicate or stale primary** | 409 `PRIMARY_EXISTS` / `PRIMARY_CHANGED` / `PRIMARY_NEEDS_SUCCESSOR` / `CLOSE_BLOCKED`; race tests | 678A |
| HB-7 | **Lock order** — primary lock → account row; matter → client → account for postings; firm-list lock last and takes no row lock; no posting takes an advisory lock | Javadoc (P-6); race tests with a closed-matter guard in play | 678A, 683B |
| HB-8 | **A statement for a client with one included account is byte-identical** | `SingleAccountStatementGoldenTest`, snapshot from unchanged code (P-13); snapshot files unchanged in later commits | 681B |
| HB-9 | **Totals equal their rows**: client total = Σ accounts, matter `balance` = Σ `accounts.totalHeld`, firm creditors = Σ lists | parity tests inside one `TrustSnapshotReads.read` | 681A, 683A |
| HB-10 | **Masked numbers only** on every new surface (`••••last4`) | `TrustAccountLabelsTest`; DTO review; MCP result has no full number | 678A, then each UI slice, 682B |
| HB-11 | **Tenant isolation** — another tenant's account, client, matter, transaction or investment id is 404 | one isolation test per new or changed endpoint and MCP tool | every backend slice |
| HB-12 | **A reconciliation completion never fails because of the firm list** | concurrency + mixed-lock-time test (P-1) | 683B |
| HB-13 | **The closed-matter lock survives** — no quick action on a closed matter, refusal text unchanged | `trust-balance-card-closed-matter.test.tsx`; `TrustClosedMatterLockIntegrationTest` green and unedited except for additive response fields | 680A, 681A |
| HB-14 | **Full `./mvnw verify` clean**; FE-GATE clean; legal suites at the checkpoints (M-6) | `<testcase>` totals in the PR; pre-existing failures triaged | every slice |

---

## Risk register

| # | Risk | Likelihood / impact | Mitigation and the slice that provides it |
|---|---|---|---|
| R-1 | Money lands on a closed account (close vs posting; approve after close) | Low / High | **678A** red-first race test; status re-read under `FOR SHARE` (FD-14); the close takes the account row |
| R-2 | Two primaries, or a deadlock between make-primary, close and postings | Low / High | **678A** advisory lock first, index backstop, latch tests; HB-7 |
| R-3 | V40 fails on a dev/demo schema with two primaries or a closed primary | Medium / Medium | **678A** data fixes before the CHECK; `current_schema()`-scoped guards; `V40DataFixIntegrationTest` walks such a schema; demo profile (`SECTION_86` primary) booted in OBS |
| R-4 | A user posts to the wrong account after switching | Medium / High | **679A/679B** server actions take the id as an argument, dialog bound to its opening account, SWR keys carry the id, "Into / From / On" line |
| R-5 | A screen silently keeps the old primary fallback | Medium / Medium | **679B** scan over whole files; HB-1 |
| R-6 | Single-account statements change for every existing client | Low / High | **681B** golden first; HB-8; a tenant-edited template keeps its legacy keys |
| R-7 | A CTS for a client with an old empty account gains a section | Certain / Low | FD-16 ruled; RG-2; named in the PR and the closure report |
| R-8 | Client totals disagree with the ledger cards | Low / High | **681A** parity test per row; one query; HB-9 |
| R-9 | Pending items hide behind paging or a closed matter | Low / Medium | **680A** firm-wide paged read on one snapshot; every producer type listed in the test; P-7 |
| R-10 | Firm-wide list: closed accounts stay "Not locked"; scope differs from the report | Medium / Medium | **683A** one shared assembly, scope SQL with tests for the four boundary cases (AU-2) |
| R-11 | Firm list blocks a reconciliation or freezes a wrong total | Medium / High | **683B** builds P-1 (a): store only when tied and no late entry; HB-12 |
| R-12 | Pack bumps collide with Phase 94 (676A) or break a reconcile chain | Medium / Medium | P-3; next version at build; sha256 chain tests; TrustReportsV4 snapshot (682A) |
| R-13 | 679B reviewed poorly at ≈ 58 files | Medium / Medium | three commits (P-14); two Opus reviewers read by commit |
| R-14 | The audit registry pin or wire pin goes red on `main` between slices | Medium / Low | P-5; each slice re-counts |
| R-15 | Exit-month / take-on e2e break outside the capstone | High / Medium | AC-7, P-15: 678A and 679B own their edits; take-on suite run there |
| R-16 | Legal wording released before sign-off | Low / High | [Release gates](#release-gates-attorney--not-build-blockers) |

### Noted, not fixed (carried by reference)
§20.1.5 out of scope in full, XC-2, XC-3, and the LOW backlog of #1910–#1913 in `tasks/handover-2026-11-29.md` that touches trust: matter pickers and the client-page `TrustBalanceCard` still offer closed matters (the backend refuses); the transfer refusal does not say which leg; the take-on dry run does not flag a closed matter. Reported in the closure report, never bundled.

---

## Epic 678: Trust Account Management — One Enforced Primary, Close Guard, Closed Accounts, Opened Date (E1)

**Goal**: A firm has at most one primary trust account, always an open GENERAL or SECTION_86 account, enforced by the database. An owner or admin opens Settings → Fees & trust → Trust accounting, edits an account (including its opened date, within bounds), makes another account primary (a stale page gets "The primary account has changed", never a 500), and closes an account only when every client ledger, investment, pending approval, draft reconciliation, unidentified deposit and the cashbook are clear. A blocked close says exactly what blocks it and names clients. Closing the primary promotes the only other banking account or asks for a successor. Closed accounts stay visible behind "Show closed accounts". A posting or approval that races a close is refused.

**References**: §20.2.1, §20.3.1, §20.3.2, §20.4.1, §20.6.7, §20.7.1–§20.7.2, §20.8.1–§20.8.5 (678 rows), §20.9, X1, X3–X5; ADR-404, ADR-405; FD-4, FD-5, FD-6, FD-12, FD-14; AU-3; D-1..D-4, D-6; AC-1..AC-3, AC-5..AC-7; P-2, P-4, P-5, P-6, P-8, P-9; RG-2.

**Dependencies**: none. **Scope**: Backend + Frontend together (M-1). **Verifies: 1.** **Estimated Effort**: XL

**Status**: **Done** (PR #1914), squash `05a070919`, 2026-12-01

### Slices

| Slice | Scope | Delivers | Files (est.) main · test · FE | Migration | Verify | PW / OBS | Depends on |
|-------|-------|----------|-------------------------------|-----------|--------|----------|------------|
| **678A** | **BE:** V40-or-next; `TrustPrimaryLock`, `TrustAccountDefaults`, `TrustAccountCloseGuard`, `TrustAccountLabels`, `ConstraintViolations`; create default + 409; make-primary; `openedDate` edit; close + close-check (AU-3); `includeClosed`, order, `isDefault`, last4; FD-14 re-check if red; `primary_changed` audit. **FE (M-1):** types + wire pin (P-5); Settings tab (Edit, Make primary, Close, Show closed accounts), Edit and Close dialogs, create-dialog primary rule, duplicate-name warning; create-dialog steps of exit-month and take-on specs (AC-7). Commits: baseline · backend · screens | E1 | ≈ 18 · 27 · 19 = ≈ 64 | tenant next free (**V40**, P-2) | **yes** | ✓ **E2E-LEGAL + take-on (checkpoint)**; OBS by API + psql, then in the browser | — · **Done** (PR #1914) |

### Tasks

| ID | Task | Slice | Notes |
|----|------|-------|-------|
| 678.1 | **Baseline on `main`** (before any code) | 678A | Into `$EV/baseline/README.md`: BE-VERIFY `<testcase>` total (last recorded **8407 / 0 / 55 skipped** @`4199fe7e5`), FE-GATE total (**5805**), and on fresh stacks legal-lifecycle (**105**), depth-ii (**40 + 4 skipped**), exit-month (**16**), take-on (**17**), portal e2e (**34**); audit registry count (**102**); next free tenant migration. Re-run, do not copy. 684A compares against these. |
| 678.2 | Scout and fan-out | 678A | Re-grep every §20.8.1 678A row and D-1..D-6. List tests to edit (AC-6): `$TT/TrustAccountingSchemaTest` (`:152`), `$TT/TrustAccountServiceTest`, `$TT/TrustAccountingControllerTest`, `$TT/TrustWireContractTest` + `wire/trust-contract.json`, `$BT/verticals/legal/statement/StatementBuilderClosedPrimaryAccountIntegrationTest` (`:206-208`), `$BT/dashboard/Trust{Position,BalanceTrend}IntegrationTest` (comments `:364`, `:551`; behaviour unchanged — one other account is promoted), `$TT/investment/TrustInvestmentServiceIntegrationTest` (close refusal), `$BT/audit/AuditEventTypeRegistryTest`, `$BT/activity/ActivityMessageFormatterTest`, and every test that expects 400 from close (10-file grep). Record in `$EV/678A/files.md`. |
| 678.3 | **Red first: close vs posting** | 678A | NEW `$TT/transaction/CloseVersusPostingRaceIntegrationTest`: (a) a deposit whose status read precedes a committed close (latch between the read and `findByIdForShare`), (b) an approval of a payment raised before the close, (c) control with the matter open throughout (D-2). Use the `TestMatterLockHelper` latch pattern; scope any `pg_stat_activity` probe to the test's own sessions. Paste the red output. Green → the item is dropped with the evidence and `postedNow` is not touched. |
| 678.4 | **Migration** | 678A | NEW `$MIG/V<next>__phase95_trust_primary_active_banking.sql`, body exactly §20.7.2 (three data fixes, default false, guarded CHECK `chk_trust_account_primary_banking`, drop `idx_trust_accounts_primary_general`, `uq_trust_accounts_one_primary`). Pattern `V33__phase93_trust_take_on.sql:18-107`. Tests: schema test updated; NEW `V40DataFixIntegrationTest` (renamed to the number taken) walks a schema with a closed primary, an investment primary and two active primaries. `BaselineSchemaParityTest` untouched. |
| 678.5 | Primary rules and default | 678A | NEW `$T/{TrustPrimaryLock,TrustAccountDefaults,TrustAccountLabels}.java`, `$B/exception/ConstraintViolations.java` (moved from `TrustReconciliationService:1316`; `TrustInterestMemoService` switches too). Advisory lock in the house form (P-6; pattern `BankStatementRepository:54`). `TrustAccount`: `setOpenedDate`, `close`, `isBanking`, package-private `setPrimary` (0 callers today). `TrustAccountRepository`: `findPrimary`, `existsPrimary`, `findActiveBankingOrdered`, `findStatus` (JPQL scalar), `findAllOrdered(includeClosed)`. Create (§20.3.1.2), make-primary (§20.3.1.3; `@IdempotentTrustWrite`, `expectedPrimaryId`). Delete `getPrimaryAccount()` (and fix the Javadoc mention in `DashboardService:627`). |
| 678.6 | Opened date, close guard, close-check | 678A | `UpdateTrustAccountRequest.openedDate` with the three bounds (§20.3.1.4). NEW `$T/TrustAccountCloseGuard.java` + `CloseCheck` (six blockers in order, samples ≤ 5 + counts, X3 text, one warning); repository counts (pending, draft reconciliation, open unidentified deposits with total, held investments). Close: lock → row → guard → successor rule → `close()` → promotion with audit; 409 `CLOSE_BLOCKED` with `blockers` (AU-3), 409 `PRIMARY_NEEDS_SUCCESSOR`. `GET …/close-check` (`MANAGE_TRUST`). |
| 678.7 | Posting re-check (only if 678.3 is red) | 678A | `TrustPostingService.postedNow`: `requireOpenAccount` after `lockForPosting`, scalar `findStatus`; titles per P-8, detail "Trust account is closed"; table-driven test over every type. `recordOpening` keeps its own path (a take-on targets an ACTIVE account under `FOR UPDATE`) but is covered by the same read. No other line of the class changes except the Javadoc (P-6, AC-1). |
| 678.8 | List, response, audit, pin | 678A | `GET /api/trust-accounts?includeClosed=` in §20.3.1.7 order, exactly one or no `isDefault`, `accountNumberLast4`. Audit: `trust_account.primary_changed` (registry 102 → **103**, or +1 on what is found), `created` + `is_primary`, `updated` + `opened_date_from/to`, `closed` + `was_primary`; `ActivityMessageFormatter` text for the new event if the registry requires one. P-5: `$FL/types/trust.ts`, `$FX/trust-wire-shapes.test.ts`. |
| 678.9 | Backend tests | 678A | NEW (§20.8.5): `TrustAccountPrimaryIntegrationTest` (≈ 6), `MakePrimaryRaceIntegrationTest` (≈ 4, two threads + latch), `TrustAccountCloseGuardIntegrationTest` (≈ 9, incl. +R100/−R100 with both names, and a pending item on a closed matter that can be rejected), `ClosePrimaryIntegrationTest` (≈ 4), `OpenedDateEditIntegrationTest` (≈ 6), `TrustAccountListIntegrationTest` (≈ 5), `TrustAccountDefaultsTest` (3), `TrustAccountLabelsTest` (5), `TrustAccountIsolationIntegrationTest` (list, get, make-primary, close-check, close → 404), `$BT/architecture/TrustPrimaryWritersScanTest`. |
| 678.10 | Backend observation | 678A | TIER-2. OBS by API on :8081 with psql evidence: make B primary, stale `expectedPrimaryId` → 409, duplicate primary create → 409, close blocked body, close at zero promotes, `audit_events` rows; demo profile boots with its SECTION_86 primary. |
| 678.11 | Settings screens | 678A | `$FA/settings/fees/_tabs/trust-accounting.tsx` (196 lines): row actions Edit / Make primary / Close with `MANAGE_TRUST` only, "Show closed accounts", closed rows with closed date, "Primary" badge, shared label. NEW `$CT/EditTrustAccountDialog.tsx`, `$CT/CloseTrustAccountDialog.tsx` (loads `close-check`; blockers, warning, successor text, promotion toast), make-primary `AlertDialog` (sends `expectedPrimaryId`). `$CT/CreateTrustAccountDialog.tsx` + `$CT/AddTrustAccountButton.tsx`: §20.8.2 rule, hidden for INVESTMENT, FD-12 warning in create and edit. Never two sibling `DialogTrigger asChild` (frontend anti-pattern). Actions in the tab's actions file; `$FL/schemas/trust.ts`. |
| 678.12 | Frontend tests and e2e | 678A | Changed: `$FX/trust-tabs-settings.test.tsx`, `$FX/settings/fees-tabs.test.tsx`, `$FX/trust-investment-basis.test.tsx`. NEW `$FX/trust/{edit,close}-trust-account-dialog.test.tsx`, make-primary test (stale 409 message). e2e: `trust-balanced-month.spec.ts:425-432`, `take-on.spec.ts:422-424` (AC-7), day-60 if its dialog steps touch the box. |
| 678.13 | Gates and observation (whole slice) | 678A | FE-GATE · **E2E-LEGAL + take-on (checkpoint, M-6)** · OBS below · then BE-VERIFY on the final head. OBS (two tabs, Alice + Bob): every X3 string on this screen, Carol sees no actions, closed account read-only. MARKERS backend + frontend · REVIEW by commit (Opus builder). |

### Key Files

**Create (backend):** the migration; `$T/{TrustPrimaryLock,TrustAccountDefaults,TrustAccountCloseGuard,TrustAccountLabels}.java`; `$B/exception/ConstraintViolations.java`; tests of 678.3, 678.4, 678.9.
**Modify (backend):** `$T/{TrustAccount,TrustAccountRepository,TrustAccountService,TrustAccountingController}.java`, `$T/transaction/{TrustPostingService,TrustTransactionRepository}.java`, `$T/reconciliation/{TrustReconciliationService,TrustReconciliationRepository}.java`, `$T/creditor/TrustInterestMemoService.java`, `$T/investment/TrustInvestmentRepository.java`, `$B/audit/AuditEventTypeRegistry.java`, `$B/dashboard/DashboardService.java` (Javadoc); the tests of 678.2.
**Create / modify (frontend):** 678.8, 678.11, 678.12.
**Read for context:** `TrustPostingService` class Javadoc (lock order), `TestMatterLockHelper`, `TrustReconciliationService:1240-1255`, `compose/seed/lib/trust.sh` (sends `isPrimary: true` for the first account: still valid).

### Architecture Decisions
- **One primary among ACTIVE banking accounts, enforced by CHECK + partial unique index, moved only under a per-tenant advisory lock** ([ADR-404](../adr/ADR-404-trust-primary-account-semantics.md)).
- **One default rule, in the backend, exposed as `isDefault`** ([ADR-405](../adr/ADR-405-trust-account-in-view.md)).
- **The close guard checks every client, not the sum, and returns named blockers** (FD-6, AU-3).

### Non-scope
- Any screen other than Settings (679+); narrowing the full account number (XC-2); moving money between accounts; `findByAccountTypeAndPrimaryTrue` (681B).

---

## Epic 679: Account In View — Switcher Foundation, Bank-Side Screens, Posting Dialogs, Investments (E2 + E3 dialogs)

**Goal**: Every bank-side trust screen names the account in view in its header and, when a firm has more than one eligible account, offers one switcher. The choice lives in the URL (`?account=`), survives links between trust screens, and never reaches a server action except as an argument. An unknown, foreign or wrong-type id falls back to the default with a notice; a closed account opens read-only with a notice. Every posting dialog says which account it posts into, from or on. Investments can be browsed per funding account or across "All banking accounts". The dashboard, home widget and screens agree on one default.

**References**: §20.3.2, §20.3.3, §20.4.2, §20.6.1–§20.6.5, §20.8.2–§20.8.5 (679 rows), X1–X4; ADR-405, ADR-406; FD-8, FD-15; A2; C5, C7, C11, C13; AC-4; P-14, P-15.

**Dependencies**: 678A. **Scope**: Backend + Frontend (679A, with M-2), Frontend (679B). **Verifies: 1.** **Estimated Effort**: XL

**Status**: 679A **Done** (PR #1915), squash `c6812acf7`, 2026-12-01; 679B **Done** (PR #1916), squash `917807423`, 2026-12-01

### Slices

| Slice | Scope | Delivers | Files (est.) main · test · FE | Migration | Verify | PW / OBS | Depends on |
|-------|-------|----------|-------------------------------|-----------|--------|----------|------------|
| **679A** | `DashboardService` default via `TrustAccountDefaults`, richer `TrustAccountRef`; `account-label`, `resolve-trust-account`, `trust-href`; switcher, chip, notice; dashboard page; home widget chip + "1 of N". **M-2:** `GET /api/trust-investments`; Investments page on `investment-funding`, "All banking accounts", Funding account column | Foundation, dashboard, Investments | ≈ 7 · 7 · 32 = ≈ 46 | — | **yes** | OBS on the dashboard, home and Investments (no E2E-LEGAL, M-6) | 678A · **Done** (PR #1915) |
| **679B** | Transactions, Client ledgers (list, card, print), Other creditors, Reconciliation (history, wizard, list detail chip); deep links; ten dialogs with the account line; scan | Bank-side screens | ≈ 0 · 0 · 58 = ≈ 58 (P-14) | — | **no** | ✓ E2E-LEGAL + take-on; OBS on every screen and dialog | 679A · **Done** (PR #1916) |

### Tasks

| ID | Task | Slice | Notes |
|----|------|-------|-------|
| 679.1 | Scout and characterise | 679A | Re-grep `DashboardService:529, :569, :630-648`, `TrustPositionResponse:37`, the two dashboard integration tests, home widget and its tests, wire pins (`TrustPositionResponse`, `TrustBalanceTrendResponse`). Characterise today's default on `main` (SECTION_86 primary ignored; INVESTMENT-only firm gets an investment account). `$EV/679A/files.md`. |
| 679.2 | Dashboard backend | 679A | §20.3.3 body: explicit id → `getTrustAccount` (404 unknown; CLOSED/INVESTMENT served), else the default, else 404 "No trust account" / "No open trust banking account has been configured" (re-pin `TrustPositionIntegrationTest:noTrustAccountConfiguredReturns404`). `TrustAccountRef` gains `isDefault`, `accountType`, `status`, `accountNumberLast4`. Both dashboard tests: SECTION_86 primary chosen, INVESTMENT never defaulted, explicit CLOSED id served, foreign id 404 (isolation). Wire pin both sides. |
| 679.3 | Resolver, label, href | 679A | NEW `$FL/trust/{account-label,resolve-trust-account,trust-href}.ts` per §20.6.2–§20.6.3. vitest: every rule 1–5, `string[]` params, `closed=1`, `all` only on `investment-funding`, foreign / unknown / wrong type / closed, no banking account, `any` fallback; label null last4; href merges and drops params. |
| 679.4 | Switcher, chip, notice | 679A | NEW `$CT/{TrustAccountSwitcher,TrustAccountChip,AccountNotice}.tsx`; client component, `router.replace`, `paramsToDrop`, hidden with one eligible account, closed toggle, test id `trust-account-switcher`; accessible name "Trust account". Plain-object props only (RSC boundary). |
| 679.5 | Dashboard page and home widget | 679A | `$FA/trust-accounting/page.tsx:178`, `actions.ts`: resolver, chip, switcher, notice, empty state, `accountId` to position / trend / transactions / statements; integrity flags deep-link with `trustHref`. `$C/dashboard/trust-position-widget.tsx`: chip, "1 of {N} trust accounts · Open the trust dashboard to switch" (the count label changes in 680A). `$FL/dashboard-types.ts`, `$FL/types/trust.ts`. Tests changed: `trust-dashboard`, `trust-position-widget`, `home-matrix`, `trust-balance-trend-chart`, `trust-coexistence`, `trust-wire-shapes`. |
| 679.6 | Firm-wide investments | 679A | `GET /api/trust-investments` (§20.3.3 SQL, filters, default sort `deposit_date desc, id`, `VIEW_TRUST` + module) in `$T/investment/{TrustInvestmentController,TrustInvestmentService,TrustInvestmentRepository}.java`. NEW `FirmInvestmentsIntegrationTest` (≈ 6: two funding accounts, filters, paging, stable order, module off 403) + isolation. `TrustInvestmentResponse` is already pinned; confirm no field change. |
| 679.7 | Investments page | 679A | `investments/page.tsx:65`, `InvestmentPageClient.tsx`, `actions.ts`, `$CT/investments-data-table.tsx`, `InvestmentBasisFilter.tsx`: kind `investment-funding`, `account=all`, "All banking accounts", Funding account column; in `all`, "Place" asks for an account first (dialog opens only once one is chosen). (The scan lands in 679B; this page is already converted, so it is never allow-listed.) Tests: `trust-investments-reports`, `trust/investments-data-table`, `trust/interest-eligible-investments`. |
| 679.8 | Gates and observation | 679A | BE-VERIFY · FE-GATE (no E2E-LEGAL, M-6: the 679B checkpoint covers it). OBS: seeded A + new B (Settings): switch on the dashboard, tiles and trend change, back/forward; `?account=<foreign>`, `<closed>`, `<investment>` notices; home chip; a SECTION_86 primary is the default on both sides. Investments: placements funded from A and from B in one list, sort and page, switch to B only. MARKERS · REVIEW. |
| 679.9 | Pages and actions | 679B | `transactions/page.tsx:114`, `client-ledgers/page.tsx:67`, `client-ledgers/[clientId]/page.tsx:111`, `other-creditors/page.tsx:97`, `reconciliation/page.tsx:67`, `reconciliation/new/page.tsx:276, :763-776` + their `actions.ts`; kinds: `banking` for transactions and ledgers, `any` for other creditors and reconciliation (FD-15). Wizard: switcher replaces the `<select>`, `confirmSwitch` before discarding a draft, URL drives the account. List detail `lists/[listId]/page.tsx`: chip only. `readOnly` hides every Record / Place / Pay action. **Carried from 679A (`$EV/679A/found.md`): remove the interim Record Transaction gate on the dashboard (F-679A-5 / D-65); F-679A-1 (scan regex), -7, -14, -15, -18. 679B must be merged before any deploy to a firm.** |
| 679.10 | Links and tables | 679B | `trustHref` in `print-statement-button`, `TrustIntegrityCard`, `transactions-data-table`, `client-ledgers-data-table`, `client-history-data-table`, `client-history-filters`, `reconciliations-data-table`, `FundLedgerTable`, `UnidentifiedDepositsTable`; SWR keys include the account id (§20.6.3 rule 4). Breadcrumbs unchanged. |
| 679.11 | Dialogs | 679B | The ten dialogs of §20.6.4 take `account: { id, accountName, accountNumberLast4 }` and render "Into / From / On: {label}"; callers `transaction-actions.tsx`, `ReconciliationSplitPane.tsx`, `UnidentifiedDepositsTable.tsx`, `InvestmentPageClient.tsx`, `TrustBalanceCard.tsx` (passes its resolved account; allow-listed until 681A). NEW dialog contract test (`$FX/trust/dialog-account-line.test.tsx`). |
| 679.12 | Scan | 679B | NEW `$FX/no-primary-fallback.test.ts`: the three §20.8.4 regexes over whole files in the five directories; allow-list: `TrustBalanceCard.tsx`, `clients/[id]/hero-tiles.ts` (681A), each with its slice; fails on a stale entry. Run the regexes on `main` first: nine files (the ten of AC-4 less Investments, converted in 679A). Pattern `no-terminology-remnants.test.ts`. |
| 679.13 | Tests and e2e | 679B | Two-account fixture in `trust-transactions`, `trust-client-ledgers`, `trust-other-creditors`, `trust-reconciliation` (10 `account-select` assertions), `trust-investment-basis`, `trust-investments-reports`, `trust-coexistence`, `trust/client-ledger-page`, `trust/trust-idempotency-{key,reload}`, the data-table tests, the four balance-card tests. e2e selectors per P-15: `day-45-recon-prescription:70`, `take-on:1072`, `trust-balanced-month:561`, `helpers/legal-lifecycle.ts`, `helpers/trust-balanced-month.ts`; `day-60-investments:173` picks by `isDefault`. |
| 679.14 | Gates and observation | 679B | FE-GATE · **E2E-LEGAL + take-on (checkpoint, M-6)**. OBS: on B — deposit, payment, transfer, reconcile, other creditors; on an investment account — reconciliation history; every dialog's line; a stale tab posts to the account its dialog names; closed account read-only everywhere. Screens at 1280 and 390 px. MARKERS · REVIEW by commit (P-14). |

### Key Files

**Create:** `$FL/trust/*` (3), `$CT/{TrustAccountSwitcher,TrustAccountChip,AccountNotice}.tsx`, `$FX/no-primary-fallback.test.ts`, `$FX/trust/dialog-account-line.test.tsx`, resolver/label/href/switcher tests, `$TT/investment/FirmInvestmentsIntegrationTest.java`.
**Modify (backend):** `$B/dashboard/{DashboardService,dto/TrustPositionResponse}.java`, `$T/investment/*` (3), `$BT/dashboard/Trust{Position,BalanceTrend}IntegrationTest.java`, `wire/trust-contract.json`.
**Modify (frontend):** the pages, dialogs, tables and tests of 679.5, 679.7, 679.9–679.11, 679.13.
**Read for context:** `frontend/CLAUDE.md` (RSC serialization), `$FL/page-href.ts`, `$C/shared` DataTable server-paged mode (ADR-395).

### Architecture Decisions
- **`?account=<id>` resolved once per request on the server by one resolver; actions never read the URL** ([ADR-405](../adr/ADR-405-trust-account-in-view.md)).
- **Bank-side screens switch; client-side surfaces aggregate** ([ADR-406](../adr/ADR-406-firm-wide-vs-per-account-trust-surfaces.md)).
- **The account in a dialog is text, not an input** (§20.6.4).

### Non-scope
- Trust tabs, hero tile and account chooser (681A); approvals page and firm-wide count (680A); reports picker (682A); the home page switcher (FD-8: none).

---

## Epic 680: Firm-Wide Approvals — Awaiting Approval Page, Panel and Home Count (E3)

**Goal**: A payment raised on any account can be seen and approved. A new "Awaiting approval" page and a dashboard panel list every item with its account, type, client, matter, amount, who recorded it and whether it needs a first or second approval. Buttons render only for members who may approve, and are disabled where the approver rules forbid it; the server still enforces every rule. The Transactions filter links to it, and the home widget counts every account.

**References**: §20.3.5, §20.4.3, §20.5.3, §20.6.1, §20.6.5, §20.8.5 (680A rows), X1–X3, X5; ADR-406, ADR-232; FD-8, FD-9; D-2, D-3; P-7.

**Dependencies**: 679A. **Scope**: Backend + Frontend together. **Verifies: 1.** **Estimated Effort**: M

**Status**: 680A **Done** (PR #1917), squash `bfd28424f`, 2026-12-01

### Slices

| Slice | Scope | Delivers | Files (est.) main · test · FE | Migration | Verify | PW / OBS | Depends on |
|-------|-------|----------|-------------------------------|-----------|--------|----------|------------|
| **680A** | `GET /api/trust-pending-approvals` (paged, approval mode, one snapshot); Awaiting approval page, dashboard panel, Transactions link, home count | E3 approvals | ≈ 6 · 5 · 17 = ≈ 28 | — | **yes** | (no E2E-LEGAL, M-6); OBS with Alice, Bob, Carol | 679A · **Done** (PR #1917) |

### Tasks

| ID | Task | Slice | Notes |
|----|------|-------|-------|
| 680.1 | Scout | 680A | Producers at HEAD: `TrustTransactionService:691, :809, :889`, credit-contra reversals (`TrustPostingService.postReversal` NEEDS_APPROVAL), `UnidentifiedDepositService` allocate and pay-to-Fund, s86(3)/(4) placements. Threshold rule in `approveTransaction` (now `:967-972`). Readers of the per-account list: 7 BE, 2 FE files. |
| 680.2 | Read model and endpoint | 680A | `TrustTransactionRepository.findPendingApprovals` (§20.3.5 SQL, `idx_trust_txn_status`), `TrustTransactionService.listPendingApprovals` (`REPEATABLE_READ`, read-only, clamp 100), NEW `dto/PendingApprovalResponse.java` (`transaction`, `account`, `approvalMode` from the account's own rule, `firstApprovedBy`/name), controller one-liner `VIEW_TRUST`. Names resolved in one batch. Wire pin both sides. The rule for `approvalMode` is extracted so `approveTransaction` and the read share it. |
| 680.3 | Backend tests | 680A | NEW `PendingApprovalsFirmWideIntegrationTest` (≈ 9): item on B listed with B; every producer type; order and paging; dual-mode `firstApprovedBy`; approve and reject from the listed id; after account close; **item on a since-closed matter: listed, approve 400 with the exact text, reject 200** (P-7, pattern `TrustClosedMatterLockIntegrationTest`); module off 403. Isolation: tenant B's items never listed, its id 404. |
| 680.4 | Frontend | 680A | NEW `$FA/trust-accounting/approvals/page.tsx`, `$CT/{PendingApprovalsTable,PendingApprovalsPanel}.tsx` (server-paged DataTable, ADR-395; prose columns `whitespace-normal`), actions; dashboard alert → panel, firm-wide; Transactions "{n} more awaiting approval on other accounts · View all"; widget count from `size=1`; nav and breadcrumbs entry. Button states: no capability → absent; recorder in single mode or first approver in dual mode → disabled with reason; refusal → toast with the server text. After an action both the list and the count revalidate. Tests: table states (≈ 8), panel, dashboard, widget, transactions, breadcrumbs, wire pin. |
| 680.5 | Gates and observation | 680A | BE-VERIFY · FE-GATE (no E2E-LEGAL, M-6: runs at the next checkpoint). OBS: Bob raises payments on A and B; Alice approves B's from the page and A's from the panel, ledger and cashbook of the right account move; dual-approval account needs two people; Carol sees the list with no buttons; closed-matter item refused then rejected; home count follows. MARKERS · REVIEW. |

### Key Files

**Create:** `$T/transaction/dto/PendingApprovalResponse.java`, `$TT/transaction/PendingApprovalsFirmWideIntegrationTest.java`, the page, panel and table, their tests.
**Modify:** `$T/transaction/{TrustTransactionRepository,TrustTransactionService,TrustTransactionController}.java`, `wire/trust-contract.json`, `$FA/trust-accounting/{page.tsx,actions.ts,transactions/page.tsx}`, `$C/dashboard/trust-position-widget.tsx`, `$FL/{types/trust.ts,nav-items.ts}`, `$C/breadcrumbs.tsx`, `$FX/trust-dashboard.test.tsx`, `$FX/dashboard/trust-position-widget.test.tsx`, `$FX/trust-transactions.test.tsx`, `$FX/trust-wire-shapes.test.ts`.
**Read for context:** `TrustTransactionService.approveTransaction`, `approveDualMode`.

### Architecture Decisions
- **Approvals are a firm-wide surface; approval rules stay per account** ([ADR-406](../adr/ADR-406-firm-wide-vs-per-account-trust-surfaces.md), [ADR-232](../adr/ADR-232-configurable-dual-authorization.md)).
- **Seeing is not approving**: `VIEW_TRUST` reads, `APPROVE_TRUST_PAYMENT` acts (X1).

### Non-scope
- A firm-wide transactions list (§20.4.8); a closed-matter badge (P-7); any change to approve/reject.

---

## Epic 681: Clients Across Accounts — Balances, Trust Tabs, Statement of Account and Client Trust Statement (E4 + E3 Trust tabs)

**Goal**: A client's page, hero tile and Trust tab show "Total held in trust" across every account with one row per account, and quick actions ask which account when more than one is open. A matter's Trust tab covers every client on the matter and equals the matter balance the closure gate uses. The SoA and CTS print every account the client holds money on or used, with a firm-wide total; a client with one included account gets exactly the document they get today.

**References**: §20.2.2, §20.3.4, §20.3.5 (Trust tabs), §20.3.6, §20.4.4, §20.5.2, §20.5.4, §20.6.1, §20.8.5 (681 rows), X1–X4; ADR-406, ADR-407, ADR-379; FD-2, FD-10, FD-16; C6, C10; D-5; P-9, P-13; RG-2.

**Dependencies**: 679A, 679B (681A); 681A (681B). **Scope**: Backend + Frontend (681A), Backend + packs (681B). **Verifies: 2.** **Estimated Effort**: L

**Status**: **Done**. 681A (PR #1918), squash `4f8792d57`, 2026-12-01 · 681B (PR #1919), squash `a80482023`, 2026-12-02

### Slices

| Slice | Scope | Delivers | Files (est.) main · test · FE | Migration | Verify | PW / OBS | Depends on |
|-------|-------|----------|-------------------------------|-----------|--------|----------|------------|
| **681A** | `clientBalancesByAccount`, `matterBalancesByAccount`, `ClientTrustBalancesService`, `GET /api/clients/{id}/trust-balances`, matter `accounts[]`; hero tile; `TrustBalanceCard` total + rows + chooser + every client; allow-list empty | E4 balances | ≈ 8 · 8 · 22 = ≈ 38 | — | **yes** | ✓ **E2E-LEGAL (checkpoint)**; OBS | 679A, 679B · **Done** (PR #1918) |
| **681B** | Golden first; `statementAccounts`; multi-account blocks in SoA and CTS; both templates + pack bump + reconcile; metadata + format hints; CTS inclusion (FD-16 a); delete `statementAccountId` and `findByAccountTypeAndPrimaryTrue` | E4 documents | ≈ 8 · 24 · 0 = ≈ 32 | — | **yes** | — (no UI); OBS with rendered PDFs | 681A · **Done** (PR #1919) |

### Tasks

| ID | Task | Slice | Notes |
|----|------|-------|-------|
| 681.1 | Scout | 681A | Re-grep `TrustLedgerQueryRepository:49-74, :603-610`, `TrustAccountService.matterBalance`, `TrustBalanceCard:96-99, :118-125, :238`, `hero-tiles.ts:68-74`, `matters/[id]/page.tsx:388` (D-5), six card test files. |
| 681.2 | Reads and service | 681A | Native queries exactly §20.3.4.1 / §20.3.4.2 (posting-side SQL untouched, HB-3). NEW `$T/ledger/ClientTrustBalancesService.java` (module guard, client 404, one `TrustSnapshotReads.read`, totals in Java; `read(...)` callable inside a caller's snapshot for 681B). `ClientLedgerController`: `GET /api/clients/{clientId}/trust-balances?asAt=&activitySince=`. `MatterTrustBalanceResponse.accounts[]` in the same snapshot as `balance`. Wire pin both sides (`ClientTrustBalances`, `AccountBalance`, `MatterAccountBalance`; `activityCount` stays off the wire as in §20.4.4). |
| 681.3 | Backend tests | 681A | NEW `ClientTrustBalancesIntegrationTest` (≈ 8: two accounts, s86(4) on the funding account, as-at, `activitySince`, zero-balance old account listed, unposted rows ignored, **row parity with `ClientLedgerService.getClientLedger`**, 404 unknown) + isolation; NEW `MatterTrustBalanceAccountsIntegrationTest` (≈ 6: `balance == Σ totalHeld`, two clients, invested on funding account, matter access 404 kept, module off → zero and no rows) + isolation. Changed: `MatterTrustBalanceEndpointTest`, `InvestmentClientLedgerReadSurfacesIntegrationTest` (additive only). |
| 681.4 | Card, tile, pages | 681A | `TrustBalanceCard.tsx`: headline "Total held in trust", per-account rows with "View ledger" (`trustHref`), General / Invested lines when non-zero; chooser when 2+ ACTIVE banking accounts (default: largest `totalHeld`, ties → default account); chosen client on a multi-client matter; **keeps `projectStatus`, the locked note and hidden actions, and renders no chooser on a locked matter** (D-5); locked-month warning uses the chosen account. `hero-tiles.ts`: new endpoint, subtitle "Across {N} accounts" / label, delete `primaryAccount()`; `client-header-card`, `client-page-data.ts`; `matters/[id]/page.tsx` passes the matter's clients for the trust panel only. Remove both allow-list entries (list empty). |
| 681.5 | Frontend tests | 681A | Six `trust-balance-card-*` / card files, `hero-tiles` (clients, matters), `client-header-card`, `ledger-totals-breakdown`, `trust-tabs-settings`, `trust-coexistence`, `stub-pages`, `no-primary-fallback`, wire shapes; NEW chooser test and two-client matter test. |
| 681.6 | Gates and observation | 681A | BE-VERIFY · FE-GATE · **E2E-LEGAL (checkpoint, covers 680A)**. OBS: client with R42 000 + R100 000 invested on A and R7 500 on B → tile, rows, total; deposit from the tab into B with the chooser; matter with two clients; closed matter shows the note and no actions; Carol (no `MANAGE_TRUST`) no chooser; figures equal the ledger cards. MARKERS · REVIEW. |
| 681.7 | **Golden on unchanged code** (first commit) | 681B | P-13: `SingleAccountStatementGoldenTest` + SoA and CTS HTML snapshots (deposits, payments, s86(4) block; module-withheld variant), green on `main`'s code. |
| 681.8 | Context builders | 681B | `ClientTrustStatementContext.statementAccounts` (§20.3.6), multi-account block and keys; `StatementOfAccountContextBuilder.readTrustBlock` (`:552-640`) and `FORMAT_HINTS`; `VariableMetadataRegistry:239-260`. CTS inclusion = every account ever used (FD-16). All inside the existing one-snapshot call. Delete `statementAccountId`, `heldOn`, tie-break, `log.warn`, `TrustAccountRepository.findByAccountTypeAndPrimaryTrue`. |
| 681.9 | Templates and pack | 681B | `statement-of-account.json`, `client-trust-statement.json`: two sibling `conditionalBlock`s on `trust.multi_account`; `loopTable`s (§20.3.6). `pack.json` 16 → next free, ADR-356 reconcile entries with sha256; pack tests: `LegalZaTemplateReconcileIntegrationTest`, `TemplatePackReconcileIntegrationTest`, `TemplatePackSeederReconcileTest`, `ConveyancingPackInstallTest`, `OrgSettingsIntegrationTest` + any the scout finds. |
| 681.10 | Tests | 681B | NEW `MultiAccountStatementIntegrationTest` (≈ 9, §20.8.5). Re-pinned, not deleted: the six tie-break cases and the `never()` verify in `StatementOfAccountContextBuilderTest`, `InvestmentStatementAccountSelectionIntegrationTest`, `StatementBuilderClosedPrimaryAccountIntegrationTest`, `ClientTrustStatementContextIntegrationTest`, `InvestedBlockStatementsIntegrationTest`, `TrustSnapshotReadsIntegrationTest`, `StatementTrustVisibilityIntegrationTest` (withheld stays withheld), `VariableMetadataEndpointTest`. |
| 681.11 | Gates and observation | 681B | BE-VERIFY · TIER-2. OBS: SoA and CTS PDFs generated in the browser for a one-account client (compared with `main`'s), a two-account client, and a client with an old empty account (CTS section appears, R-7); a tenant-edited template prints legacy keys with firm totals; portal document unchanged. PDFs in `$EV/681B/`. MARKERS · REVIEW (Opus builder). |

### Key Files

**Create:** `$T/ledger/ClientTrustBalancesService.java` + DTOs; tests of 681.3, 681.7, 681.10; golden snapshots under `$TRES`.
**Modify (backend):** `$T/transaction/TrustLedgerQueryRepository.java` (reads only), `$T/ledger/{ClientLedgerController,ClientTrustStatementContext}.java`, `$T/{TrustAccountService,TrustAccountRepository}.java`, `$T/dto/MatterTrustBalanceResponse.java`, `$B/verticals/legal/statement/StatementOfAccountContextBuilder.java`, `$B/template/VariableMetadataRegistry.java`, `$RES/template-packs/legal-za/{statement-of-account,client-trust-statement,pack}.json`.
**Modify (frontend):** 681.4, 681.5.
**Read for context:** `TiptapRenderer:216-228`, `ledger-totals-breakdown.tsx:60-66`, `TrustDataVisibility`.

### Architecture Decisions
- **One inclusion rule, shared by the Trust tab and both statements** ([ADR-407](../adr/ADR-407-multi-account-client-statements.md)).
- **"Total held in trust" = general + s86(4) invested** ([ADR-379](../adr/ADR-379-investment-accounting-on-the-books.md), FD-2).
- **Flattened context over existing nodes; output for one included account byte-identical** (C6, HB-8).

### Non-scope
- Clients/matters list columns (FD-3); portal (A4); moving money between accounts; narrowing trust read visibility (XC-6).

---

## Epic 682: Reports and MCP Across Accounts (E5)

**Goal**: Receipts & payments runs for "All banking accounts" and the Section 35 data pack for the firm, with per-account blocks and a closing comparison; every report picker shows the shared label and offers closed accounts. The AI tools can list the firm's trust accounts, work without an account id, and always say which account they used; a client's balance is answered across accounts.

**References**: §20.3.8, §20.3.10, §20.4.5, §20.4.7, §20.6.6, §20.8.5 (682 rows), X1–X3; ADR-409, ADR-406, ADR-356, ADR-304, ADR-397/399; FD-7, FD-13; AU-1; P-3, P-10; XC-4.

**Dependencies**: 678A (682A; ordered after 681B for pack-test churn), 678A + 681A (682B). **Scope**: Backend + Frontend (682A), Backend (682B). **Verifies: 2.** **Estimated Effort**: M

**Status**: 682A **Done** (PR #1920), squash `0a4f4455e`, 2026-12-02 · 682B **Done** (PR #1921), squash `36986a785`, 2026-12-02

### Slices

| Slice | Scope | Delivers | Files (est.) main · test · FE | Migration | Verify | PW / OBS | Depends on |
|-------|-------|----------|-------------------------------|-----------|--------|----------|------------|
| **682A** | `allOption`; R&P and Section 35 firm-wide; report pack v5 + RECONCILE; picker with shared label and closed accounts | E5 reports | ≈ 5 · 16 · 7 = ≈ 28 | — | **yes** | (no E2E-LEGAL, M-6); OBS with exported files | 678A, 681B (order only) · **Done** (PR #1920) |
| **682B** | Red-first paging (AU-1); `list_trust_accounts`; optional ids, `accountUsed`, client firm-wide balance; contract re-pin; egress annotations if 674B landed | E5 MCP | ≈ 5 · 11 · 0 = ≈ 16 (+4) | — | **yes** | — ; OBS over the MCP transport | 678A, 681A · **Done** (PR #1921) |

### Tasks

| ID | Task | Slice | Notes |
|----|------|-------|-------|
| 682.1 | Scout | 682A | `TrustReportPackSeeder:50` (`PACK_VERSION = 4`), `RECONCILE` (`:83-90`), `trustAccountParam:525`; `Section35DataPackQuery:110-140, :279, :523`; 25-file grep; `TrustReportsV1/V2/V3` snapshot pattern. |
| 682.2 | Definitions and pack v5 | 682A | `allOption` (`ALL_BANKING` / `ALL_TRUST`) per the §20.3.10 table; `trust-receipts-payments` and `section-35-data-pack` params optional; `PACK_VERSION` 5, RECONCILE entries, NEW `$TT/report/TrustReportsV4.java` (the shipped v4 bodies) and the reconcile chain test; pristine tenants move, edited ones stay. |
| 682.3 | Firm-wide queries | 682A | `TrustReceiptsPaymentsQuery`: one block per ACTIVE-or-in-period banking account ordered primary first, per-account totals, grand total. `Section35DataPackQuery.executeAll` with no account: per-account parts under account headings, investments firm-wide by section, schedule per account, creditors from the firm-wide assembly + closing comparison lines (X3). With an account: output unchanged (characterised first). |
| 682.4 | Backend tests | 682A | NEW `ReceiptsPaymentsAllAccountsTest` (≈ 5), `Section35FirmLevelTest` (≈ 6, no closed account in the creditors part — P-10). Unchanged-output cases for a chosen account. Edited: `TrustReportPackSeederIntegrationTest`, `TrustReportQueryIntegrationTest`, `Section35DataPackContentIntegrationTest`, `TrustReceiptsPaymentsReversedPairsIntegrationTest`, `TrustScheduleAndAgeAnalysisIntegrationTest`, `TakeOnReportsOverCutoverIntegrationTest`, `TrustReportCapabilityIntegrationTest` (gate unchanged), pack-version tests the scout finds. Isolation: foreign account id 404 / empty as today. |
| 682.5 | Picker | 682A | `reports/[reportSlug]/actions.ts:108-124` (`includeClosed=true`, `trustAccountLabel`, " (Closed)"), `report-parameter-form.tsx`, `entity-picker.tsx` (`allOption` label as the empty choice; required params keep none). Tests: `entity-picker`, `report-parameter-form`, `report-runner`, `reports/report-detail-page`. |
| 682.6 | Gates and observation | 682A | BE-VERIFY · FE-GATE (no E2E-LEGAL, M-6: runs at the next checkpoint). OBS: R&P for A, for B, for all (grand total = A + B); Section 35 firm-level PDF and CSV; a closed account's R&P; files in `$EV/682A/`. MARKERS · REVIEW. |
| 682.7 | **Red first: paging** | 682B | AU-1: `TrustToolsPagingTest` (no `page`) on `main`; `TrustTools:200`. Green → drop the NPE item with the evidence. Foreign account id → today's error shape recorded, then `not_found`. |
| 682.8 | Tools | 682B | NEW `mcp/dto/McpTrustAccountDto.java`; `TrustTools`: `list_trust_accounts` (`includeClosed` default true, masked), `get_trust_balance` three modes (§20.3.8, `ClientTrustBalancesService` for the client case), `list_trust_transactions` default + `accountUsed` + `clientAccountIds`; "No open trust banking account"; descriptions exactly X3. House pattern: enablement → `gatedTool` → audit. Amounts in minor units as today. |
| 682.9 | Contract, tests | 682B | `tool-contract.json` +1 tool and the changed schemas; NEW `ListTrustAccountsToolTest`, `TrustToolsDefaultAccountTest` (≈ 8: default, closed, investment id, client two accounts, none open, foreign id `not_found`, no capability, module off); edited `McpToolContractTest`, `CatalogueBatch2TrustBillingTest`, `McpReadOnlyRegistryTest`, `McpCapabilityGatingTest`, `McpAuditEmissionTest`. If 674B has landed: `@EgressField` per §20.3.8, `McpEgressWriter`, a coverage fixture. If not: add a note to `tasks/phase94-ai-egress-guard.md` that the DTO census grows (docs line in this PR). |
| 682.10 | Gates and observation | 682B | BE-VERIFY · TIER-2. OBS: JSON-RPC over the e2e backend's MCP transport as a member with and without `VIEW_TRUST`; raw bodies in `$EV/682B/mcp/`; no full account number in any body. After merge: XC-4 issue raised for the sibling repo. MARKERS · REVIEW. |

### Key Files

**Create:** `$TT/report/{TrustReportsV4,ReceiptsPaymentsAllAccountsTest,Section35FirmLevelTest}.java`, `$B/mcp/dto/McpTrustAccountDto.java`, MCP tests.
**Modify:** `$T/report/{TrustReportPackSeeder,TrustReceiptsPaymentsQuery,Section35DataPackQuery}.java`, `$B/mcp/tool/TrustTools.java`, `$B/mcp/dto/{McpTrustBalanceDto,McpTrustTransactionItem}.java`, `$TRES/mcp/tool-contract.json`, the tests above; the picker files.
**Read for context:** `ReportQuery.requiredCapability`, `McpCapabilityGuard`, `McpPagination`.

### Architecture Decisions
- **Firm-wide only where the reader is firm-level**: R&P and Section 35; a ledger card and a reconciliation stay per account (FD-7).
- **An omitted id means the shared default, always stated; a client balance is firm-wide** ([ADR-409](../adr/ADR-409-trust-mcp-default-account.md)).

### Non-scope
- `ClientTrustBalancesQuery` scope (683A, AU-2); MCP write tools; the sibling-repo skill doc (XC-4).

---

## Epic 683: Trust Creditors, All Accounts — Monthly View and Stored Firm List (E6)

**Goal**: From Reconciliation, a user opens "Trust creditors, all accounts" for a month end: each account's status (locked or not), every trust creditor firm-wide, the comparison against banking and investment accounts, and entries recorded after a lock. Accounts closed before the month no longer show as "Not locked" forever. When the last account's month locks, the totals tie and no entry was recorded late, Kazi stores one unchangeable firm-wide list for that month, built from the locked lists, and the page shows it; otherwise the page says why nothing was stored (P-1 (a)).

**References**: §20.2.3, §20.3.9, §20.4.6, §20.7.3, §20.8.5 (683 rows), X1–X3, X5; ADR-408, ADR-382, ADR-377, ADR-379, ADR-395; FD-1, FD-11; AU-2; AC-8; **P-1**, P-6, P-11, P-12; RG-1.

**Dependencies**: 678A, 679A (683A); 683A (683B). **Scope**: Backend + Frontend together. **Verifies: 2.** **Estimated Effort**: M

**Status**: **Done** (683A PR #1922, 683B PR #1923)

### Slices

| Slice | Scope | Delivers | Files (est.) main · test · FE | Migration | Verify | PW / OBS | Depends on |
|-------|-------|----------|-------------------------------|-----------|--------|----------|------------|
| **683A** | Scope fix + `assembleFirmWide` (AU-2); `FirmCreditorListService`; `GET /api/trust-creditors/all-accounts`; page | E6 view | ≈ 6 · 10 · 10 = ≈ 26 | — | **yes** | (no E2E-LEGAL, M-6); OBS | 678A, 679A · **Done** (PR #1922) |
| **683B** | `trust_firm_monthly_lists`; `FirmMonthlyListService.lockIfComplete` from `TrustMonthlyListService.lock`; reads; page shows the stored row; audit (stores only under the P-1 (a) conditions) | E6 record | ≈ 10 · 8 · 6 = ≈ 24 | tenant next free (P-2) | **yes** | ✓ **E2E-LEGAL (checkpoint)** incl. exit-month; OBS | 683A, P-1 · **Done** (PR #1923) |

### Tasks

| ID | Task | Slice | Notes |
|----|------|-------|-------|
| 683.1 | Scout and characterise | 683A | `ClientTrustBalancesQuery:155-224` (`findAll()` at `:164`); pin on `main`: a closed account is listed "Not locked" in later months and `fullyLocked` is false. 12-file grep. |
| 683.2 | Scope and assembly | 683A | Scope SQL exactly §20.3.9.2 as a repository query; package-visible `assembleFirmWide(LocalDate)`; per-account mode byte-identical. Tests: closed before / in / after the month, opened after with and without entries, opened mid-month, taken-on account before cutover (P-11, in scope). Re-pin `TrustReportQueryIntegrationTest`, `Section35DataPackContentIntegrationTest`, `Section35FirmLevelTest` (P-10). |
| 683.3 | Service and endpoint | 683A | NEW `$T/books/FirmCreditorListService.java`, controller, typed response (§20.4.6), one `TrustSnapshotReads.read`, default `periodEnd` = last month end, not a month end → 400, future → 400; rows paged 50/200, totals over every row. NEW `FirmCreditorListIntegrationTest` (≈ 8: ties to the per-account lists, LIVE flag, `fullyLocked`, after-lock entries, s86(3) note, paging totals, module off) + isolation. Wire pin both sides. |
| 683.4 | Page | 683A | NEW `$FA/trust-accounting/reconciliation/all-accounts/page.tsx`, `$CT/FirmCreditorList*.tsx` (status strip with `trustHref` links, comparison, server-paged rows, after-lock schedule, month-end picker); link from Reconciliation history; breadcrumbs; X3 text. vitest ≈ 8. |
| 683.5 | Gates and observation | 683A | BE-VERIFY · FE-GATE (no E2E-LEGAL, M-6: runs at the next checkpoint). OBS: A locked and B not → strip; both locked → `fullyLocked`; a closed account gone from the next month; totals equal the `client-trust-balances` report and the per-account lists; Carol can read it. MARKERS · REVIEW. |
| 683.6 | **Reproduce P-1** (before code) | 683B | Characterisation on `main`'s assembly: lock A, post a s86(3) placement dated in the month, lock the investment account → firm `difference` ≠ 0; the s86(4) variant → balanced but double. Output in `$EV/683B/` and the PR. Then build P-1 (a). |
| 683.7 | Migration and entity | 683B | NEW `$MIG/V<next>__phase95_trust_firm_monthly_lists.sql` per §20.7.3 (the `= 0` CHECK stays, as a backstop; P-1 (a)); immutable entity + repository in `$T/books/`, mirroring `TrustMonthlyList`; schema and migration-walk test (pattern `TrustMonthlyListsMigrationTest`). |
| 683.8 | Lock hook | 683B | `FirmMonthlyListService.lockIfComplete(periodEnd, lockedBy)` after `saveAndFlush` in `TrustMonthlyListService.lock`: firm-list advisory lock (P-6), scope, all locked?, no row yet?, **`adjustmentsSinceLock` empty for every in-scope list?, difference = 0?** (either no → store nothing, log one line with ids only, return; P-1 (a)), build from **locked lists only**, insert; unique violation → no-op. **It may never throw into the completion** (HB-12) and takes no row lock (HB-7). Audit `trust_firm_monthly_list.locked` (registry +1). No backfill (P-12). |
| 683.9 | Reads and page | 683B | `GET /api/trust-firm-monthly-lists`, `/{id}` (`VIEW_TRUST` + module). All locked but no row: the page shows the live view with the P-1 (a) "Not stored: …" line, derived on read (late entries present → the first sentence, else the second); nothing extra is persisted. Page reads the frozen row when one exists: "Locked {date}", frozen rows and totals, later accounts noted "Not in the locked list", after-lock schedule live beside it. Wire pin. |
| 683.10 | Tests | 683B | NEW `FirmMonthlyListLockIntegrationTest` (≈ 9): two accounts completing at once (latch) → one row; one of two locked → none; built from locked lists, not live; **mixed lock times, s86(3) and s86(4) (683.6) → completion succeeds, no firm row, page reason shown; a late entry dated in an *earlier* month → same; the same month with no late entry → stored**; immutable (no update/delete path); investment account in scope; closed account out of scope; isolation. `TrustMonthlyListIntegrationTest` unchanged green. FE vitest for the stored state. |
| 683.11 | Gates and observation | 683B | BE-VERIFY · FE-GATE · **E2E-LEGAL, checkpoint covering 682A and 683A** (exit-month on its own stack: the G month now also writes a firm row). OBS: reconcile A, B and the investment accounts for a month; the stored row appears with the last one; a back-dated entry afterwards shows beside it and changes nothing; a second month with a late entry between the two locks → both reconciliations complete, "Not stored" line shown. MARKERS · REVIEW (Opus builder). |

### Key Files

**Create:** `$T/books/{FirmCreditorListService,FirmCreditorListController,FirmMonthlyListService,TrustFirmMonthlyList,TrustFirmMonthlyListRepository,TrustFirmMonthlyListController}.java`, DTOs, the migration, tests, the page and components.
**Modify:** `$T/report/ClientTrustBalancesQuery.java`, `$T/TrustAccountRepository.java` (scope query), `$T/books/TrustMonthlyListService.java`, `$B/audit/AuditEventTypeRegistry.java` + test, `wire/trust-contract.json`, `$FX/trust-wire-shapes.test.ts`, `$FA/trust-accounting/reconciliation/page.tsx`, `$C/breadcrumbs.tsx`.
**Read for context:** `TrustMonthlyListService.lock` (`:236-283`), `TrustIntegrityService` (`INTER_ACCOUNT_NOT_ZERO`), ADR-382.

### Architecture Decisions
- **The view is the existing firm-wide assembly with its scope fixed, not a second query** ([ADR-408](../adr/ADR-408-firm-wide-monthly-trust-creditor-position.md)).
- **The stored list is written once, from locked lists only, by the completion that locks the last account** (FD-1).
- **Note from 683A review (D-219):** do not inject `FirmMonthlyListService` into `TrustMonthlyListService` — `lock()` → `lockIfComplete` → `ClientTrustBalancesQuery.assembleFirmWide` → `TrustMonthlyListService` is a constructor cycle. `lock()` publishes an in-transaction event (e.g. `TrustMonthlyListLockedEvent`, handled by `FirmMonthlyListService` via `@EventListener` / `@TransactionalEventListener(phase = BEFORE_COMMIT)`) or injects `ObjectProvider<FirmMonthlyListService>`; `lockIfComplete` still never fails a completion (ADR-408, HB-12). No further `books → report` imports (D-211).
- **Note from 683A delta review (D-222):** the allowed `books → report` surface is `ClientTrustBalancesQuery.assembleFirmWide` plus its public records/constants (`FirmWideList`, `AccountPart`, `Totals`, row keys); `FirmMonthlyListService` may use exactly that and nothing else from `report`. HB-12 inside the completion transaction: a Postgres SQL error aborts the whole transaction and a deferred INSERT fails at commit outside any try/catch, so `lockIfComplete` flushes inside its try (or uses a savepoint) and relies on the advisory lock so the unique-key backstop is never hit; `REQUIRES_NEW` cannot see the uncommitted last lock.

### Non-scope
- Any change to per-account lists or their lock; reopening a month; backfill (P-12); a user action to lock the firm list.

---

## Epic 684: QA Capstone — A Balanced Month With Two Accounts (E7)

**Goal**: The requirements' exit test is observed in the browser on a fresh stack, not inferred. One firm, two open banking accounts and one investment account each way: deposits on A and B for one client, a payment on B approved from Awaiting approval, a fee transfer into the chosen account, a s86(4) placement funded from B, an unidentified deposit on B; A and B reconciled; the all-accounts view ties and the firm list is stored; SoA and CTS show both accounts and the total; B made primary; A refused while a client holds money, accepted at zero, then visible read-only. The old single-primary assertions are rewritten, the take-on workaround removed, every suite is green, and a gap report and closure report close the phase.

**References**: requirements E7; §20.8.5, §20.11 684A, X4 (D-1, B-1); P-16; RG-1, RG-2 (carried, not cleared).

**Dependencies**: every slice merged. **Scope**: e2e + QA / Docs; **no product code**. **Verifies: 0** (BE-VERIFY once on `main` as an exit regression; +1 per defect-fix PR, reproduce-first, outside the run order). **Estimated Effort**: L

**Status**: **Done** (PR #1924, merged `f4057914c` 2026-12-02)

### Slices

| Slice | Scope | Delivers | Files (est.) main · test · FE | Migration | Verify | PW / OBS | Depends on |
|-------|-------|----------|-------------------------------|-----------|--------|----------|------------|
| **684A** | Opt-in two-account fixture; `trust-two-accounts.spec.ts` as its own project; D-1 rewrite; B-1 removal; five suites; OBS per epic; gap report; closure report | E7 | ≈ 0 · 0 · 8 (specs, helpers, config, seed opt-in) + evidence | — | **no** | ✓ fresh: two-accounts + lifecycle + depth-ii + exit-month + take-on + portal; BE-VERIFY on `main` | 678A–683B **Done** (PR #1924) |

### Tasks

| ID | Task | Slice | Notes |
|----|------|-------|-------|
| 684.1 | Two-account fixture | 684A | Opt-in in `compose/seed/lib/trust.sh` (env flag) or created through the UI by the spec; the default seed stays single-account (assert the default-seed suites are unaffected). No SQL. Ids in `qa_cycle/evidence/phase95-exit/fixture.md`. |
| 684.2 | `trust-two-accounts.spec.ts` | 684A | Own Playwright project `two-accounts` + `pnpm test:e2e:two-accounts` (P-16); the month script of the Goal, plus foreign/closed `?account=` and Carol's read-only view. `exact: true` on role names. Run alone on a fresh stack. |
| 684.3 | D-1 rewrite, B-1 removal | 684A | `trust-balanced-month.spec.ts:10, :306, :778-837`: "the account in view defaults to the primary; every posting dialog names its account". `take-on.spec.ts:20-24, :379-440`: take-on still into non-primary G; the first month's deposit and payment posted from `transactions?account=G`. Statement-line posting stays covered in exit-month. `day-60`, helpers as needed. |
| 684.4 | Observed per epic | 684A | Evidence table (epic → steps → screenshot, log line, psql figure, file). Documents: SoA, CTS, R&P all, Section 35 firm-level, firm list. MCP: `list_trust_accounts`, client balance, default transactions over the transport. Figures re-added by hand against the ledgers. |
| 684.5 | Race and refusal demo | 684A | Two browsers: make-primary conflict message; close blocked then allowed; approval of a payment on an account closed in between (refused). |
| 684.6 | Suites and exit regression | 684A | On fresh stacks, never overlapping Maven: two-accounts, legal-lifecycle, depth-ii, exit-month, take-on, portal — counts ≥ the 678.1 baseline (changes explained). BE-VERIFY and FE-GATE once on `main`. `no-primary-fallback` allow-list empty; grep evidence. |
| 684.7 | Gap report and closure | 684A | `qa_cycle/evidence/phase95-exit/gap-report.md` (severity, repro, file:line); defects → own reproduce-first PRs. Closure report appended to this file: exit verdict, gates, markers, decisions log, RG-1/RG-2 carried, residuals (XC-2..XC-4, §20.1.5). |

### Key Files

**Create:** `$E2E/trust-two-accounts.spec.ts`, `qa_cycle/evidence/phase95-exit/**`. **Modify:** `frontend/e2e/playwright.legal-lifecycle.config.ts`, `frontend/package.json`, `$E2E/{trust-balanced-month,take-on,day-60-investments}.spec.ts`, `frontend/e2e/helpers/{seed,legal-lifecycle,trust-balanced-month}.ts`, `compose/seed/lib/trust.sh` (opt-in), this file, `TASKS.md` rows 678–684 (orchestrator bookkeeping).

### Architecture Decisions
- **PASS means observed on a fresh stack; the capstone carries no product code** (house pattern; root `CLAUDE.md` §3).
- **The default seed stays single-account**, so every existing suite keeps proving that a one-account firm sees no change.

### Non-scope
- Clearing RG-1/RG-2; the sibling-repo skill doc (XC-4); fixing defects inside 684A.

---

## Closure report

Written by slice 684A (task 684.7, QA pass) on 2026-12-02. Shorthands: `$X` =
`qa_cycle/evidence/phase95-exit`, `$EV` = `qa_cycle/evidence/phase95`, dec =
`tasks/phase95-decisions.md`.

### C.1 Exit verdict

**Verdict (2026-12-02): the Phase 95 exit test (E7 / Epic 684 goal) is PASS, observed in the browser
on fresh stacks. The verdict is qualified: five rows of the per-epic observation are DEFERRED
(D-684-1 … D-684-4, D-684-6 — not observable in this fixture or after the month was locked, or not
driven at exit; each was observed by its own slice; 22 rows PASS), the server-side wording of one
684.5 refusal is DEFERRED (D-684-5), the one founder question it raised (D-231) was ruled on 2026-12-02 (keep the same-transaction save), and
the release gates RG-1 / RG-2 are carried, not cleared. No new HIGH or MEDIUM finding; one carried
HIGH (F-681B-19, pre-existing, template editor) and six carried MEDIUM stay open. It is not an
unqualified PASS.** The month script ran twice on its own fresh stack, single-shot: the builder's
run of record (13 / 13, `$X/suites/runs/two-accounts-run-of-record-pre-fix.txt`) and the QA re-run on stack O
(13 / 13, `$X/run-of-record/two-accounts-run.txt`), November 2026 as the month, with every figure
re-added by hand against the ledgers (`$X/obs-per-epic.md`).

| # | Exit-bar item (Epic 684 goal, 684.1–684.7) | Status | Evidence |
|---|---|---|---|
| 1 | Fresh stack, browser, single-shot; the default seed stays single-account | **PASS, observed.** Fixture built in the spec's step 1 (A's opened date moved with Edit; B General not primary; I s86(4)); the default seed is unchanged and every default-seed suite is at its floor (C.2) | `$X/fixture.md`; dec D-232 |
| 2 | Deposits on A and on B for one client | **PASS, observed.** A R 100 000,00 from `transactions?account=A` ("Into: A"); B R 60 000,00 from the client's Trust tab (chooser offered A, switched to B) | spec step 2 |
| 3 | A payment on B approved from Awaiting approval | **PASS, observed.** R 10 000,00 "From: B"; Account column = B's label; Alice's own Approve disabled; Bob approves from the page. Also from the dashboard panel (684.5 R0) | spec 3; `$X/race-demo/README.md` R0 |
| 4 | A fee transfer into the chosen account | **PASS, observed.** R 5 000,00 from the client's Trust tab with B chosen ("From: B"); fee note owes R 4 200,00 | spec 4 |
| 5 | A s86(4) placement funded from B | **PASS, observed.** Investments → All banking accounts → Place Investment → B ("From: B"), R 20 000,00 into I; funding column = B | spec 5; `$X/obs/shots/679-6-investments-all.png` |
| 6 | An unidentified deposit on B | **PASS, observed.** "CASH DEPOSIT BRANCH 0099" R 1 500,00 recorded from B's statement ("On: B") | spec 6 |
| 7 | A and B reconciled (and I, in scope for the firm list) | **PASS, observed.** B 5 lines / 4 auto-matched, R 26 500,00; A R 100 000,00; I R 20 000,00; all `COMPLETED`, bank = adjusted = cashbook (psql) | spec 6–8; `$X/obs/01-figures.txt` |
| 8 | The all-accounts view ties and the firm list is stored | **PASS, observed.** 146 500,00 = 126 500,00 + 20 000,00, difference 0,00; "Locked 02 Dec 2026"; one `trust_firm_monthly_lists` row; per-account lists 100 000 + 26 500 + 20 000 | spec 9; `$X/obs/03-browser.txt` [683-1]; `$X/obs/01-figures.txt` |
| 9 | SoA and CTS show both accounts and the total | **PASS, observed.** Previews (spec 10) and PDFs: SoA November "Total held in trust, all accounts: R145 000,00" (PDF over the API, D-242); CTS downloaded in the browser after the close (B 45 000,00, A 0,00) | `$X/obs/docs/soa-november.pdf.txt`, `cts-mlambo.pdf.txt` |
| 10 | B made primary; A refused while a client holds money, accepted at zero, visible read-only | **PASS, observed.** Close refused with two blockers (client ledger "Mlambo Family Trust", cashbook R 100 000,00); paid out today, Bob approves; "Close account"; row "Closed on 2 Dec 2026", no actions; closed notice on every bank-side screen | spec 11–12; `$X/obs/shots/679-2…679-5` |
| 11 | D-1 rewritten ("the account in view defaults to the primary; every posting dialog names its account") | **PASS.** exit-month 16 / 16 (builder, fresh stack, portal :3002); after review H1 every posting dialog of the month asserts its `dialog-account-line`, including the s86(4) withdrawal and the unidentified-deposit allocation ("On: {G}") — re-run 16 / 16 on a fresh stack | `$X/suites/runs/exit-month-pre-fix.txt`, `$X/suites/runs/exit-month.txt` |
| 12 | B-1 removed (take-on's first month posted from `transactions?account=G`) | **PASS.** take-on 17 / 17 (builder, fresh stack); after review H2 step 15's record dialogs on G assert "On: {G}" — re-run 17 / 17 on a fresh stack; closes Phase 93's **G93-1** | `$X/suites/runs/take-on-pre-fix.txt`, `$X/suites/runs/take-on.txt`; `$X/gap-report.md` § C |
| 13 | Every suite green, counts ≥ baseline | **PASS.** C.2 | `$X/suites/README.md` |
| 14 | 684.4 observed per epic (documents, MCP, figures by hand) | **PASS, qualified: 22 rows PASS, 5 DEFERRED** — closed-matter refusal (680A, D-684-1), a matter with two clients (681A, D-684-2), single-account PDF byte-identical (681B, D-684-3), "one account locked, then both" (683B, D-684-4), the switcher B → A and on the other bank-side screens (679A/679B, D-684-6; A → B on Transactions observed). The SoA PDF is over the API, not a browser download (D-242; `[681-2]` = known limit) | `$X/obs-per-epic.md`; `$X/gap-report.md` § A |
| 15 | 684.5 race and refusal demo (two browsers) | **PASS** — make-primary conflict from a stale tab; close refused while a payment is pending, then allowed; auto-promotion toast; raise-vs-close race hit on the first try, approval refused (UI disabled "Trust account is closed", server 400). **Sub-check DEFERRED**: the server's own "Trust account is closed" wording (the cover check answers first; needs money on a closed account) — dec D-240 | `$X/race-demo/README.md` |
| 16 | Gap report and closure report | **Done.** 0 new HIGH / MEDIUM; G95-1 LOW, F-684A-1 LOW, F-684A-2 LOW (review M3, helper refactor follow-up) | `$X/gap-report.md`; this section |

### C.2 Gates, suites and markers

Every e2e run is on its own freshly created stack (`e2e-down.sh && e2e-up.sh`, volumes removed),
from the worktree, under `/tmp/kazi-heavy.lock`, never overlapping a Maven run.

| Gate | 678.1 baseline (`$EV/baseline/README.md`) | Latest slice floor | Exit (684A) |
|---|---|---|---|
| BE-VERIFY (exit regression) | 8 407 / 0 F / 0 E / 55 skipped | 8 720 / 0 / 0 / 55 @ `f41c16cef` (683B) | **8 720 / 0 / 0 / 55, exit 0**, 990 report files — **on `main` @ `79ec8cb8b`**, run by the orchestrator (`./mvnw clean -q && bash scripts/verify.sh -q`), finished 2026-12-02 12:25 SAST. 684A touches no backend file |
| FE-GATE (`rm -rf .next`; lint, typecheck, format:check, test, build; node 20.11.1) | 565 files / 5 805 + 2 skipped | 591 / 6 410 + 2 (683B) | **all exit 0; 591 files / 6 410 passed + 2 skipped (6 412)** — **on the PR head `083a58359`** (after the review fixes), run by the orchestrator (`pnpm install; pnpm run lint; pnpm run typecheck; pnpm exec prettier --check .; pnpm run build; pnpm test`; lint 0 errors / 74 warnings; format "All matched files use Prettier code style!"), finished 2026-12-02 14:18 SAST (`$X/suites/fe-gate-review-fix.txt`). Pre-fix: builder, on the branch (base `79ec8cb8b`), 11:18Z, same counts (`$X/suites/fe-gate.txt`). Not run on `main` (dec D-243, superseded by the head run) |
| two-accounts (new, `pnpm test:e2e:two-accounts`) | — | — | **13 passed** (builder run of record, 51.9 s), **13 passed** (QA, stack O, 53.1 s) and **13 passed** (review-fix re-run, 55.7 s; step 10 adds Carol's read-only view with both accounts open) |
| E2E-LEGAL lifecycle | 105 | 105 | **105 passed** (2.9 min; stack L; `0637bc8d0`) |
| E2E-LEGAL depth-ii | 40 + 4 skipped | 40 + 4 | **40 passed / 4 skipped** (1.8 min; stack D; the known `test.fixme` + 3 opt-in probes) |
| exit-month (portal :3002), D-1 rewritten | 16 | 16 | **16 passed** (builder; 1.2 min); **16 passed** (review-fix re-run, H1; 1.3 min) |
| take-on, B-1 removed | 17 | 17 (679B) | **17 passed** (builder; 2.6 min; steps unchanged in number, D-235); **17 passed** (review-fix re-run, H2; 2.6 min) |
| portal e2e (production portal :3002) | 34 | 34 | **34 passed** (14.3 s; stack P) |
| navigation (D-151) | — | 17 | **17 passed** (6.8 s; stack N) |
| HB-1 `no-primary-fallback` | — (the scan lands in 679B with an allow-list) | empty since 681A | **`const ALLOW … = [];`** (`frontend/__tests__/no-primary-fallback.test.ts:38`), **28 passed**; grep evidence `$X/suites/no-primary-fallback.txt` |

Stacks D, P and N ran at `071a0e390`, which adds evidence only on top of `0637bc8d0` (`git diff
--name-only 0637bc8d0 071a0e390` lists `qa_cycle/` files alone), so every run exercised the PR's code.
The builder's runs were on the working tree whose files match the PR commit
(`shasum -a 256 -c $X/suites/files-sha256.txt`).

**Markers.** The verify-frontend marker is written by the orchestrator at merge. No backend marker:
684A changes no file under `backend/`; the exit regression is the BE-VERIFY on `main` above.

### C.3 Migrations as landed

Two tenant migrations, no global migration.

| Slice | File (`backend/src/main/resources/db/migration/tenant/`) | PR / merge |
|---|---|---|
| 678A | `V40__phase95_trust_primary_active_banking.sql` | #1914 `05a070919` |
| 683B | `V41__phase95_trust_firm_monthly_lists.sql` | #1923 `86e4a7171` |

**Next free: tenant V42, global V8** (last global `V7__portal_trust_invested_balance.sql`).

### C.4 Audit registry as landed

**104** entries (`AuditEventTypeRegistryTest` `hasSize(104)`): 102 (678.1 baseline) → 103 (678A,
`trust_account.primary_changed`) → 104 (683B, `trust_firm_monthly_list.locked`). 684A adds none.
Packs: legal-za templates v16 → v17 (681B), trust report pack v4 → v5 (682A).

### C.5 Slice PRs

Each SHA was checked with `git log --oneline -1 <sha>` on 2026-12-02.

| Slice | PR | Merge |
|---|---|---|
| 678A (with 678B, M-1) | #1914 | `05a070919` |
| 679A (with 679C, M-2) | #1915 | `c6812acf7` |
| 679B | #1916 | `917807423` |
| 680A | #1917 | `bfd28424f` |
| 681A | #1918 | `4f8792d57` |
| 681B | #1919 | `a80482023` |
| 682A | #1920 | `0a4f4455e` |
| 682B | #1921 | `36986a785` |
| 683A | #1922 | `318771338` |
| 683B | #1923 | `86e4a7171` |
| 684A | #1924 | `f4057914c` |

### C.6 Release gates RG-1, RG-2 — carried, not cleared

Both are attorney + founder sign-offs before release to a real firm (Non-scope of 684A). Neither
`$EV/legal/RG-1.md` nor `RG-2.md` exists yet.

| Gate | What is signed off | Questions to put to the attorney (from this phase) |
|---|---|---|
| RG-1 (FD-1, FD-11; 683A, 683B) | One firm-wide list of trust creditors each month (L-1); the accounts in scope (FD-11, incl. P-11); entries posted between two accounts' locks (P-1 ruled (a): no stored list for that month, with the two "Not stored" sentences); the wording of "Trust creditors, all accounts" | P-11 (D-215); the new wording outside X3 (D-214, D-226) |
| RG-2 (FD-6, FD-10, FD-16; 678A, 681B) | The close guard; the multi-account statement layout and wording; the CTS inclusion rule | D-45 / D-46; F-681B-1 / D-166 (SoA "Total held in trust, all accounts" beside "Trust balance held", general only — seen again at exit); F-681B-12 / D-184 (a v16-shaped CTS doesn't name the account); F-681B-3 (CTS header "Section 86(2) trust account" — seen again at exit); F-681B-15; G95-1 / D-241 (the Section 35 pack prints a s86(4) placement's account number in full) |

### C.7 Carried to the backlog (residuals, noted not fixed)

- **XC-2** (DEFAULT-ACCEPTED): the full `accountNumber` still reaches every VIEW_TRUST member on
  `TrustAccountResponse`; seen again at exit in the Settings rows. Same family: F-681A-3, F-683B-2
  (Place Investment option text shows the full number), and **G95-1** (Section 35 s86(4) line).
- **XC-3** (RULED, FD-3): `client-trust-balances` list-column definitions; follow-up only if the founder asks.
- **XC-4** (DEFAULT-ACCEPTED): the `trust-reconciliation` skill doc in `../claude-for-legal-sa` (call
  `list_trust_accounts` first); never in this repo; tracked in `$EV/682B/found.md` because the sibling
  repo has issues disabled.
- **XC-5** (accepted, X5): a posting started after an `openedDate` edit may be dated before it.
- **XC-6** (RULED, X1): a client-level trust read has no client-visibility check; kept, flagged.
- **§20.1.5 out of scope, in full** (architecture `:94-104`): moving a client's money between trust
  accounts (founder decision 3: a payment from A and a deposit into B); labelling accounts in the client
  portal (A4); any change to posting, approval or ledger rules beyond the stricter close guard, the
  primary rules and the under-lock status re-read; branch / office modelling; bank feeds or statement
  import changes; moving existing data between accounts or repairing historical statements; the D-135
  court-date items and the portal 14-day card (#1904–#1909); the clients-list and matters-list "Trust"
  column definition (FD-3); uniqueness of account names or numbers (FD-12: a warning, not a constraint).
- **LOW backlog of #1910–#1913 that touches trust** (task file "noted, not fixed"): matter pickers and
  the client-page `TrustBalanceCard` still offer closed matters (the backend refuses); the transfer
  refusal does not say which leg; the take-on dry run does not flag a closed matter.
- **Phase 95 LOW backlog**: D-37 (help text after unticking "Set as primary"); D-118 / F-680A-1 (a dual
  account's first approval accepted on a closed account; the final one is refused); D-120 / F-680A-3
  (approval notifications don't name the account); F-684A-1 (`evidenceShot` unbounded scroll wait,
  `frontend/e2e/helpers/trust-balanced-month.ts:265`); F-684A-2 (review M3: the D-234 copied posting /
  reconciliation helpers in three specs → account-aware exported helpers in `helpers/trust-balanced-month.ts`); 682B obs #3 (MCP "structuredContent does not
  match tool outputSchema" wording for a missing `customerId`, framework text).

### C.8 Gap-report findings and their follow-up

`$X/gap-report.md`: **0 new HIGH, 0 new MEDIUM**, 3 new LOW (G95-1, F-684A-1, F-684A-2), 6 DEFERRED sub-clauses
(D-684-1 … D-684-6: five rows of the per-epic observation and one 684.5 sub-check), Phase 93's **G93-1 closed** (the B-1 removal is its proof). No 684A finding needs a
reproduce-first PR; G95-1 waits for a founder / RG-2 ruling (D-241).

**Follow-ups after this phase, outside the run order, in this order (each its own reproduce-first PR,
BE-VERIFY when it touches the backend):**

1. D-97 resume a draft reconciliation that has a recorded line (F-679B-13, MEDIUM) **+ FU-95-1** discard
   draft (F-678A-1, MEDIUM; D-46 ruled), one PR.
2. D-98 the printed Client Ledger Statement names its account and client (F-679B-15, MEDIUM), own PR.
3. F-679B-22 the wizard's Back button while a reconciliation completes (MEDIUM, CodeRabbit Major), own PR.
4. D-130 / F-681A-1 the server refuses a client deposit on an INVESTMENT account, own PR.

Open HIGH / MEDIUM outside that list (re-grepped across `$EV/*/found.md`; no fix commit in git):

| ID | Sev | One line | Disposition |
|---|---|---|---|
| F-681B-19 | **HIGH**, pre-existing (not trust) | Saving a template in the editor drops every node's `attrs` (`TemplateEditorClient.tsx:115`) | D-185, founder list; own PR |
| F-681B-1 | MEDIUM, founder / RG-2 | SoA "Total held in trust, all accounts" beside "Trust balance held" (general only) | D-166, founder list; seen again at exit |
| F-682B-2 | MEDIUM, systemic | MCP tools gated by enablement + VIEW_TRUST only; `MCP_ACCESS` not enforced | D-210; own PR across every catalogue tool, red first |

**Founder list (rows still DEFAULT):** D-166, D-184, D-185, D-199, D-202, D-204, D-205, D-241.

**Founder question D-231 — RULED 2026-12-02: keep as is** (same-transaction save, ADR-408; ruling in this file's header, `a2b70bb72`, which landed while 684A was in review). The question as it was carried: CodeRabbit PR #1923 (Major,
`FirmMonthlyListService:158-170`): a `RuntimeException` from a proxied repository call inside the
firm-list hook marks the shared completion transaction rollback-only, so the `catch` does not protect
the completion. The orchestrator kept the ADR-408 / §20.3.9.3 same-transaction design; the only
containing alternative (`AFTER_COMMIT` + `REQUIRES_NEW`) is non-atomic. In plain English: *"Keep the
firm list in the same transaction as the last reconciliation (an unexpected database failure fails that
reconciliation), or move it after the commit (the reconciliation never fails, but a failure in that
moment loses that month's firm list for good)?"*

### C.9 Decisions logged by 684A

dec **D-232 … D-238** (builder): fixture created in the browser, seed unchanged (D-232); client / matter /
task / rate set up by API, every money, account, approval, reconciliation, lock and close action in the
browser (D-233); helpers copied into the new spec (D-234); take-on's first-month postings inside step 15,
17 tests kept (D-235); `qa/fixtures/take-on/README.md` updated (D-236); month order, P-1 (a) (D-237);
take-on R-3 expects exactly the two client-activity emails (D-238).
dec **D-239 … D-244** (QA): OBS and race on stack O after the spec (D-239); 684.5 R3 PASS for "refused",
server wording DEFERRED (D-240); G95-1 LOW to the founder list (D-241); SoA PDF over the API (D-242);
FE-GATE not re-run on `main`, navigation on its own stack (D-243; superseded: the orchestrator ran
FE-GATE on the PR head `083a58359`); MCP enable precondition (D-244).
dec **D-245** (PR #1924 review M2): `e2e-reseed.sh` unsupported after the two-accounts spec (fresh stack
only); seed unchanged.
All Status DEFAULT.

### C.10 Evidence paths

- `$X/fixture.md` — the fixture, worked figures, run-of-record ids (builder).
- `$X/suites/README.md`, `$X/suites/*.txt`, `$X/suites/runs/` — every suite and gate above.
- `$X/two-accounts-run/` — the builder's run of record (screenshots, statement CSVs, read-only psql).
- `$X/run-of-record/` — stack O: spec log, state, containers, head, backend / frontend log window.
- `$X/obs-per-epic.md`, `$X/obs/` — 684.4 (scripts, `01-figures.txt`, `03-browser.txt`, `shots/`,
  `docs/` SoA / CTS / R&P / Section 35 files, `mcp/` JSON-RPC bodies).
- `$X/race-demo/` — 684.5 (README, logs, screenshots).
- `$X/gap-report.md`, `$X/found.md` — findings.

**Post-merge bookkeeping** (done 2026-12-02 after the `f4057914c` merge) is the orchestrator's: this file's header (still "IN PROGRESS — 8/11
slices"), Epic 683's and Epic 684's `**Status**:` lines, `TASKS.md` rows 678–684, the verify-frontend
marker, and the PR body's audit-trail block.
