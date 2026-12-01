# 681B gates (builder, 2026-12-02)

| Gate | 681B |
|---|---|
| Golden on unchanged code (681.7, P-13) | commit 32cd00945, first of the branch, only the test and its 11 snapshots; product code = main. `SingleAccountStatementGoldenTest`: exit 0, 33 tests (11 cases × 3 firms), 0 failures, **twice in a row**, before any other file was written. The update run before it failed on all 33, as it must ("snapshots written …") |
| Golden files untouched since | `git log --oneline origin/main.. -- backend/src/test/resources/golden '*SingleAccountStatementGoldenTest.java'`: 1 commit. Green after commit 3 and after commit 4 |
| Golden has teeth | four product changes on unchanged code, each restored: one space before `</td>` in `TiptapRenderer` → 15 of 33 red; one extra key in the CTS block → 3 red (`trust-context.json`); SoA opening balance bound to the closing → 12 red; one full stop in a CTS heading → 12 red |
| Red first | `red-681B.txt`: `MultiAccountStatementIntegrationTest` 14 of 19 red on main's product code; the pack tests 29 of 56. Green on main: withheld, isolation, the trust-data flag, and the two fallback cases (their output is the same on main; which account is read is asserted from commit 3, through `statementAccounts`, and in the builder's unit test) |
| Tier 1 | spotless:apply, compile, test-compile: exit 0 |
| Tier 2a (the slice's 23 classes) | exit 0, **364 `<testcase>`**, 0 failures, 0 errors, 0 skipped |
| Tier 2b, line 1 (trustaccounting/**, architecture/*, WireVocabularyContractTest, McpToolContractTest) | exit 0, **1243**, 0 failures, 0 errors, 29 skipped (all in `TrustInterestChargesFundGroupTest`, as on 681A) |
| Tier 2b, line 2 (statement, closure, disbursement, template, packs, seeder, provisioning, customerbackend, takeon) | exit 0, **1789**, 0 failures, 0 errors, 0 skipped |
| Tier 2b, line 3 (dashboard, collections, demo, mcp, ai/skill, accounting, customer, project, portal, audit) | exit 0, **1345**, 0 failures, 0 errors, 0 skipped |
| Head of the Tier 2 runs | pack commit before the rebase on f9ebf3b63 (docs only); the backend tree is byte-identical after it |
| Full backend verify | not run by the builder: orchestrator |
| E2E-LEGAL, FE-GATE | not required (M-6; no frontend file) |
| OBS, reviews | pending: orchestrator |
| HB-3 | `git diff origin/main --stat` on `TrustPostingService`, `TrustTransactionType`, `TrustLedgerQueryRepository`: empty |
| HB-8 | golden, above |
| HB-9 | `everyRowEqualsItsAccountsLedger_andTheTotalsAreTheRows` (7 documents) |
| HB-10 | `git diff origin/main -- backend/src/main \| grep getAccountNumber()`: no added line; HTML of both documents and of the v16 bodies without a full number |
| HB-11 | `anotherTenant_seesNothing` |

Structural check of the bodies (brief §7): `statement-of-account isEmpty branch == v16 body`, `client-trust-statement isEmpty branch == v16 body`.

Pack 17: new heads `statement-of-account` sha256:40ff6262…d4fb, `client-trust-statement` sha256:02baec5e…44ef; 7 + 3 older `to` re-pointed, two entries appended last; each v16 hash occurs once, as the new entry's `from`. Not changed, checked: `ConveyancingPackInstallTest` (16 project fields) and `OrgSettingsIntegrationTest` (compliance packs) (A-19).

Corrected in commit 4: two HTML cases of the red commit escaped the currency text twice (`&amp;nbsp;`) and would have stayed red; they were red on main for the missing heading and table before that. Test helper only.

Between commits 3 and 4 four HTML assertions are red by design (the bodies arrive with the pack): `MultiAccountStatementIntegrationTest` 3, `StatementBuilderClosedPrimaryAccountIntegrationTest` 1, plus the pack pins.

## Mutations
One product line broken at a time, the tests run (`SingleAccountStatementGoldenTest`, `MultiAccountStatementIntegrationTest`, `StatementOfAccountContextBuilderTest`, `TrustSnapshotReadsIntegrationTest`: 101; templates: the first two, 52), the line restored; `git status` clean afterwards. 20 of 20 killed.

| Mutation | Result | Failing tests | Among them |
|---|---|---|---|
| swap `asAt` / `activitySince` | killed | 36 | statementOfAccount_twoAccounts_…, historicalPeriod… |
| `included` → money held only | killed | 5 | accountEmptiedInThePeriod_…, closedAccountWithAHistory_… |
| fallback: `nullsFirst` removed | killed | 4 | periodBeforeTheFirstUse_noDates_oneAccount |
| fallback picks the first row (the primary) | killed | 2 | nothingHeldAndNoEntryInThePeriod_… |
| fallback tie on the smallest id | killed | 2 | …_theGreatestIdAsText |
| fallback tie on the UUID, not its text | killed | 2 | …_theGreatestIdAsText |
| label without the last four | killed | 12 | both HTML cases |
| `accountLabel` on single rows, CTS | killed | 3 | trustContext_keysAndValues (golden) |
| `accountLabel` on single rows, SoA | killed | 7 | trustContext_keysAndValues (golden) |
| several-accounts keys for one account | killed | 31 | golden, 21 of 33 |
| every account read is printed (not only the included) | killed | 9 | accountEmptiedBeforeThePeriod_… |
| invested `total_held` of the first section | killed | 5 | investedFromBothAccounts_… |
| interest entries in reverse account order | killed | 2 | investedFromBothAccounts_… |
| row `total_held` without invested money | killed | 9 | clientTrustStatement_html |
| CTS `activitySince` = today | killed | 3 | closedAccountWithAHistory_… |
| CTS block outside the snapshot | killed | 2 | …_bothAccountsAndOneTotal |
| SoA `withInvested` ignored | killed | 2 | computeSummary_severalAccounts_… |
| SoA body: `isEmpty` → `isNotEmpty` | killed | 16 | golden, statementOfAccount_html |
| CTS body: `isNotEmpty` → `isEmpty` | killed | 15 | golden, clientTrustStatement_html |
| SoA body: column key typo | killed | 1 | statementOfAccount_html |

Not observable: the balances read alone outside the snapshot (a posting between it and the first statement changes which accounts are listed, not a figure).

## Re-pinned, not weakened

| File | Re-pin |
|---|---|
| `StatementOfAccountContextBuilderTest` | the two repository mocks are one `ClientTrustBalancesService` mock; eleven `findDistinct…` stubs are `stubAccounts`. Three tie-break cases (primary preferred; first without a primary; primary never used) now print every used account, with sums and labels; the `never()` on the unused primary kept. Three "holding wins" cases keep their figures and `never()`, plus no new key. Withheld: no interaction with the ledger and the balances service. Four cases added |
| `StatementBuilderClosedPrimaryAccountIntegrationTest` | (b) and (d): the closed primary is printed too, with its payment and R0,00; closing 10 000 / 0, `trust_balance_held` 10 000 and the invested figures unchanged. (a), (c) and the fixture control untouched |
| `InvestmentStatementAccountSelectionIntegrationTest` | the candidates are `read(investor, today, EPOCH)`: exactly the funding account; Javadoc; the two document cases untouched |
| `TrustSnapshotReadsIntegrationTest` | the hook on the deleted method is gone; the account-choice race is now "both accounts and one total" (30 000, 1 000, 31 000 on either side of the return); `assertFired` kept |
| `VariableMetadataEndpointTest` | 5 → 6 loop sources, 6 → 7 and 4 → 5 fields, the new source and its fields; order of the rest unchanged |
| `TrustAccountLabelsTest` | addition only |
| `TemplatePackSeederReconcileTest`, `TemplatePackReconcileIntegrationTest` | 16 → 17, `V17_EDITED_KEYS` |
| `LegalZaTemplateReconcileIntegrationTest` | 16 → 17; cases (cc)–(ff) for v16 → v17; the v15 cases stay and land on the v17 heads; `@AfterEach`, snapshot helper and the v15 equal-version case renamed |
