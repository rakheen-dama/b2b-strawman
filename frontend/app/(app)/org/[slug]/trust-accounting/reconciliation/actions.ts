"use server";

import { revalidatePath } from "next/cache";
import { api, API_BASE, ApiError, getAuthFetchOptions } from "@/lib/api";
import { fileTooLargeError } from "@/lib/server-action-upload";
import { settle } from "@/lib/settle";
import type { WidgetResult } from "@/lib/dashboard-home";
import type {
  BankStatementResponse,
  ExpectedStatementRequest,
  FirmCreditorList,
  FinalReconciliation,
  FirmMonthlyList,
  TrustReconciliationResponse,
  MatchResultResponse,
  RecordFromLineRequest,
  RecordFromLineResponse,
  MonthlyList,
} from "@/lib/types";
import type { RecordFromStatementFormData } from "@/lib/schemas/trust";
import {
  idempotencyHeaders,
  idempotent,
  isOutcomeUnknown,
  unknownOutcome,
} from "@/lib/idempotency";

// ── Response types ─────────────────────────────────────────────────

export interface ReconciliationPage {
  content: TrustReconciliationResponse[];
  totalElements: number;
  totalPages: number;
  pageSize: number;
  pageNumber: number;
}

interface ActionResult {
  success: boolean;
  error?: string;
  /** A failed trust write whose outcome is unknown: the resubmit reuses its Idempotency-Key. */
  outcomeUnknown?: boolean;
}

// ── Reconciliation fetch actions ──────────────────────────────────

// The backend list endpoints return a plain JSON array (`ResponseEntity<List<…>>`, ordered by
// period end descending), not a Spring `Page` envelope (G89-F17), so paging is applied here to keep
// the page component's shape.
export async function fetchReconciliations(
  accountId: string,
  params: {
    page?: number;
    size?: number;
  } = {}
): Promise<ReconciliationPage> {
  const pageNumber = params.page ?? 0;
  const pageSize = params.size ?? 20;
  const all = await api.get<TrustReconciliationResponse[]>(
    `/api/trust-accounts/${accountId}/reconciliations`
  );

  return {
    content: all.slice(pageNumber * pageSize, (pageNumber + 1) * pageSize),
    totalElements: all.length,
    totalPages: Math.ceil(all.length / pageSize),
    pageSize,
    pageNumber,
  };
}

// RG-a: the months a closed account may still reconcile (its final reconciliation); none when open.
export async function fetchFinalReconciliation(accountId: string): Promise<FinalReconciliation> {
  return api.get<FinalReconciliation>(`/api/trust-accounts/${accountId}/final-reconciliation`);
}

export async function fetchReconciliation(
  reconciliationId: string
): Promise<TrustReconciliationResponse> {
  return api.get<TrustReconciliationResponse>(`/api/trust-reconciliations/${reconciliationId}`);
}

// 650A (ADR-382): one locked Rule 54.15 monthly trust creditor list, with the entries made after
// the lock. Read-only; a list is locked only by completing a month-end reconciliation.
export async function fetchMonthlyList(listId: string): Promise<MonthlyList> {
  return api.get<MonthlyList>(`/api/trust-monthly-lists/${listId}`);
}

/**
 * "Trust creditors, all accounts" for a month end (683A, ADR-408): null periodEnd = the server's
 * default (the last month end). 403/404 → absent; 401 → re-login; anything else → error. A read.
 */
export async function fetchFirmCreditorList({
  periodEnd = null,
  page = 0,
  size = 50,
}: { periodEnd?: string | null; page?: number; size?: number } = {}): Promise<
  WidgetResult<FirmCreditorList>
> {
  const query = new URLSearchParams({ page: String(page), size: String(size) });
  if (periodEnd) query.set("periodEnd", periodEnd);
  return settle(true, "trust creditors, all accounts", () =>
    api.get<FirmCreditorList>(`/api/trust-creditors/all-accounts?${query.toString()}`)
  );
}

/**
 * One stored firm-wide monthly list (683B, ADR-408), its frozen rows paged. 403/404 → absent;
 * 401 → re-login; anything else → error. A read.
 */
export async function fetchFirmMonthlyList(
  id: string,
  { page = 0, size = 50 }: { page?: number; size?: number } = {}
): Promise<WidgetResult<FirmMonthlyList>> {
  const query = new URLSearchParams({ page: String(page), size: String(size) });
  return settle(true, "the stored trust creditors list", () =>
    api.get<FirmMonthlyList>(
      `/api/trust-firm-monthly-lists/${encodeURIComponent(id)}?${query.toString()}`
    )
  );
}

