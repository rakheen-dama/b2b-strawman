package io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.dto;

import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountStatus;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustAccountType;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.TrustApprovalMode;
import io.b2mash.b2b.b2bstrawman.verticals.legal.trustaccounting.transaction.TrustTransactionService.TrustTransactionResponse;
import java.util.UUID;

/**
 * One transaction awaiting approval, with the account it is on (Phase 95 680A, §20.3.5, ADR-406).
 * {@code approvalMode} is the account's own rule for this amount, the one approving it applies
 * ({@code TrustAccount#approvalModeFor}); {@code firstApprovedBy} the member who gave a first
 * approval, null before it. Names are null when the row names no client or matter.
 */
public record PendingApprovalResponse(
    TrustTransactionResponse transaction,
    PendingApprovalAccount account,
    String clientName,
    String matterName,
    String recordedByName,
    TrustApprovalMode approvalMode,
    UUID firstApprovedBy,
    String firstApprovedByName) {

  /** The account a pending transaction is on; never the full account number (HB-10). */
  public record PendingApprovalAccount(
      UUID id,
      String accountName,
      String accountNumberLast4,
      TrustAccountType accountType,
      TrustAccountStatus status,
      boolean isPrimary) {}
}
