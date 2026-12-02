# 682A gates (builder, 2026-12-02)

| Gate | 682A |
|---|---|
| Red first (682.1–682.4, P-13) | commit 06214b536, first of the branch, test sources and test resources only (main's product code). `red-682A.txt`: 33 run, **17 red** (R&P / Section 35 without an account → 400 "Parameter 'trust_account_id' is required"; C-1 `accountLabel` absent; PACK_VERSION 4 ≠ 5; ledger rewind 5 → 4 updates 0 rows), **16 green on main**: the two characterisation cases (golden), the two isolation-as-today cases, the 11 existing seeder cases and the `TrustReportsV4` guard (every field of all nine v4 reports equals `shipped(slug)`, i.e. the copy is verbatim) |
| Golden written on main, green twice | `-Dgolden.reports.update=true` run wrote 6 snapshots and failed on purpose; then `ReceiptsPaymentsAllAccountsTest#withAnAccount_outputUnchanged`, `Section35FirmLevelTest#withAnAccount_outputUnchanged`: exit 0, exit 0 |
| Golden files untouched since | `git log --oneline origin/main.. -- backend/src/test/resources/golden/reports ReportGolden.java ReceiptsPaymentsAllAccountsTest.java Section35FirmLevelTest.java TrustReportsV4.java`: **1 commit** (06214b536). Golden green on the product head: the per-account R&P PDF-path HTML is byte-identical under the v5 template; rows/summary identical except the one C-1 key `accountLabel` (asserted = the account's label); the R&P CSV identical except the C-1 first column (asserted = the label); Section 35 per account identical (rows, summary, CSV, HTML) |
| Tier 1 | spotless:apply, compile, test-compile: exit 0 |
| Tier 2a (the slice's 15 classes, brief §12) | exit 0, **164 `<testcase>`**, 0 failures, 0 errors, 0 skipped (run on the backend tree of 425508de8; later commits change frontend, evidence and decisions only) |
| Tier 2b, line 1 (`trustaccounting/**`, `architecture/**`, `WireVocabularyContractTest`, `McpToolContractTest`) | exit 0, **1264 `<testcase>`**, 0 failures, 0 errors, 29 skipped (all in `TrustInterestChargesFundGroupTest`, as on 681A/681B); 681B line 1 was 1243 (+9 R&P, +9 Section 35, +3 seeder) |
| Tier 2b, line 2 (`reporting/**`, `provisioning/**`, `packs/**`, `seeder/**`) | exit 0, **345 `<testcase>`**, 0 failures, 0 errors, 0 skipped |
| Tier 2b, line 3 | not run: 682A changes only `report/**` (no class outside it; `TrustAccountRepository` / `TrustAccount` unchanged, only read) |
| FE-GATE (nvm node v20.11.1, `rm -rf .next`) | lint exit 0 (0 errors, 74 warnings = baseline); typecheck exit 0; format:check exit 0; **vitest exit 0, 589 files, 6343 passed, 2 skipped** (baseline 589 / 6334 / 2: +9 new cases); build exit 0 |
| Full backend verify, Backend CI | orchestrator at 797fac1a6 (the merged head): `./mvnw clean && bash scripts/verify.sh -q` exit 0, 981 reports, **8646 testcases / 0 failures / 0 errors / 55 skipped** (681B: 8621 / 55 skipped). Backend CI pass (43m42s) |
| FE-GATE, Frontend CI | orchestrator at 797fac1a6, nvm node v20.11.1: lint 0 errors (74 warnings), typecheck, format:check, vitest 589 files / 6343 passed / 2 skipped, build: exit 0. Frontend CI: first run FAIL on one unhandled error from an unrelated file (F-682A-8: all 589 files and 6343 tests passed); the failed job re-run passed (7m23s). The same frontend tree passed CI on fcef1d125 |
| Reviews | two Opus reviews REQUEST_CHANGES at fcef1d125 (F1 sweeps printed twice, F2 Difference untested, F3 equal labels); fixed in b0025295a; delta reviews APPROVE @797fac1a6 (PR body). CodeRabbit round 1: no actionable findings; no later round |
| E2E-LEGAL | not required (M-6; checkpoint 683B) |
| OBS | **PASS at b0025295a** (2026-12-02; fresh E2E stack from the worktree; Playwright MCP browser + read-only psql + backend log): checks 1–9 PASS, 6b (shared investment sweep printed once) PASS, nothing DEFERRED. R&P all = blocks A 12 500/4 200/4, B 7 800/450/3, closed C 1 500/1 500/2 (= each own run = psql), grand 21 800/6 150/9, investment account never a block; Section 35 firm-level Difference 50,00 = client-trust-balances firm-wide difference 50 = psql; no full account number in DOM, payloads, CSV or PDF; no-VIEW_TRUST role → 403 "This report requires the VIEW_TRUST capability" on all six firm-wide execute/export calls. Observations (none blocking): OBS-1 LOW firm pack part (5) schedule order (section, name) differs from parts (1)/(3)/(6) account order; OBS-2..4 pre-existing, out of scope. `obs/README.md` |
| HB-3 | `git diff origin/main --stat` on `TrustPostingService`, `TrustTransactionType`, `TrustLedgerQueryRepository`, `transaction/**`: empty. The one new SQL is a read-only report-side `TrustReportQueryRepository.accountsWithPostingsBetween` |
| HB-10 | `git diff origin/main -- backend/src/main frontend/{app,components,lib}` added lines matching `getAccountNumber()` / `62000004821` / `accountNumber.slice`: **0** (the picker's own masking code was removed; labels via `TrustAccountLabels.label` / `trustAccountLabel`). Tests assert no full number in R&P all-mode rows, HTML, CSV, the Section 35 firm pack HTML and CSV, and the picker options |
| HB-11 | `ReceiptsPaymentsAllAccountsTest.foreignAccountId_listsNothing_asToday`, `ReceiptsPaymentsAllAccountsTest.allBankingAccounts_neverAnotherFirmsAccount`, `Section35FirmLevelTest.foreignAccountId_isNotFound_asToday`, `Section35FirmLevelTest.firmLevel_neverAnotherFirmsAccount` |
| Gate (X1, AC-10) | `TrustReportCapabilityIntegrationTest.firmWideReceiptsPaymentsAndSection35_withoutViewTrust_are403` (CSV, PDF, execute: 403 ProblemDetail, "VIEW_TRUST") + `firmWideSection35_withViewTrust_is200`; gate code unchanged |
| HB-1/2/4–9/12/13 | n/a: no posting dialog, no posting, no primary write, no lock, no statement, no firm list in this slice |

## Pack 5

New heads: `trust-receipts-payments` parameterSchema `sha256:13d9cb36…96b3`, columnDefinitions `sha256:fbc7ddcd…7561`, templateBody `sha256:0555f89c…808f`; `client-trust-balances` parameterSchema `sha256:60883fef…dc2a`; `trust-position` and `unidentified-deposits-age-analysis` parameterSchema `sha256:ee2fb696…d6a8` (same parameter list); `trust-interest-charges-schedule` parameterSchema `sha256:227439ae…ba58`; `section-35-data-pack` parameterSchema `sha256:cf74673d…38df`. Unchanged (hash identical to v4): the three required reports' parameterSchema, every other column set and body, Section 35 body (`SECTION_35_V4_HASH` kept).

Re-pointed `to` (v4 entries of a field that moved again): R&P columnDefinitions (from v3 `00d8f0ba…`), R&P templateBody (from v3 `0869fce0…`), client-trust-balances parameterSchema (from v3 `5f8d0e0d…`). Appended: 8 entries, each from its v4 value (`TrustReportsV4`). The four v4 membership entries stay first. The generalised chain test (`reconcileBlock_v5_…`) computes the whole expected block from V1/V2/V3/V4 and the head over all nine reports; `v4Snapshot_isTheV4HeadOfEveryEntry` pins every v4 head literal to `TrustReportsV4`.

## Mutations

One product line changed at a time, `ReceiptsPaymentsAllAccountsTest,Section35FirmLevelTest,TrustReportPackSeederIntegrationTest` run (M2, M3, M8 re-run with `-Dspotless.check.skip=true`: the first run stopped at spotless:check), the file restored with `git checkout`; `git status` clean of product changes afterwards. Frontend: the named vitest file. **13 of 14 killed.**

| Mutation | Result | Failing tests | Among them |
|---|---|---|---|
| M1 investment account in scope (drop `isBanking` filter) | killed | 7 | allBankingAccounts_oneBlockPerAccount_…, closedBeforeThePeriod_… |
| M2 ACTIVE accounts not in scope | killed | 1 | allBankingAccounts_closedBeforeThePeriod_isNotABlock |
| M3 block order by name, not `findAllOrdered` | killed | 5 | allBankingAccounts_oneBlockPerAccount_inTheAccountOrder_… |
| M4 all-mode rows without `trustAccountId` | killed | 2 | eachBlockIsTheAccountsOwnJournal_…, rowsNameTheirAccount_masked |
| M5 no top-level brought-forward with one block | killed | 1 | eachBlockIsTheAccountsOwnJournal_broughtForwardInItsBlockOnly |
| M6 running balance not started at 0 | killed | 3 | eachBlockIsTheAccountsOwnJournal_…, both golden cases |
| M7 comparison `Difference` sign flipped | **survived** (killed in the fix round below) | 0 | the fixture's books are balanced and no bank statement is known, so creditors = banking + investment and the difference is 0 either way; killing it needs a bank statement that differs from the cashbook (an import through the API) — follow-up, not a product defect |
| M8 creditors part for the first account, not firm-wide | killed | 1 | firmLevel_creditorsAreTheFirmWideList_withTheClosingComparison |
| M9 per-account part names without the label | killed | 3 | firmLevel_sectionsInPartOrder_…, perAccountParts_…, pdfAndCsvRender |
| M10 `allOption` on a required parameter (investment-register) | killed | 4 | reconcileBlock_v5_…, installedAtV4_isReconciledToV5_fieldsMove |
| M11 R&P account left required | killed | 4 | reconcileBlock_v5_…, installedAtV4_firmEditedFieldSurvives |
| M12 comparison rows unmarked (`_comparison` dropped) | killed | 1 | firmLevel_creditorsAreTheFirmWideList_withTheClosingComparison |
| F1 picker without " (Closed)" | killed | 1 | reports-api: lists every trust account with the shared label |
| F2 all label on a required param | killed | 3 | report-parameter-form: keeps a required trust account on the placeholder |

## Re-pinned, not weakened

| File | Re-pin |
|---|---|
| `TrustReportPackSeederIntegrationTest` | ledger / status 4 → 5; rewinds 5 → 3 / 5 → n; the v4-only chain test (survivors × fields) folded into the v5 chain over all nine reports (a superset); the commit-1 V4 guard replaced by the permanent v4-head hash pin |
| `PackInstallBackfillTest:70` | `trust-reports` "4" → "5" |
| `PackReconciliationRunnerTest:265-272` | v4 → v5 (comment, `5`, `"5"`) |
| `ReportAuditRowsIntegrationTest.refusedPdfExport_writesNoRow` | the 400 now comes from the missing `financial_year_end` (the account is optional, D-197); same intent: a refused export writes no audit row |
| `TrustReportQueryIntegrationTest.everyV4Template_…` → `everyTemplate_…` | the nine per-account parameter sets unchanged, plus the two firm-wide sets; also asserts no raw `${` |
| `reports-api.test.ts` | old label "Main Trust ••••6789" and URL `/api/trust-accounts` → shared label "Main Trust · ••••7890", " (Closed)", `?includeClosed=true`, the two-account fixture; the no-full-number assertion kept for every account |

## Fix round — PR #1920 review (F1, F2, F3; 2026-12-02)

Product: `Section35DataPackQuery` only (firm mode). F1 (D-198): part (6) once per account of part (5)'s list (banking accounts, then the investment accounts in `findAllOrdered` order), each with that account's own sweeps. F2: the "Difference" row is the list's own `summary.difference`. F3 (D-199): `partLabels` appends " (2)", " (3)", … to a later account whose label equals an earlier one's. Single-account path untouched; golden files and `ReportGolden` untouched (`git status` clean under `backend/src/test/resources/golden`). `TrustReportPackSeeder` unchanged (pack 5 chain as before).

Fixture additions in `Section35FirmLevelTest` through the HTTP endpoints only (no SQL): I4's April statement imported (`POST /api/trust-accounts/{id}/bank-statements`), line 1 recorded as `INVESTMENT_INTEREST` GROSS on the investment funded from A, line 2 recorded as `FUND_SWEEP` (R 5.00; `POST /api/bank-statement-lines/{id}/record`); A's June statement with an R 50 service fee the cashbook does not have, reconciliation created and calculated at the year end (`POST /api/trust-accounts/{id}/reconciliations`, `POST /api/trust-reconciliations/{id}/calculate`) → A's adjusted bank balance R 50 below its cashbook, firm Difference R 50.00. F2 was pinned through the API route (not the unit-test fallback). New tests: `firmLevel_sweepOnASharedInvestmentAccount_isPrintedOnce`, `firmLevel_twoAccountsWithTheSameLabel_eachRowUnderOneHeading` (own firm `org_s35fl_twins`). Amended: `firmLevel_perAccountParts_equalTheAccountsOwnPack` (parts (1), (3) only, per D-198), `firmLevel_sectionsInPartOrder_…` (I4 / I3 sweep parts), `firmLevel_creditorsAreTheFirmWideList_withTheClosingComparison` (Difference = 50.00 = creditors − held = list `difference`).

| Gate | Fix round |
|---|---|
| Tier 1 | spotless:apply, compile, test-compile: exit 0 |
| Tier 2a (15 classes, brief §12) | exit 0, **166 `<testcase>`** (164 + 2 new), 0 failures, 0 errors, 29 skipped (all `TrustInterestChargesFundGroupTest`, as in line 1) |
| Tier 2b line 1 | exit 0, **1266 `<testcase>`** (1264 + 2), 0 failures, 0 errors, 29 skipped (`TrustInterestChargesFundGroupTest`) |
| Tier 2b line 2 | exit 0, **345 `<testcase>`**, 0 failures, 0 errors, 0 skipped |
| Tier 2b line 3 | not run: the change is inside `report/**` (calls the existing `TrustAccountRepository.findAllOrdered`, no class outside `report/**` changed) |
| Full backend verify | orchestrator (Tier 3) |

### Fix-round mutations (`Section35FirmLevelTest`, one at a time, file restored from a copy; `diff` clean afterwards) — 5 of 5 killed

| Mutation | Result | Failing test |
|---|---|---|
| MF1 part (6) of a banking account back to `scheduleAccounts(account, investments)` (the pre-fix de-dup gap) | killed | firmLevel_sweepOnASharedInvestmentAccount_isPrintedOnce (the sweep row 3×: A, B, I4) |
| M7a `Difference` = list `difference` negated | killed | firmLevel_creditorsAreTheFirmWideList_withTheClosingComparison |
| M7b `Difference` = held − creditors (the review's sign flip) | killed | firmLevel_creditorsAreTheFirmWideList_withTheClosingComparison |
| M7c `Difference` from the wrong key (`creditorTotal`) | killed | firmLevel_creditorsAreTheFirmWideList_withTheClosingComparison |
| MF3 no " (n)" suffix on an equal label | killed | firmLevel_twoAccountsWithTheSameLabel_eachRowUnderOneHeading |
