# 683A gates (builder, 2026-12-02)

| Gate | 683A |
|---|---|
| Red first (683.1) | commit 47edf9660, first of the branch, test sources only (main's product code). `red-683A.txt`: `ClientTrustBalancesScopeIntegrationTest` 9 run, **2 red** (an account closed before the month is listed firm-wide with the LIVE note, its own Fund line, and `fullyLocked` false; an account opened after the date with no entries is listed), **7 characterisation cases green on main** (closed in / after the month, opened after with an entry on or before the date, opened mid-month, taken on before its cutover (P-11), investment account, per-account mode on a closed account) |
| Tier 1 | spotless:apply, compile, test-compile: exit 0 |
| Tier 2a (brief's 28-class list: the slice's classes, the query's callers, wire pin, TIER-2 scanners) | exit 0, **174 `<testcase>`** in 28 reports, 0 failures, 0 errors, 0 skipped |
| Tier 2b, line 1 (`trustaccounting/**`, `architecture/**`, `WireVocabularyContractTest`, `McpToolContractTest`) | exit 0, **1288 `<testcase>`** in 130 reports, 0 failures, 0 errors, 29 skipped (all `TrustInterestChargesFundGroupTest`, as on 681A..682B); 682A line 1 was 1264 |
| Tier 2b, line 2 (`dashboard/**`, `takeon/**`, `verticals/legal/statement/**`, `mcp/**`, `integration/ai/skill/**`, `reporting/**`, `demo/seed/**`) | exit 0, **1065 `<testcase>`** in 126 reports, 0 failures, 0 errors, 0 skipped |
| Wire pin | `-Dtrust.contract.update=true` once (+5 records: `FirmCreditorListResponse`, `FirmCreditorAccount`, `FirmCreditorComparison`, `FirmCreditorRow`, `FirmCreditorAfterLockEntry`; only additions, enums unchanged), then green without the flag; frontend `trust-wire-shapes.test.ts` +5 names, +5 `Required<T>` literals |
| FE-GATE (nvm node v20.11.1, `rm -rf .next`) | lint exit 0 (0 errors, 74 warnings = baseline); typecheck exit 0; format:check exit 0; **vitest exit 0, 591 files, 6388 passed, 2 skipped** (baseline 589 / 6343 / 2: +2 files, +45 cases); build exit 0 (route `/org/[slug]/trust-accounting/reconciliation/all-accounts`) |
| Full backend verify (Tier 3), Backend CI | orchestrator (not run by the builder) |
| E2E-LEGAL | skipped (M-6; checkpoint 683B) |
| OBS | **PASS at a294a0db7** (2026-12-02, fresh E2E stack from the worktree, Playwright MCP): A and B + closed C + D opened after the month. Nov: A locked / B not, then both locked; firm 19 000 = Σ rows = A 14 000 (locked list) + B 5 000 = firm-wide client-trust-balances = psql; bank 19 000, difference 0; "2 accounts" cell for Acme. AU-2: D (opened 1 Dec, no entries) absent from Nov; C closed 2 Dec in scope for Nov (fullyLocked false), after a documented backdate of C to 20 Oct gone from Nov (fullyLocked true) and listed in Oct; Sep empty, "No trust account was open in this month.", fullyLocked false. Invalid / non-month-end / future `?periodEnd=` fall back to 30 Nov, no error; past-the-end page keeps the month. Carol 200 (page + API); without VIEW_TRUST 403 + 404 page. No full account number in DOM or payloads. Backend 0 ERROR. Evidence `obs/README.md`; F-683A-1 LOW (Spring lenient date) |
| HB-3 | `git diff origin/main --stat` on `transaction/**`, `TrustMonthlyListService`, `TrustReportAccounts`, `db/migration`: empty. The one new SQL is the read-only `TrustAccountRepository.findInScopeForMonth` (§20.3.9.2 verbatim) |
| HB-9 | `FirmCreditorListIntegrationTest.totalsEqualTheirRows` (creditor total = Σ rows = Σ accounts' own lists; difference = creditors − banking − investment), `aLockedAndALiveAccount_tieToTheirOwnLists` (locked = the locked list's `creditorTotal`; live = the per-account `client-trust-balances` summary), `paging_rowsArePaged_totalsCoverEveryRow` — one `TrustSnapshotReads.read` per request |
| HB-10 | DTO has no `accountNumber` (`accountNumberLast4` via `TrustAccountLabels.maskedLast4`); `FirmCreditorListIntegrationTest.noFullAccountNumber`; vitest: RSC props and rendered HTML contain no fixture account number; diff grep for `62000004821` / `getAccountNumber()` printed outside a mask: 0 |
| HB-11 | `FirmCreditorListIntegrationTest.isolation_anotherFirmsAccountsAndClientsNeverAppear` (no account id, client id or name of another firm) |
| Gate (X1) | `FirmCreditorListIntegrationTest.gates` (401 no auth; 403 "Access denied" without VIEW_TRUST; plain member 200), `moduleOff_is403` ("Module not enabled", `trust_accounting`) |
| HB-1/2/4–8/12/13 | n/a: 683A posts nothing, changes no primary, no statement, no lock path, stores nothing |

## Review-fix round (reviewers + CodeRabbit round 1, 2026-12-02)

| Gate | Result |
|---|---|
| Red first (A2) | `FirmCreditorListIntegrationTest.noAccountInScope_isEmpty_andNotFullyLocked` run against the old `fullyLocked` (`allMatch` over an empty list): **1 failure** ("Expecting value to be false but was true"); green with the fix |
| Tier 1 | spotless:apply, compile, test-compile: exit 0 |
| Tier 2a (the 18-class list + new `FirmCreditorListPeriodUnitTest`) | exit 0, **147 `<testcase>`** in 19 reports, 0 failures, 0 errors, 0 skipped |
| Tier 2b, line 1 (`trustaccounting/**`, `architecture/**`, `WireVocabularyContractTest`, `McpToolContractTest`) | exit 0, **1295 `<testcase>`** in 131 reports (was 1288 / 130: +3 scope boundary cases, +1 empty-scope case, +3 period unit cases), 0 failures, 0 errors, 29 skipped (all `TrustInterestChargesFundGroupTest`) |
| Tier 2b, line 2 | not re-run: no class outside `verticals/legal/trustaccounting/**` imports `ClientTrustBalancesQuery` or `FirmCreditorListService` (grep) |
| Wire pin | unchanged: no DTO changed (`FirmWideList` / `Totals` are internal records, not wire) |
| FE-GATE (nvm node v20.11.1, `rm -rf .next`) | lint exit 0 (0 errors, 74 warnings = baseline); typecheck exit 0; format:check exit 0; **vitest exit 0, 591 files, 6399 passed, 2 skipped** (was 6388: +11 cases); build exit 0 |
| Full backend verify (Tier 3) | orchestrator |
