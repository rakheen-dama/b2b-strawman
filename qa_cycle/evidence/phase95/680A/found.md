# 680A found, not fixed

| # | What | Where | Severity |
|---|---|---|---|
| F-680A-1 | A dual-mode account's **first** approval is accepted on a CLOSED account (only the matter is checked); no money moves, the final approval is refused. The screen disables Approve there (D-106). Non-scope: no change to approve/reject | `TrustPostingService.recordFirstApproval` | LOW, pre-existing |
| F-680A-2 | A VIEW_TRUST member sees the name of a matter they may not open (D-116; same on unidentified deposits and monthly lists) | `PendingApprovalResponse.matterName` | note |
| F-680A-3 | The notification "Trust … requires approval" names no account and is no link to the new page | trust notification producers | LOW |
| F-680A-4 | Docs to amend at close-out: §20.3.5 (JPQL page and batches, not the join), §20.4.3 (names beside `transaction`), §20.6.5 (two reads on Home), ADR-406:36 ("It joins": a page and batches), ADR-339 / nav count 29, Trust 8 | architecture docs | note, orchestrator |
| F-680A-5 | `TrustDashboardData.totalBalance` is read by nobody (the tiles use the trust position), so the cashbook read behind it is discarded too. The `pendingApprovals` half of this row is fixed in this PR (D-110) | `trust-accounting/actions.ts` `fetchDashboardData` | LOW, pre-existing |
| F-680A-6 | The `ApprovalBadge` on Transactions still says a refusal inline and shows the progress "1 of 2 approvals" on `approved_by` alone, also when the account is single now (the new table does not, D-102); it also still disables Approve ("Approved by you") for the former first approver after the account left dual mode, although the server would accept it | `trust-transactions-table.tsx` status cell, `transactions-data-table.tsx` | LOW, pre-existing |
| F-680A-7 | The panel counts accounts over 100 rows at most; above that the subtitle has no account count (D-107) | `PendingApprovalsPanel.tsx` | note |
| F-680A-8 | OBS F-2: after Approve or Reject the row leaves and focus falls to BODY; Escape from the reject dialog too (no DialogTrigger in `ApprovalBadge`, the same on Transactions). Only the list that empties under the keyboard is new | `approval-badge.tsx` | LOW, mostly pre-existing |
| F-680A-9 | OBS F-3: a refused Reject says so in its dialog, but after Cancel the row stays listed until the next refresh (a refused Approve does refresh); as designed in A-14 | `approval-badge.tsx` | LOW |
| F-680A-10 | OBS F-4: `POST /api/trust-accounts/{id}/investments` with an `interestRate` above the check constraint (7 for 0.07) answers 500 (`chk_trust_invest_rate`), not 400; the screen divides by 100 | investments API | LOW, pre-existing |
| F-680A-11 | Review: a huge `?page=` (the offset page × size overflows) shows the load-failure card instead of the last page | `approvals/page.tsx`, `GET /api/trust-pending-approvals` | LOW |
| F-680A-12 | Review: the row buttons have bare names ("Approve", "Reject"), as on Transactions: a screen reader's button list does not say which row | `approval-badge.tsx` | LOW, as Transactions |

Brief against the code: the brief lists four nav tests to re-pin; there is a fifth, `__tests__/trust-coexistence.test.tsx:134` (7 → 8). The id as the last sort key cannot be forced through the services (no two rows share `created_at`), so the test proves date, then order raised. The REPEATABLE_READ isolation itself is not observable in a test of this kind. The optional `TrustApprovalModeTest` is not added: `approvalModeFollowsTheAccountsOwnRule` holds the threshold table with the approval's own behaviour.
