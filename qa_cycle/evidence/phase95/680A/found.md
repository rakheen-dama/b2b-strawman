# 680A found, not fixed

| # | What | Where | Severity |
|---|---|---|---|
| F-680A-1 | A dual-mode account's **first** approval is accepted on a CLOSED account (only the matter is checked); no money moves, the final approval is refused. The screen disables Approve there (D-106). Non-scope: no change to approve/reject | `TrustPostingService.recordFirstApproval` | LOW, pre-existing |
| F-680A-2 | A VIEW_TRUST member sees the name of a matter they may not open (D-116; same on unidentified deposits and monthly lists) | `PendingApprovalResponse.matterName` | note |
| F-680A-3 | The notification "Trust … requires approval" names no account and is no link to the new page | trust notification producers | LOW |
| F-680A-4 | Docs to amend at close-out: §20.3.5 (JPQL page and batches, not the join), §20.4.3 (names beside `transaction`), §20.6.5 (two reads on Home), ADR-339 / nav count 29, Trust 8 | architecture docs | note, orchestrator |
| F-680A-5 | `TrustDashboardData.pendingApprovals` and `totalBalance` are read by nobody (the tiles use the trust position); the per-account read behind the first stays (X4, pinned by a test) | `trust-accounting/actions.ts` `fetchDashboardData` | LOW, pre-existing |
| F-680A-6 | The `ApprovalBadge` on Transactions still says a refusal inline and shows the progress "1 of 2 approvals" on `approved_by` alone, also when the account is single now (the new table does not, D-102) | `trust-transactions-table.tsx` status cell, `transactions-data-table.tsx` | LOW, pre-existing |
| F-680A-7 | The panel counts accounts over 100 rows at most; above that the subtitle has no account count (D-107) | `PendingApprovalsPanel.tsx` | note |

Brief against the code: the brief lists four nav tests to re-pin; there is a fifth, `__tests__/trust-coexistence.test.tsx:134` (7 → 8). The id as the last sort key cannot be forced through the services (no two rows share `created_at`), so the test proves date, then order raised. The REPEATABLE_READ isolation itself is not observable in a test of this kind. The optional `TrustApprovalModeTest` is not added: `approvalModeFollowsTheAccountsOwnRule` holds the threshold table with the approval's own behaviour.
