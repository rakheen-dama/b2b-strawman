# 681A gates (builder, 2026-12-01)

Node v20.11.1, `rm -rf .next` first. Frontend figures are of the final code. After Tier 2 only `ClientTrustBalancesIntegrationTest` changed (one case and one assertion added); the six classes of the slice were run again.

| Gate | Baseline (680A) | 681A |
|---|---|---|
| Red first | — | backend 25 of 30 failed; frontend 92 of 354 in 13 of the 19 files, plus one file that cannot load (`red-681A.txt`) |
| Backend Tier 1 and the slice's classes | — | 6 classes, 39 `<testcase>`, 0 failures (`ClientTrustBalancesIntegrationTest` 15, `MatterTrustBalanceAccountsIntegrationTest` 7) |
| Backend Tier 2 (brief §16: trustaccounting/**, architecture/**, project/**, mcp/**, dashboard/**, takeon/**, statement/**, closure/**, collections/**, integration/ai/skill/**, integration/accounting/**, customerbackend/**, demo/**, template/**, customer/**) | — | exit 0; 400 classes, **3471 `<testcase>`**, 0 failures, 0 errors, 29 skipped |
| Full backend verify | 8533 / 0 / 55 skipped | not run by the builder: orchestrator |
| `pnpm lint` | 0 errors, 74 warnings | exit 0; 0 errors, 74 warnings |
| `pnpm typecheck` | 0 | exit 0 |
| `pnpm format:check` | 0 | exit 0 |
| `pnpm test` (full) | 584 files; 6245 passed, 2 skipped | exit 0; **588 files; 6329 passed, 2 skipped** |
| `pnpm build` | 0 | exit 0 |
| OBS (681.6) | — | run on 28faffa00 (`obs/README.md`): 489 check lines, 450 PASS, 39 FAIL (28 are LOWs that are on main too, 11 observer mistakes redone). No HIGH, no MEDIUM; seven LOW. F-2 and F-6 fixed in the fix round; F-1, F-3, F-4, F-5, F-7 → `found.md`. DEFERRED: the hero tile's "Couldn't load" and a `Closed` badge with money. The fix round is not observed on a stack again: F-2 measured (below), F-6 by vitest on real SWR |
| Reviews | — | both full reviewers APPROVE @28faffa00 (Low only); CodeRabbit: 1 actionable (the date), 1 nitpick, both fixed in the fix round. Review of the fix round: pending, orchestrator |
| Fix round, frontend (`rm -rf .next` first) | 588 files; 6329 passed, 2 skipped | lint 0 errors (74 warnings), typecheck 0, format:check 0, full vitest exit 0: **589 files; 6334 passed, 2 skipped**; build 0 |
| Fix round, backend (tests only, product code untouched) | — | spotless:apply, compile; trustaccounting/ledger/**, architecture/**, `WireVocabularyContractTest`: exit 0, 24 classes, 126 `<testcase>`, 0 failures, 0 skipped (`ClientTrustBalancesIntegrationTest` 15, `MatterTrustBalanceAccountsIntegrationTest` 8). No full verify here |
| Fix round, red first | — | on 28faffa00: the date west of UTC (shows 2026/11/26) and the client tab's retry (read once, not twice) fail; the three cases that keep the states as they were are green there |
| Fix round, F-2 measured | — | the trigger's merged classes on the built CSS, Chromium, 390 and 1440: a label of 70 unbroken characters and ••••8888: before, the last four outside the trigger; after, inside it (110 px and 50 px high). A short label keeps 32 px. Light only |
| E2E-LEGAL, `test:e2e:navigation` (A-29) | 105 · 40 + 4 · 16 · 34 | pending: orchestrator. No e2e file edited |

Wire JSON (ADR-365): regenerated on purpose; four records added (`AccountBalance`, `ClientTrustBalances`, `MatterAccountBalance`, `MatterTrustBalanceResponse`, the last one not pinned before), no enum, nothing existing changed.

## Mutations
One product line broken at a time, the named tests run, the line restored; `git diff` on the product code empty afterwards. Backend 39 of 42 killed, frontend 54 of 55 (with the fix round's one and five); the survivors are equivalent or not observable, as said in their row. Four first survived and got a test: "invested activity not counted", "inclusion: invested dropped", "largest of zero counts", "dialogs key without the client".

### Backend
| Mutation | Result | Failing cases | First / all |
|---|---|---|---|
| general: posted_at predicate dropped | killed | 1 | unpostedRowsCountNowhere |
| invested: posted_at predicate dropped | survived | 0 | equivalent: no unposted CLIENT_INVESTMENT row can exist (its types post when written, with their pair, or at take-on sign-off) |
| invested on the investment account | killed | 5 | approvedSection86_4Placement_andItsWithdrawal_everyClientReadSurfaceAnswers_andReconciles, asAtBoundsBothBalances, moneyOnTwoAccounts_oneRowEach_andTheTotal, rowsEqualTheLedgerCards |
| invested: investment-account predicate dropped | survived | 0 | equivalent (as the brief expects): the legs on the funding account are CLIENT rows; kept for parity with CLIENT_LEDGER_ROWS |
| asAt ignored: general balance | killed | 2 | activitySince_keepsMoneyAndRecentEntries_dropsOldEmptyAccounts, asAtBoundsBothBalances |
| asAt ignored: general last date | killed | 1 | asAtBoundsBothBalances |
| asAt ignored: general activity | killed | 1 | asAtBoundsBothBalances |
| asAt ignored: invested balance | killed | 2 | asAtBoundsBothBalances, theLastTransaction_isTheLaterOfTheTwoLedgers |
| asAt ignored: invested last date | killed | 2 | asAtBoundsBothBalances, theLastTransaction_isTheLaterOfTheTwoLedgers |
| asAt ignored: invested activity | killed | 1 | asAtBoundsBothBalances |
| activitySince ignored | killed | 1 | activitySince_keepsMoneyAndRecentEntries_dropsOldEmptyAccounts |
| activitySince exclusive | killed | 1 | activitySince_keepsMoneyAndRecentEntries_dropsOldEmptyAccounts |
| general last date only | killed | 2 | rowsEqualTheLedgerCards, theLastTransaction_isTheLaterOfTheTwoLedgers |
| order without primary | killed | 4 | aClosedAccount_isListedAsClosed, asAtBoundsBothBalances, moneyOnTwoAccounts_oneRowEach_andTheTotal, rowsAreOrderedByPrimaryThenOpenedDate |
| order without opened date | killed | 1 | rowsAreOrderedByPrimaryThenOpenedDate (run again in the fix round. Corrected: this row credited `accountsOpenedTheSameDay_…`, which cannot kill it, all its accounts are opened on one day; the case of that round had two non-primary accounts, so the random ids could agree with the dates. Now six, opened in the reverse of the order made) |
| inclusion: activity dropped | killed | 3 | aClosedAccount_isListedAsClosed, activitySince_keepsMoneyAndRecentEntries_dropsOldEmptyAccounts, unpostedRowsCountNowhere |
| inclusion: general dropped | killed | 1 | activitySince_keepsMoneyAndRecentEntries_dropsOldEmptyAccounts |
| inclusion filter removed | killed | 2 | activitySince_keepsMoneyAndRecentEntries_dropsOldEmptyAccounts, asAtBoundsBothBalances |
| asAt defaults to today | killed | 1 | rowsEqualTheLedgerCards |
| total is general only | killed | 4 | approvedSection86_4Placement_andItsWithdrawal_everyClientReadSurfaceAnswers_andReconciles, asAtBoundsBothBalances, moneyOnTwoAccounts_oneRowEach_andTheTotal, rowsEqualTheLedgerCards |
| row total is general only | killed | 4 | asAtBoundsBothBalances, moneyOnTwoAccounts_oneRowEach_andTheTotal, rowsEqualTheLedgerCards, theLastTransaction_isTheLaterOfTheTwoLedgers |
| accountsHolding counts every row | killed | 2 | activitySince_keepsMoneyAndRecentEntries_dropsOldEmptyAccounts, unpostedRowsCountNowhere |
| full number, client rows | killed | 1 | moneyOnTwoAccounts_oneRowEach_andTheTotal |
| module guard removed | killed | 1 | moduleOff_is403 |
| client check removed | killed | 2 | anotherFirmsClient_is404, gates |
| accounts read one by one | killed | 1 | theAccountsAreReadInOneBatch |
| VIEW_TRUST removed | killed | 1 | gates |
| matter: invested on the investment account | killed | 2 | approvedSection86_4Placement_andItsWithdrawal_everyClientReadSurfaceAnswers_andReconciles, placementAndWithdrawal_moveMoneyWithinTheFundingAccountsRow |
| matter: HAVING removed | killed | 1 | theBalanceIsTheClosureGates |
| matter: HAVING without invested | killed | 1 | placementAndWithdrawal_moveMoneyWithinTheFundingAccountsRow |
| matter: every matter of the client | killed | 3 | matterWithoutTransactions_isZero, moneyWithoutAMatter_isOnNoMatter, owner_getsOnlyThatMattersBalance |
| matter: posted_at predicate dropped | survived | 0 | equivalent on the figures: an unposted row has no ledger effect, and HAVING drops its group; kept for parity with matterBalance |
| matter: module off returns rows | killed | 1 | trustModuleTurnedOffAfterDeposits_still200WithZero |
| matter: no name order | killed | 1 | twoClientsOnTwoAccounts_oneRowPerAccountAndClient |
| matter: primary not first | killed | 2 | theBalanceIsTheClosureGates, twoClientsOnTwoAccounts_oneRowPerAccountAndClient |
| matter: order without opened date | killed | 1 | accountsAreOrderedByOpenedDate (new in the fix round, six accounts) |
| matter: UUID order, not SQL order | killed | 1 | accountsOpenedTheSameDay_areInTheClientReadsOrder |
| matter: full number | killed | 2 | owner_getsOnlyThatMattersBalance, twoClientsOnTwoAccounts_oneRowPerAccountAndClient |
| matter: row total is general only | killed | 1 | placementAndWithdrawal_moveMoneyWithinTheFundingAccountsRow |
| matter: visibility check removed | killed | 3 | nonMember_gets404ProblemDetail, onlyThoseWhoMaySeeTheMatter, unknownMatter_gets404ProblemDetail |
| invested activity not counted | killed | 1 | read_isUnfiltered_andCountsTheEntriesOfBothLedgers |
| inclusion: invested dropped | killed | 1 | rowsEqualTheLedgerCards |

### Frontend
| Mutation | Result | Failing cases | First / all |
|---|---|---|---|
| default is always isDefault | killed | 9 | a default that moves closes an open dialog (D-83); one that stays keeps it, a tie below the largest, another client drops the account chosen for the one before |
| a tie picks the first | killed | 3 | a tie without the default, a tie: the default, the order offered does not decide |
| default is the last offered | killed | 12 | a chosen account that closes gives way to the default, closing its dialog, a tie with the default, a tie without the default |
| investment account offered | killed | 2 | one open banking account is used without asking, the open banking accounts, by label: no investment account, no closed one |
| closed account offered | killed | 4 | a chosen account that closes gives way to the default, closing its dialog, one open banking account is used without asking, only on an account that takes no postings: the default |
| account chooser with one account | killed | 1 | one open banking account is used without asking |
| client chooser with one client | killed | 2 | one client: no client chooser, and the rows do not repeat the client, the headline is everything held, with a row per account |
| dialogs key without the account | killed | 3 | a chosen account that closes gives way to the default, closing its dialog, a default that moves closes an open dialog (D-83); one that stays keeps it, another account after a revalidation closes an open dialog |
| lockedThrough of the first account | killed | 1 | passes the chosen account's lockedThrough (not the default's) to all three dialogs |
| MANAGE_TRUST not asked | killed | 1 | without MANAGE_TRUST: the figures, no chooser and no buttons (A-10) |
| actions on a locked matter | killed | 6 | ARCHIVED: no quick actions, the note says to restore it, ARCHIVED: the rows and the note, no chooser, no buttons (HB-13), ARCHIVED: with two open accounts no account is asked for either (681A) |
| matter default from every client | killed | 2 | another client drops the account chosen for the one before, the client chosen is the dialog's, and its own accounts decide the default |
| matter default from the client balances | killed | 1 | on a matter: the one holding most for the matter, not for the client |
| another client keeps the account | killed | 1 | another client drops the account chosen for the one before |
| only the first client line | killed | 3 | a line per client: everything held for that client, across all matters, one client's read is absent: only its line is missing, one client's read is error: only its line is missing |
| a not-ok read is not an error | killed | 2 | the read answers absent: unable to load, no actions, the read answers error: unable to load, no actions |
| a thrown read is not an error | killed | 3 | client mode still reports a failed balances fetch, renders error state, the read throws: unable to load, no actions |
| matter waits for the lines | killed | 1 | does not wait for the clients' lines |
| client mode does not wait | killed | 1 | waits for the balances before it shows a figure |
| client figure is general only | killed | 1 | the headline is everything held, with a row per account |
| breakdown with several rows | killed | 1 | two accounts: no account's totals are shown, and no card is read |
| no breakdown | killed | 4 | client mode (no matter) keeps the client card with its breakdown, deposit -> approval -> client balance update flow via TrustBalanceCard, one account: its ledger card's totals stay (G89-F13) |
| last transaction: the first row | killed | 1 | Last transaction is the latest of the rows |
| empty claim although accounts failed | killed | 1 | the accounts read fails with nothing held: no claim that the firm has no account |
| empty claim although rows exist | killed | 2 | every account closed: the rows stay, nothing is offered, with no accounts list there is no account to name, so nothing is offered |
| balances key without VIEW_TRUST | killed | 2 | client mode: says trust details are not available and calls no trust endpoint, matter mode: same, and the matter balance is not fetched either |
| balances not read again after a posting | killed | 4 | Fee Transfer, Record Deposit, Record Payment |
| ledger not read again after a posting | killed | 1 | a client's one ledger card is read again too |
| client named only by the clients | killed | 1 | a former client's money is named on a matter with one client too |
| closed badge missing | killed | 2 | a closed account's row says Closed and still counts, every account closed: the rows stay, nothing is offered |
| ledger link on an investment account | killed | 1 | money on an investment account itself is listed, without a ledger link (A-8) |
| whole account to the dialogs | survived | 0 | not observable: the dialogs render three fields, and the accounts list is already in the browser (XC-2, A-27); kept by D-48 |
| invested line always | killed | 2 | a closed account's row says Closed and still counts, the headline is everything held, with a row per account |
| invested line never | killed | 2 | lists account × client with names; the rows sum to the headline, the headline is everything held, with a row per account |
| ledger link without the account | killed | 2 | View ledger opens the client's ledger on that row's account, a row's ledger link is that client's, on that account |
| link name without the account | killed | 4 | View ledger opens the client's ledger on that row's account, a row's ledger link is that client's, on that account, an account whose number is too short to mask is named alone |
| matter rows keyed by account only | killed | 4 | a former client's money is named on a matter with one client too, lists account × client with names; the rows sum to the headline, money of a client no longer on the matter is listed by name and not offered |
| help text not described | killed | 1 | is labelled, and says what it is for |
| tile rows include zero accounts | killed | 3 | accounts holding nothing are neither counted nor listed; a closed one holding is, one of several holding: that one's label, rows but nothing held: R 0,00 without a hint |
| tile counts every row | killed | 1 | accounts holding nothing are neither counted nor listed; a closed one holding is |
| tile value is general only | killed | 1 | two accounts: the total with invested money, how many, and each one's amount |
| tile row amount is general only | killed | 1 | two accounts: the total with invested money, how many, and each one's amount |
| no rows is a zero without asking for accounts | killed | 3 | never any money and no open trust account → omitted, never any money and the accounts cannot be read → state error, never any money, the firm has an account: R 0,00 without a hint |
| tile read without VIEW_TRUST | killed | 1 | VIEW_TRUST absent → omitted without a request |
| absent is a zero | killed | 1 | refused or unknown client (403/404) → omitted |
| a batch fails as a whole | killed | 1 | several clients in one call, each settled on its own |
| a fallback returns to the card | killed | 88 | ACTIVE: the quick actions show and there is no note, ARCHIVED: no quick actions, the note says to restore it, ARCHIVED: the rows and the note, no chooser, no buttons (HB-13) |
| an allow-list entry comes back | killed | 1 | every allow-list entry still matches |
| default: largest of zero counts | killed | 1 | nil is not the largest of overdrawn ones |
| dialogs key without the client | killed | 1 | the client chosen is the dialog's on the same account too |
| fix round: last transaction in the browser's zone | killed | 1 | Last transaction is the stored date west of UTC too |
| fix round: a withheld read is thrown too | killed | 1 | client tab: a withheld read is an answer, not read again |
| fix round: thrown on a matter too | killed | 1 | matter tab: one client's failed read keeps the other's line |
| fix round: the figure before the failure stays | killed | 1 | client tab: a failure after a figure shows no figure and no badge |
| fix round: loading shown while it is read again | killed | 1 | client tab: is read again without a focus; until then it says so |

## Re-pinned, not weakened
Why each changed; no assertion about a figure, a note, a gate or a name was dropped.

| File | Re-pin |
|---|---|
| `trust-balance-card-view-trust` | prop `clients`; with VIEW_TRUST the balances key is requested too; every key is still null without it |
| `trust-balance-card-matter-mode` | fixtures on the new read and `accounts`; the client line reads the client's `totalHeld` (R 3 751,34 kept); the failed read is the balances read; + no ledger card read on a matter, and which one in client mode |
| `trust-balance-card-closed-matter` | prop, `isDefault` on the fixture account; + CLOSED / ARCHIVED with two open accounts ask nothing |
| `trust-balance-card-locked-month` | `trustAccountId` is gone: case 2 picks the account in the chooser for each of the three dialogs; case 1 default through `isDefault`; case 3 unchanged in meaning |
| `dialog-account-line` | mocks and the card part only (prop, balances instead of the ledger, the default moves through `isDefault`); the ten-dialogs part is byte-identical |
| `trust-tabs-settings`, `trust-coexistence`, `stub-pages` | prop and fixtures; the error state is a failed balances read; breakdown and "Last transaction" assertions kept |
| `app/clients/hero-tiles` | the tile is the total across accounts: "no primary: the first account" and "ledger 404 is R 0,00" are gone with the rule they pinned (A-20: 404 omits the tile) |
| `client-header-card` | hint text; + a tile with account lines |
| `app/matters/hero-tiles`, `kpi-dashboard` | `accounts: []` in fixtures (typecheck) |
| `no-primary-fallback` | allow-list empty; wider chain with two new detected samples; every old sample kept |
| `trust-wire-shapes` | four records |
| `client-ledgers-actions` | the two new actions |
| backend `MatterTrustBalanceEndpointTest`, `InvestmentClientLedgerReadSurfacesIntegrationTest`, `TrustWireContractTest` | additions only |

## Final gates (orchestrator, head 46ede5a41, 2026-12-01)

Replaces every "pending: orchestrator" above.

| Gate | Result |
|---|---|
| BE-VERIFY (`./mvnw clean`, then `bash scripts/verify.sh -q`) | exit 0: 976 reports, **8556 `<testcase>`, 0 failures, 0 errors, 55 skipped** (680A 8533 + 15 + 8) |
| FE-GATE (`rm -rf .next` first, node v20.11.1) | lint 0 errors / 74 warnings, typecheck 0, format:check 0, full vitest 589 files / 6334 passed / 2 skipped, build 0 |
| E2E-LEGAL checkpoint (covers 680A), each suite on its own fresh stack from the branch, one run each, no retry | legal-lifecycle **105**, legal-depth-ii **40 + 4 skipped**, exit-month **16** and portal **34** (production portal on :3002), `test:e2e:navigation` **17** (29 sidebar items). All exit 0, at baseline |
| OBS of the fix round | `obs/README.md`, "Fix round, observed on 46ede5a41": long-name chooser and recovery of the client tab PASS |
| Reviews | delta: both APPROVE @46ede5a41 (0 Critical / High / Medium; 7 Low → `found.md` F-681A-21 … -23, texts corrected here) |
| CodeRabbit | one round @28faffa00: 1 actionable, 1 nitpick, both fixed |
| CI on the head | Frontend, qodana, Backend pass. Backend's first run ended before any check (the runner could not download Maven: `wget: Failed to fetch … apache-maven-3.9.12-bin.zip`); re-run |