// ── Bank statement actions ────────────────────────────────────────

/**
 * A refused import whose statement ends on the same date as one already imported for the account
 * (FU-6b, ruling F-646C-1: 409 `bank_statement.duplicate_end_date`). The upload offers to replace
 * the existing statement and re-submits with `replacesStatementId`.
 */
export interface DuplicateStatement {
  existingStatementId: string;
  existingFileName: string;
}

export interface UploadStatementResult {
  success: boolean;
  /** A failed import whose outcome is unknown: the resubmit reuses its Idempotency-Key. */
  outcomeUnknown?: boolean;
  data?: BankStatementResponse;
  error?: string;
  duplicate?: DuplicateStatement;
}

// FU-6b: `replacesStatementId` names the statement this upload replaces (a corrected re-upload, or
// the confirmed "Replace existing statement"); the backend retires it in the same transaction.
export async function uploadBankStatement(
  accountId: string,
  file: File,
  replacesStatementId: string | undefined,
  idempotencyKey: string
): Promise<UploadStatementResult> {
  // Server-side validation — the UI `accept` attribute is not a security boundary
  if (file.type && file.type !== "text/csv" && file.type !== "application/vnd.ms-excel") {
    return { success: false, error: "Only CSV files are accepted" };
  }
  if (!file.name.toLowerCase().endsWith(".csv")) {
    return { success: false, error: "File must have a .csv extension" };
  }
  const tooLarge = fileTooLargeError(file.size); // FR-3: the browser refuses it first
  if (tooLarge) {
    return { success: false, error: tooLarge };
  }

  try {
    const authOptions = await getAuthFetchOptions("POST");

    const formData = new FormData();
    formData.append("file", file);
    if (replacesStatementId) {
      formData.append("replacesStatementId", replacesStatementId);
    }

    const response = await fetch(`${API_BASE}/api/trust-accounts/${accountId}/bank-statements`, {
      method: "POST",
      headers: {
        ...authOptions.headers,
        ...idempotencyHeaders(idempotencyKey),
        // NOTE: Do NOT set Content-Type -- browser sets multipart boundary automatically
      },
      body: formData,
      credentials: authOptions.credentials,
    });

    if (!response.ok) {
      let message = response.statusText;
      let duplicate: DuplicateStatement | undefined;
      let code: unknown;
      try {
        const detail = await response.json();
        code = detail?.code;
        message = detail?.detail || detail?.title || message;
        if (
          detail?.code === "bank_statement.duplicate_end_date" &&
          typeof detail.existingStatementId === "string"
        ) {
          duplicate = {
            existingStatementId: detail.existingStatementId,
            existingFileName: String(detail.existingFileName ?? ""),
          };
        }
      } catch {
        // ignore
      }
      return {
        success: false,
        error: message,
        ...(isOutcomeUnknown(response.status, code) ? { outcomeUnknown: true } : {}),
        ...(duplicate ? { duplicate } : {}),
      };
    }

    const data = (await response.json()) as BankStatementResponse;
    revalidatePath("/", "layout");
    return { success: true, data };
  } catch (error) {
    return {
      success: false,
      outcomeUnknown: true, // no response: the import may have been stored
      error: error instanceof Error ? error.message : "Failed to upload statement",
    };
  }
}

export async function fetchBankStatements(accountId: string): Promise<BankStatementResponse[]> {
  return api.get<BankStatementResponse[]>(`/api/trust-accounts/${accountId}/bank-statements`);
}

export async function fetchBankStatement(statementId: string): Promise<BankStatementResponse> {
  return api.get<BankStatementResponse>(`/api/bank-statements/${statementId}`);
}

/**
 * FU-6b: discards an imported statement (retired without a replacement — the statement left behind
 * when the wizard refused it, or one uploaded in error). It is kept for the audit trail. The error
 * is the server's ProblemDetail detail (a recorded line, a reconciliation that uses it).
 */
