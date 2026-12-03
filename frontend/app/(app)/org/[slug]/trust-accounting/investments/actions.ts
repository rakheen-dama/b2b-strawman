"use server";

import { api } from "@/lib/api";
import { idempotent, unknownOutcome } from "@/lib/idempotency";
import type {
  BankStatementLineResponse,
  BankStatementResponse,
  InvestmentBasis,
  InvestmentInterest,
  PlaceInvestmentRequest,
  RecordInvestmentInterestRequest,
  TrustInvestment,
  TrustReconciliationResponse,
} from "@/lib/types/trust";
import type {
  InterestReversalReasonFormData,
  PlaceInvestmentFormData,
  RecordInvestmentInterestFormData,
  WithdrawInvestmentFormData,
} from "@/lib/schemas/trust";

// -- Investments ---------------------------------------------------------

export type InvestmentPage = {
  content: TrustInvestment[];
  page: { totalElements: number; totalPages: number; size: number; number: number };
};

/** Which page of the register, of which basis. */
export interface InvestmentListQuery {
  basis?: InvestmentBasis;
  /** Zero-based; the first page when absent. */
  page?: number;
}

/**
 * Rows per page of every investments read. The register flags the maturing rows of the page it
 * shows, newest deposit first, so a small page would hide the older deposits' maturity alerts.
 */
const PAGE_SIZE = 100;

function investmentsUrl(accountId: string, page: number, investmentBasis?: string): string {
  let url = `/api/trust-accounts/${accountId}/investments?page=${page}&size=${PAGE_SIZE}&sort=depositDate,desc`;
  if (investmentBasis) {
    url += `&investmentBasis=${encodeURIComponent(investmentBasis)}`;
  }
  return url;
}

/** One page of the investments funded from the account `accountId`, newest deposit first. */
export async function fetchInvestments(
  accountId: string,
  query: InvestmentListQuery = {}
): Promise<InvestmentPage> {
  return api.get<InvestmentPage>(investmentsUrl(accountId, query.page ?? 0, query.basis));
}

/** One page of the firm's investments across every banking account (679A), newest deposit first. */
export async function fetchFirmInvestments(
  query: InvestmentListQuery = {}
): Promise<InvestmentPage> {
  const params = new URLSearchParams({
    page: String(query.page ?? 0),
    size: String(PAGE_SIZE),
  });
  if (query.basis) params.set("basis", query.basis);
  return api.get<InvestmentPage>(`/api/trust-investments?${params.toString()}`);
}

/**
 * The funding account's section 86(4) investments that can take an interest entry (648B): ACTIVE,
 * with an approved placement. Reads every page — the list endpoint has no status filter, so an
 * eligible placement older than the newest 100 must not be missed.
 */
export async function fetchInterestEligibleInvestments(
  accountId: string
): Promise<TrustInvestment[]> {
  const all: TrustInvestment[] = [];
  for (let page = 0; ; page++) {
    const response = await api.get<InvestmentPage>(
      investmentsUrl(accountId, page, "CLIENT_INSTRUCTION")
    );
    all.push(...response.content);
    if (page + 1 >= response.page.totalPages) break;
  }
  return all.filter((inv) => inv.status === "ACTIVE" && !inv.awaitingApproval);
}

/**
 * Places an investment from the funding trust banking account `accountId` into the chosen
 * investment account (648A). A section 86(4) investment names the client and the matter whose
 * money it is; a section 86(3) investment names neither (the backend refuses either with 400).
 */
export async function placeInvestment(
  accountId: string,
  data: PlaceInvestmentFormData,
  idempotencyKey: string
): Promise<{
  success: boolean;
  outcomeUnknown?: boolean;
  investment?: TrustInvestment;
  error?: string;
}> {
  try {
    const payload: PlaceInvestmentRequest = {
      investmentAccountId: data.investmentAccountId,
      institution: data.institution,
      accountNumber: data.accountNumber,
      principal: data.principal,
      // Backend stores interestRate as decimal (0.075 = 7.5%), form collects percentage
      interestRate: data.interestRate / 100,
      depositDate: data.depositDate,
      maturityDate: data.maturityDate || null,
      notes: data.notes || null,
      investmentBasis: data.investmentBasis,
    };
    if (data.investmentBasis === "CLIENT_INSTRUCTION") {
      payload.clientId = data.customerId;
      // G89-F28: the matter whose trust money is invested (required)
      payload.matterId = data.projectId;
    }
    const investment = await api.post<TrustInvestment>(
      `/api/trust-accounts/${accountId}/investments`,
      payload,
      idempotent(idempotencyKey)
    );
    return { success: true, investment };
  } catch (err) {
    const message = err instanceof Error ? err.message : "Failed to place investment";
    return { success: false, ...unknownOutcome(err), error: message };
  }
}

// -- Section 86(4) interest entries (648B, ADR-379) ------------------------

/**
 * Records one interest entry on a section 86(4) investment: the gross, the Fund's 5% and the
 * client's 95%. From a statement line (the investment account's UNMATCHED credit) or a bank advice
 * (no line — NET only, OQ-4). The server is the authority for every rule.
 */
