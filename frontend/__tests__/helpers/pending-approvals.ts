import type { PendingApproval, TrustTransaction } from "@/lib/types/trust";
import type { TrustAccount } from "@/lib/types/trust";
import { B } from "./trust-accounts";

/** What `PendingApprovalAccount` carries of an account (never its number). */
function accountOf(account: TrustAccount): PendingApproval["account"] {
  const { id, accountName, accountNumberLast4, accountType, status, isPrimary } = account;
  return {
    id,
    accountName,
    accountNumberLast4: accountNumberLast4 ?? null,
    accountType,
    status,
    isPrimary,
  };
}

interface PendingOverrides extends Partial<Omit<PendingApproval, "transaction" | "account">> {
  transaction?: Partial<TrustTransaction>;
  account?: TrustAccount;
}

/** One row of `GET /api/trust-pending-approvals` (680A): a payment on B, one approval. */
export function pendingApproval(id: string, overrides: PendingOverrides = {}): PendingApproval {
  const { transaction, account = B, ...rest } = overrides;
  return {
    transaction: {
      id,
      trustAccountId: account.id,
      transactionType: "PAYMENT",
      typeLabel: "Payment",
      direction: "OUT",
      ledger: "CLIENT",
      amount: 18500,
      clientId: "client-1",
      matterId: "matter-1",
      creditorAccountId: null,
      investmentId: null,
      counterpartyClientId: null,
      invoiceId: null,
      reference: id.toUpperCase(),
      description: "Transfer duty",
      transactionDate: "2026-11-27",
      status: "AWAITING_APPROVAL",
      postedAt: null,
      approvedBy: null,
      approvedAt: null,
      secondApprovedBy: null,
      secondApprovedAt: null,
      rejectedBy: null,
      rejectedAt: null,
      rejectionReason: null,
      reversalOf: null,
      reversedById: null,
      reversalPending: false,
      bankStatementLineId: null,
      recordedBy: "member-bob",
      createdAt: "2026-11-27T09:00:00Z",
      runningBalance: null,
      ...transaction,
    } as TrustTransaction,
    account: accountOf(account),
    clientName: "Dlamini Holdings",
    matterName: "Erf 1182 Sandton transfer",
    recordedByName: "Bob Pillay",
    approvalMode: "SINGLE",
    firstApprovedBy: null,
    firstApprovedByName: null,
    ...rest,
  };
}

/** A page of them, as the API sends it. */
export function pendingPage(
  content: PendingApproval[],
  page: Partial<{ number: number; size: number; totalElements: number; totalPages: number }> = {}
) {
  const size = page.size ?? 20;
  const totalElements = page.totalElements ?? content.length;
  return {
    content,
    page: {
      number: 0,
      size,
      totalElements,
      totalPages: Math.ceil(totalElements / size),
      ...page,
    },
  };
}