export async function discardBankStatement(
  statementId: string,
  reason: string,
  idempotencyKey: string
): Promise<{
  success: boolean;
  outcomeUnknown?: boolean;
  data?: BankStatementResponse;
  error?: string;
}> {
  try {
    const data = await api.post<BankStatementResponse>(
      `/api/bank-statements/${statementId}/discard`,
      { reason },
      idempotent(idempotencyKey)
    );
    revalidatePath("/", "layout");
    return { success: true, data };
  } catch (error) {
    return {
      success: false,
      ...unknownOutcome(error),
      error: error instanceof Error ? error.message : "Failed to discard the statement",
    };
  }
}

// ── Matching actions ──────────────────────────────────────────────

export async function autoMatch(
  statementId: string,
  idempotencyKey: string
): Promise<{
  success: boolean;
  outcomeUnknown?: boolean;
  data?: MatchResultResponse;
  error?: string;
}> {
  try {
    const data = await api.post<MatchResultResponse>(
      `/api/bank-statements/${statementId}/auto-match`,
      undefined,
      idempotent(idempotencyKey)
    );
    revalidatePath("/", "layout");
    return { success: true, data };
  } catch (error) {
    return {
      success: false,
      ...unknownOutcome(error),
      error: error instanceof Error ? error.message : "Failed to auto-match",
    };
  }
}

export async function manualMatch(
  lineId: string,
  transactionId: string,
  idempotencyKey: string
): Promise<ActionResult> {
  try {
    await api.post(
      `/api/bank-statement-lines/${lineId}/match`,
      {
        transactionId,
      },
      idempotent(idempotencyKey)
    );
    revalidatePath("/", "layout");
    return { success: true };
  } catch (error) {
    return {
      success: false,
      ...unknownOutcome(error),
      error: error instanceof Error ? error.message : "Failed to match line",
    };
  }
}

export async function unmatch(lineId: string, idempotencyKey: string): Promise<ActionResult> {
  try {
    await api.post(
      `/api/bank-statement-lines/${lineId}/unmatch`,
      undefined,
      idempotent(idempotencyKey)
    );
    revalidatePath("/", "layout");
    return { success: true };
  } catch (error) {
    return {
      success: false,
      ...unknownOutcome(error),
      error: error instanceof Error ? error.message : "Failed to unmatch line",
    };
  }
}

export async function excludeLine(
  lineId: string,
  reason: string,
  idempotencyKey: string
): Promise<ActionResult> {
  try {
    await api.post(
      `/api/bank-statement-lines/${lineId}/exclude`,
      {
        reason,
      },
      idempotent(idempotencyKey)
    );
    revalidatePath("/", "layout");
    return { success: true };
  } catch (error) {
    return {
      success: false,
      ...unknownOutcome(error),
      error: error instanceof Error ? error.message : "Failed to exclude line",
    };
  }
}

/**
 * Record from statement (647A, ADR-380): posts the row the firm confirmed for an unmatched line.
 * Charge detail is sent only for a bank charge (the server refuses it on any other
 * classification). The error is the server's ProblemDetail detail, shown in the dialog.
 */
export async function recordFromStatement(
  lineId: string,
  input: RecordFromStatementFormData,
  idempotencyKey: string
): Promise<{
  success: boolean;
  outcomeUnknown?: boolean;
  data?: RecordFromLineResponse;
  error?: string;
}> {
  const notes = input.notes ? input.notes : null;
  // Each classification sends only its own fields: the server refuses the others (648B)
  let body: RecordFromLineRequest = { classification: input.classification, notes };
  if (input.classification === "BANK_CHARGE") {
    body = {
      classification: input.classification,
      chargeRecoverable: input.chargeRecoverable,
      chargeVatAmount: input.chargeVatAmount,
      notes,
    };
  } else if (input.classification === "INVESTMENT_INTEREST") {
    body = {
      classification: input.classification,
      investmentId: input.investmentId,
      presentation: input.presentation,
      // GROSS: the line is the gross (the server takes it); NET: the gross the bank advised
      ...(input.presentation === "NET" ? { grossAmount: input.grossAmount } : {}),
      notes,
    };
  }
  try {
    const data = await api.post<RecordFromLineResponse>(
      `/api/bank-statement-lines/${lineId}/record`,
      body,
      idempotent(idempotencyKey)
    );
    revalidatePath("/", "layout");
    return { success: true, data };
  } catch (error) {
    return {
      success: false,
      ...unknownOutcome(error),
      error: error instanceof Error ? error.message : "Failed to record the line",
    };
  }
}

// ── Reconciliation lifecycle actions ──────────────────────────────