export async function recordInvestmentInterest(
  investmentId: string,
  data: RecordInvestmentInterestFormData,
  idempotencyKey: string
): Promise<{
  success: boolean;
  outcomeUnknown?: boolean;
  interest?: InvestmentInterest;
  error?: string;
}> {
  try {
    const payload: RecordInvestmentInterestRequest = {
      entryDate: data.entryDate,
      grossAmount: data.grossAmount,
      presentation: data.presentation,
    };
    if (data.fundShareAmount !== undefined) {
      payload.fundShareAmount = data.fundShareAmount;
    }
    if (data.bankStatementLineId) {
      payload.bankStatementLineId = data.bankStatementLineId;
    }
    const interest = await api.post<InvestmentInterest>(
      `/api/trust-investments/${investmentId}/interest`,
      payload,
      idempotent(idempotencyKey)
    );
    return { success: true, interest };
  } catch (err) {
    const message = err instanceof Error ? err.message : "Failed to record interest";
    return { success: false, ...unknownOutcome(err), error: message };
  }
}

/** Every interest entry of one investment, oldest first (the listing is POSTED and REVERSED). */
export async function fetchInvestmentInterest(investmentId: string): Promise<InvestmentInterest[]> {
  return api.get<InvestmentInterest[]>(`/api/trust-investments/${investmentId}/interest`);
}

/**
 * Reverses one POSTED bank-advice interest entry (648B F-1). The body carries the required
 * `reason` (D-2, 2026-11-23) — the contra's description and the audit reason, never shown to the
 * client; no date (the contra is dated the entry's date). The server refuses an entry already
 * reversed, one recorded from a statement line (unmatch the line instead), a withdrawn investment
 * and a closed account; its detail is returned as `error`.
 */
export async function reverseInvestmentInterest(
  interestId: string,
  data: InterestReversalReasonFormData,
  idempotencyKey: string
): Promise<{
  success: boolean;
  outcomeUnknown?: boolean;
  interest?: InvestmentInterest;
  error?: string;
}> {
  try {
    const interest = await api.post<InvestmentInterest>(
      `/api/trust-investment-interest/${interestId}/reverse`,
      { reason: data.reason },
      idempotent(idempotencyKey)
    );
    return { success: true, interest };
  } catch (err) {
    const message = err instanceof Error ? err.message : "Failed to reverse interest entry";
    return { success: false, ...unknownOutcome(err), error: message };
  }
}

/** The statement lines the Record interest dialog offers (OQ-11, FU-95-2c). */
export interface InterestCreditLines {
  /** Whether a draft reconciliation of the investment account uses a bank statement. */
  draftInUse: boolean;
  /** The UNMATCHED credit lines of the statements draft reconciliations use, newest first. */
  lines: BankStatementLineResponse[];
}

/**
 * The lines an interest entry can be recorded from (OQ-11): the UNMATCHED credits of the statement a
 * DRAFT reconciliation of the investment account uses (FU-95-2c — the server refuses a line of any
 * other statement: one a draft has left, or one no reconciliation has used). With no such draft,
 * `draftInUse` is false and there are no lines: interest is then recorded from the bank advice.
 */
export async function fetchUnmatchedCreditLines(
  investmentAccountId: string
): Promise<InterestCreditLines> {
  const reconciliations = await api.get<TrustReconciliationResponse[]>(
    `/api/trust-accounts/${investmentAccountId}/reconciliations`
  );
  const statementIds = [
    ...new Set(
      reconciliations.flatMap((r) =>
        r.status === "DRAFT" && r.bankStatementId ? [r.bankStatementId] : []
      )
    ),
  ];
  if (statementIds.length === 0) return { draftInUse: false, lines: [] };
  const statements = await Promise.all(
    statementIds.map((id) => api.get<BankStatementResponse>(`/api/bank-statements/${id}`))
  );
  const lines = statements
    .flatMap((s) => s.lines)
    .filter((line) => line.matchStatus === "UNMATCHED" && line.amount > 0)
    .sort((a, b) => b.transactionDate.localeCompare(a.transactionDate));
  return { draftInUse: true, lines };
}

/** The whole investment returns on the date (648A); the amount is derived, never typed. */
export async function withdrawInvestment(
  investmentId: string,
  data: WithdrawInvestmentFormData,
  idempotencyKey: string
): Promise<{
  success: boolean;
  outcomeUnknown?: boolean;
  investment?: TrustInvestment;
  error?: string;
}> {
  try {
    const investment = await api.post<TrustInvestment>(
      `/api/trust-investments/${investmentId}/withdraw`,
      { withdrawalDate: data.withdrawalDate },
      idempotent(idempotencyKey)
    );
    return { success: true, investment };
  } catch (err) {
    const message = err instanceof Error ? err.message : "Failed to withdraw investment";
    return { success: false, ...unknownOutcome(err), error: message };
  }
}

export async function fetchMaturing(accountId: string): Promise<TrustInvestment[]> {
  return api.get<TrustInvestment[]>(`/api/trust-accounts/${accountId}/investments/maturing`);
}
