"use server";

import { api } from "@/lib/api";
import { idempotent, unknownOutcome } from "@/lib/idempotency";
import { matterPath } from "@/lib/api/matters";
import { settle } from "@/lib/settle";
import { primaryRefusalTitle } from "@/lib/trust/primary-refusal";
import type { WidgetResult } from "@/lib/dashboard-home";
import type { TrustBalanceTrendResponse, TrustPositionResponse } from "@/lib/dashboard-types";
import type {
  CreateTrustAccountRequest,
  FirmIntegrityReport,
  MatterTrustBalance,
  TrustAccount,
  TrustTransaction,
  TrustTransactionTypeInfo,
  CashbookBalance,
  TrustDashboardData,
  PendingApproval,
} from "@/lib/types";

// ── Response types ─────────────────────────────────────────────────

interface PaginatedResponse<T> {
  content: T[];
  page: {
    totalElements: number;
    totalPages: number;
    size: number;
    number: number;
  };
}

// ── Trust Account actions ──────────────────────────────────────────

/** The firm's open trust accounts; `includeClosed` adds the closed ones after them (678A). */
export async function fetchTrustAccounts(
  options: { includeClosed?: boolean } = {}
): Promise<TrustAccount[]> {
  return api.get<TrustAccount[]>(
    options.includeClosed ? "/api/trust-accounts?includeClosed=true" : "/api/trust-accounts"
  );
}

/**
 * Matter Overview "Trust balance" tile (Phase 89 §14.3.18, G88-M13): the sum of the matter's
 * RECORDED/APPROVED trust transactions. 403 (no VIEW_TRUST) and 404 (matter not visible) settle to
 * "absent" — the tile drops out; 401 → branded re-login; anything else → "error".
 */
export async function fetchMatterTrustBalance(
  matterId: string
): Promise<WidgetResult<MatterTrustBalance>> {
  return settle(true, "matter trust balance", () =>
    api.get<MatterTrustBalance>(matterPath(matterId, "trust-balance"))
  );
}

export type CreateTrustAccountResult =
  | { success: true; account: TrustAccount }
  | { success: false; error: string; title?: string; outcomeUnknown?: boolean };

export async function createTrustAccount(
  input: CreateTrustAccountRequest,
  idempotencyKey: string
): Promise<CreateTrustAccountResult> {
  try {
    const account = await api.post<TrustAccount>(
      "/api/trust-accounts",
      input,
      idempotent(idempotencyKey)
    );
    return { success: true, account };
  } catch (err) {
    const message = err instanceof Error ? err.message : "Failed to create trust account";
    return {
      success: false,
      ...unknownOutcome(err),
      error: message,
      ...primaryRefusalTitle(err),
    };
  }
}

// ── Transaction actions ────────────────────────────────────────────

export async function fetchRecentTransactions(accountId: string): Promise<TrustTransaction[]> {
  const result = await api.get<PaginatedResponse<TrustTransaction>>(
    `/api/trust-accounts/${accountId}/transactions?size=10&sort=transactionDate,desc`
  );
  return result.content;
}

/**
 * The trust transaction type registry as data (§16.4.1, a bare array) — every type filter and
 * reversal rule reads from it; no screen hard-codes a type list (Phase 92 646E).
 */
export async function fetchTrustTransactionTypes(): Promise<TrustTransactionTypeInfo[]> {
  return api.get<TrustTransactionTypeInfo[]>("/api/trust-transaction-types");
}

/** What awaits approval on one account. */
export async function fetchPendingApprovals(accountId: string): Promise<TrustTransaction[]> {
  return api.get<TrustTransaction[]>(`/api/trust-accounts/${accountId}/pending-approvals`);
}

export type PendingApprovalPage = PaginatedResponse<PendingApproval>;

/**
 * What awaits approval on any trust account, oldest first (680A, ADR-406). 403/404 → absent;
 * 401 → re-login; anything else → error. A read, not a mutation.
 */
export async function fetchFirmPendingApprovals({
  page = 0,
  size = 20,
}: { page?: number; size?: number } = {}): Promise<WidgetResult<PendingApprovalPage>> {
  return settle(true, "trust pending approvals", () =>
    api.get<PendingApprovalPage>(`/api/trust-pending-approvals?page=${page}&size=${size}`)
  );
}

// ── Balance actions ────────────────────────────────────────────────

export async function fetchCashbookBalance(accountId: string): Promise<CashbookBalance> {
  return api.get<CashbookBalance>(`/api/trust-accounts/${accountId}/cashbook-balance`);
}

// ── Dashboard aggregation ──────────────────────────────────────────

/** The firm-wide Active Clients figure (D-133) — `GET /api/trust-active-clients`. */
interface ActiveClientsResponse {
  activeClients: number;
}

export async function fetchDashboardData(accountId: string): Promise<TrustDashboardData> {
  const [cashbook, active, pendingApprovals, recentTransactions] = await Promise.all([
    fetchCashbookBalance(accountId),
    // "Active" = distinct clients holding money in trust on any of the firm's trust accounts: on
    // each account a general balance or s86(4) money placed from it (the client-ledgers list's
    // "Non-zero balances only", D-126/D-131), each client once (D-133). Firm-wide, like the
    // Cashbook tile; the other figures here are the account's.
    api.get<ActiveClientsResponse>("/api/trust-active-clients"),
    fetchPendingApprovals(accountId),
    fetchRecentTransactions(accountId),
  ]);

  return {
    totalBalance: cashbook.balance,
    activeClients: active.activeClients,
    pendingApprovals: pendingApprovals.length,
    recentTransactions,
  };
}

/**
 * Trust position for the dashboard's StatCards (Phase 90 643A, §15.3.6) — the same read as Home's
 * trust widget, so the Reconciliation tile shows the latest reconciliation. 403/404 → absent;
 * 401 → re-login; anything else → error. A read, not a mutation.
 */
export async function fetchTrustPosition(
  accountId: string
): Promise<WidgetResult<TrustPositionResponse>> {
  return settle(true, "trust position", () =>
    api.get<TrustPositionResponse>(
      `/api/dashboard/trust-position?accountId=${encodeURIComponent(accountId)}`
    )
  );
}

/** Month-end balances for the trust balance trend chart (ADR-372). A read, not a mutation. */
export async function fetchTrustBalanceTrend(
  accountId: string,
  months = 12
): Promise<WidgetResult<TrustBalanceTrendResponse>> {
  return settle(true, "trust balance trend", () =>
    api.get<TrustBalanceTrendResponse>(
      `/api/dashboard/trust-balance-trend?accountId=${encodeURIComponent(accountId)}&months=${months}`
    )
  );
}

/**
 * The firm-wide trust integrity check (Phase 92 649C, §16.3.9): every trust account's equation and
 * flags as at `asAt` (default today, server-side). 403/404 → absent; 401 → re-login; anything
 * else → error. A read, not a mutation.
 */
export async function fetchTrustIntegrity(
  asAt?: string
): Promise<WidgetResult<FirmIntegrityReport>> {
  const query = asAt ? `?asAt=${encodeURIComponent(asAt)}` : "";
  return settle(true, "trust integrity", () =>
    api.get<FirmIntegrityReport>(`/api/trust-integrity${query}`)
  );
}
