# 680A gates (builder, 2026-12-01)

Node v20.11.1, `rm -rf .next` first. Frontend figures are of the final code (after the lint fix of the two page reads); the backend code did not change after its Tier 2.

| Gate | Baseline | 680A |
|---|---|---|
| Red first | — | backend 11 of 11 failed (404); frontend 18 of 237 in the six re-pinned files (`red-680A.txt`) |
| Backend Tier 1 | — | `PendingApprovalsFirmWideIntegrationTest` 12, `TrustWireContractTest` 1: green |
| Backend Tier 2 (trustaccounting/**, architecture/**, dashboard, wire scanners, MCP contract, importers: take-on, portal sync, statements, disbursements, demo seed, AI) | — | exit 0; 181 reports, **1777 `<testcase>`**, 0 failures, 0 errors, 29 skipped |
| Full backend verify | 8521 / 0 / 55 skipped (679A) | not run by the builder; see "Final gates" |
| `pnpm lint` | 0 errors, 74 warnings | exit 0; 0 errors, 74 warnings |
| `pnpm typecheck` | 0 | exit 0 |
| `pnpm format:check` | 0 | exit 0 |
| `pnpm test` (full) | 582 files; 6162 passed, 2 skipped | exit 0; **584 files; 6244 passed, 2 skipped** |
| `pnpm build` | 0 | exit 0; route `/org/[slug]/trust-accounting/approvals` |
| OBS (680.5) | — | run on 15269ba10 (`obs/README.md`): all checks PASS but 11 (F-1 MEDIUM: Amount cut beside Approve). F-1 fixed and measured again: PASS; F-2, F-3, F-4 LOW → `found.md` F-680A-8 … -10. Deferred items as listed there |
| Reviews | — | first round: both reviewers APPROVE @15269ba10, CodeRabbit no actionable findings. Fix round: the MEDIUM both named (orphaned per-account read) and OBS F-1; delta review: both APPROVE @2c20b04a1 (0 Critical / High / Medium) |
| Fix round, frontend (`rm -rf .next` first) | 584 files; 6244 passed, 2 skipped | lint 0 errors, typecheck 0, format:check 0, full vitest exit 0: **584 files; 6245 passed, 2 skipped**; build 0. Backend untouched |
| Fix round, red first | — | old table: 2 cases fail; old `fetchDashboardData`: 5 cases fail |
| E2E-LEGAL | — | not in this slice (M-6, next checkpoint 681A); `sidebar-navigation.spec.ts` edited, not run |

Wire JSON (ADR-365): regenerated on purpose; two records (`PendingApprovalAccount`, `PendingApprovalResponse`) and one enum (`TrustApprovalMode`) added, nothing else changed.

## Mutations
One product line broken at a time, the named tests run, the line restored (25 of 25 killed).

| Mutation | Result | Failing cases | First / all |
|---|---|---|---|
| firstApprovedBy without the DUAL check | killed | 1 | single, a first approval of mine left over |
| Approve enabled for the recorder | killed | 2 | single, recorded by me |
| recorder blocked in dual mode too | killed | 2 | dual, none given yet, recorded by me |
| Approve enabled on a closed account | killed | 2 | a closed account |
| refusal inline, not a toast | killed | 2 | a refusal is a toast with the server's text, and the list is read again (P-7) |
| toast without reading the list again | killed | 1 | a refusal is a toast with the server's text, and the list is read again (P-7) |
| default of refusals is toast | killed | 1 | without them a refusal stays under the buttons and nothing is refreshed |
| Actions column without the capability | killed | 3 | a member with VIEW_TRUST only sees the rows and no buttons (X1) |
| reference link without the account | killed | 1 | the reference opens the row's own account, filtered to what awaits approval |
| panel subtitle from the five rows | killed | 1 | shows five of seven rows, counts the accounts of them all, and links to the rest |
| panel counts accounts although not all rows were read | killed | 1 | 120 awaiting approval |
| panel hidden without an account in view | killed | 1 | with no account in view: only when something is pending |
| Transactions count from the rows on screen | killed | 4 | the Awaiting Approval filter counts the other accounts' and links to the firm's list |
| Transactions count below zero | killed | 1 | fewer than the account's own: no line |
| Transactions line on every filter | killed | 23 | opens on the default account, named |
| home count from pendingApprovalCount | killed | 4 | balanced: 'Balanced' badge, bank vs trust creditors, last reconciliation, pending approvals |
| home count read for everyone | killed | 2 | fee earner: own diary, tasks, redacted WIP, matter health, activity — no firm reads |
| page ignores VIEW_TRUST | killed | 1 | no VIEW_TRUST: not found, nothing read |
| page without the past-the-end redirect | killed | 1 | past the end: the last page |
| mode `>=` -> `>` | killed | 1 | approvalModeFollowsTheAccountsOwnRule |
| order ASC -> DESC | killed | 4 | aPaymentRaisedOnB_isListedWithB, approveAndRejectFromTheListedId, dualMode_theFirstApproverIsListed, orderIsDateThenCreated_pagedAndClamped_aClientSortIsIgnored |
| clamp removed | killed | 1 | orderIsDateThenCreated_pagedAndClamped_aClientSortIsIgnored |
| client sort honoured | killed | 1 | orderIsDateThenCreated_pagedAndClamped_aClientSortIsIgnored |
| VIEW_TRUST gate removed | killed | 1 | withoutViewTrust_is403_andAMemberReadsButMayNotAct |
| full account number | killed | 1 | aPaymentRaisedOnB_isListedWithB |

## Re-pinned, not weakened
`trust-position-widget` (the figure is now the firm's, the old one asserted absent) · `trust-dashboard` (fixture without `alerts`; nav 8) · `dashboard-active-clients` (`alerts` gone; the new action added) · `nav-items`, `app-sidebar`, `trust-tabs-settings`, `trust-coexistence` (Trust 8, 29 items) · `breadcrumbs` (one label) · `trust-wire-shapes` (two records, one enum) · `home-matrix`, `dashboard-actions`, `dashboard-home` (the count).

## Final gates (orchestrator, head 2c20b04a1, 2026-12-01)

| Gate | Result |
|---|---|
| BE-VERIFY (`bash scripts/verify.sh -q`, from an empty `target/`) | exit 0, 28 min: 974 reports, **8533 `<testcase>`, 0 failures, 0 errors, 55 skipped** (baseline 8521 + the 12 new) |
| An earlier full run on the same head | exit 0, not counted: `clean` was passed after `verify`, so Maven deleted the reports. Run again for that reason |
| FE-GATE (`rm -rf .next` first, node v20.11.1) | lint 0 errors / 74 warnings, typecheck 0, format:check 0, full vitest 584 files / 6245 passed / 2 skipped, build 0 |
| CI on the head | Backend, Frontend, qodana pass |
| OBS | `obs/README.md`: every check PASS (11 after the fix), deferred items listed there |
| CodeRabbit | one round @15269ba10, no actionable findings |
| E2E-LEGAL | not in this slice (M-6); 681A's checkpoint covers it, including the edited `sidebar-navigation.spec.ts` |