// 652C: create is get-or-create (an existing draft for the account and period end is returned,
// re-pointed to the statement). A refused create (409 "This period is already reconciled", or the
// period rules' 400s) carries its ProblemDetail title as well as its detail, so the wizard banner
// can head it. `errorTitle` is set only when it adds to `error`.
export async function createReconciliation(
  accountId: string,
  data: { periodEnd: string; bankStatementId: string },
  idempotencyKey: string
): Promise<{
  success: boolean;
  outcomeUnknown?: boolean;
  data?: TrustReconciliationResponse;
  error?: string;
  errorTitle?: string;
}> {
  try {
    const result = await api.post<TrustReconciliationResponse>(
      `/api/trust-accounts/${accountId}/reconciliations`,
      data,
      idempotent(idempotencyKey)
    );
    revalidatePath("/", "layout");
    return { success: true, data: result };
  } catch (error) {
    const title = error instanceof ApiError ? error.detail?.title : undefined;
    const message = error instanceof Error ? error.message : "Failed to create reconciliation";
    return {
      success: false,
      ...unknownOutcome(error),
      error: message,
      ...(title && title !== message ? { errorTitle: title } : {}),
    };
  }
}

/**
 * FU-95-1 / D-97: discards a DRAFT reconciliation (MANAGE_TRUST). The draft is deleted and the
 * matches on its statement are released; nothing is reversed — an entry recorded from a statement
 * line stays in the books, its line unmatched again. A completed reconciliation is refused; the
 * error is the server's ProblemDetail detail.
 */
export async function discardReconciliation(
  reconciliationId: string,
  idempotencyKey: string
): Promise<ActionResult> {
  try {
    await api.post(
      `/api/trust-reconciliations/${reconciliationId}/discard`,
      undefined,
      idempotent(idempotencyKey)
    );
    revalidatePath("/", "layout");
    return { success: true };
  } catch (error) {
    return {
      success: false,
      ...unknownOutcome(error),
      error: error instanceof Error ? error.message : "Failed to discard the draft reconciliation",
    };
  }
}

// 652C: calculate and complete send the statement the wizard reviewed. A draft re-pointed to
// another statement since (a continuation in another tab) is refused 409 "This reconciliation now
// uses a different statement" — nothing is calculated or completed.
export async function calculateReconciliation(
  reconciliationId: string,
  expectedBankStatementId: string,
  idempotencyKey: string
): Promise<{
  success: boolean;
  outcomeUnknown?: boolean;
  data?: TrustReconciliationResponse;
  error?: string;
  errorTitle?: string;
}> {
  try {
    const body: ExpectedStatementRequest = { expectedBankStatementId };
    const result = await api.post<TrustReconciliationResponse>(
      `/api/trust-reconciliations/${reconciliationId}/calculate`,
      body,
      idempotent(idempotencyKey)
    );
    return { success: true, data: result };
  } catch (error) {
    const title = error instanceof ApiError ? error.detail?.title : undefined;
    const message = error instanceof Error ? error.message : "Failed to calculate reconciliation";
    return {
      success: false,
      ...unknownOutcome(error),
      error: message,
      ...(title && title !== message ? { errorTitle: title } : {}),
    };
  }
}

// A refusal carries its ProblemDetail title as well as its detail (O-OBS-2): the gate (649C) puts
// the refused condition in the title ("Reconciliation does not balance") and its sentences in the
// detail. `errorTitle` is set only when it adds to `error` (the client falls back to the title).
export async function completeReconciliation(
  reconciliationId: string,
  expectedBankStatementId: string,
  idempotencyKey: string
): Promise<{
  success: boolean;
  outcomeUnknown?: boolean;
  data?: TrustReconciliationResponse;
  error?: string;
  errorTitle?: string;
}> {
  try {
    const body: ExpectedStatementRequest = { expectedBankStatementId };
    const result = await api.post<TrustReconciliationResponse>(
      `/api/trust-reconciliations/${reconciliationId}/complete`,
      body,
      idempotent(idempotencyKey)
    );
    revalidatePath("/", "layout");
    return { success: true, data: result };
  } catch (error) {
    const title = error instanceof ApiError ? error.detail?.title : undefined;
    const message = error instanceof Error ? error.message : "Failed to complete reconciliation";
    return {
      success: false,
      ...unknownOutcome(error),
      error: message,
      ...(title && title !== message ? { errorTitle: title } : {}),
    };
  }
}
