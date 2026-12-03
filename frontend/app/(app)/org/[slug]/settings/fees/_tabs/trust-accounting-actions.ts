"use server";

import { api } from "@/lib/api";
import { idempotent, unknownOutcome } from "@/lib/idempotency";
import { trustAccountLabel } from "@/lib/trust/account-label";
import { primaryRefusalTitle } from "@/lib/trust/primary-refusal";
import type {
  MakePrimaryRequest,
  ProblemDetail,
  TrustAccount,
  TrustAccountCloseBlocker,
  TrustAccountCloseCheck,
  TrustAccountNumber,
  UpdateTrustAccountRequest,
} from "@/lib/types";

/** A refused write: the server's sentence (with its title where X3 shows one) and `code`, if any. */
interface TrustAccountRefusal {
  success: false;
  error: string;
  title?: string;
  outcomeUnknown?: true;
  code?: string;
}

export type TrustAccountWriteResult =
  | { success: true; account: TrustAccount }
  | TrustAccountRefusal;

export type CloseCheckResult =
  | { success: true; check: TrustAccountCloseCheck }
  | { success: false; error: string };

export type CloseTrustAccountResult =
  | {
      success: true;
      /** The label of the account that took over as primary, when this one was the primary. */
      promotedLabel?: string;
    }
  | (TrustAccountRefusal & {
      /** `CLOSE_BLOCKED`: what stops the close. */
      blockers?: TrustAccountCloseBlocker[];
      /** `PRIMARY_NEEDS_SUCCESSOR`: the other open banking accounts. */
      activeBankingAccounts?: number;
    });

/** The ProblemDetail of a thrown `ApiError`, read structurally. */
function problemOf(error: unknown): ProblemDetail | undefined {
  return (error as { detail?: ProblemDetail } | null)?.detail;
}

function refusal(error: unknown, fallback: string): TrustAccountRefusal {
  const code = problemOf(error)?.code;
  return {
    success: false,
    ...unknownOutcome(error),
    error: error instanceof Error && error.message ? error.message : fallback,
    ...primaryRefusalTitle(error),
    ...(typeof code === "string" ? { code } : {}),
  };
}

export type TrustAccountNumberResult =
  | { success: true; accountNumber: string }
  | { success: false };

/**
 * FU-95-7 (XC-2): the account's full number, which no list or account response carries — read by
 * the edit dialog when it opens. The server refuses it without MANAGE_TRUST.
 */
export async function fetchTrustAccountNumber(id: string): Promise<TrustAccountNumberResult> {
  try {
    const result = await api.get<TrustAccountNumber>(`/api/trust-accounts/${id}/account-number`);
    return { success: true, accountNumber: result.accountNumber };
  } catch {
    return { success: false };
  }
}

export async function updateTrustAccount(
  id: string,
  input: UpdateTrustAccountRequest,
  idempotencyKey: string
): Promise<TrustAccountWriteResult> {
  try {
    const account = await api.put<TrustAccount>(
      `/api/trust-accounts/${id}`,
      input,
      idempotent(idempotencyKey)
    );
    return { success: true, account };
  } catch (error) {
    return refusal(error, "Failed to save the trust account");
  }
}

/** Moves the primary flag; `expectedPrimaryId` is the primary the user was looking at (null = none). */
export async function makePrimaryTrustAccount(
  id: string,
  expectedPrimaryId: string | null,
  idempotencyKey: string
): Promise<TrustAccountWriteResult> {
  try {
    const account = await api.post<TrustAccount>(
      `/api/trust-accounts/${id}/make-primary`,
      { expectedPrimaryId } satisfies MakePrimaryRequest,
      idempotent(idempotencyKey)
    );
    return { success: true, account };
  } catch (error) {
    return refusal(error, "Failed to make the account primary");
  }
}

/** What the close would refuse, without closing. A read, not a mutation. */
export async function fetchCloseCheck(id: string): Promise<CloseCheckResult> {
  try {
    const check = await api.get<TrustAccountCloseCheck>(`/api/trust-accounts/${id}/close-check`);
    return { success: true, check };
  } catch (error) {
    // A 400 says why (the account is already closed); anything else is a failed load
    const problem = problemOf(error);
    return {
      success: false,
      error:
        problem?.status === 400 && problem.detail
          ? problem.detail
          : "Couldn't check whether this account can be closed. Try again.",
    };
  }
}

/**
 * Closes the account. When it was the primary, the list is read again so the promotion shown is the
 * one the server made; a failed re-read only loses the notice.
 */
export async function closeTrustAccount(
  id: string,
  wasPrimary: boolean,
  idempotencyKey: string
): Promise<CloseTrustAccountResult> {
  try {
    await api.post<TrustAccount>(
      `/api/trust-accounts/${id}/close`,
      undefined,
      idempotent(idempotencyKey)
    );
  } catch (error) {
    const problem = problemOf(error);
    return {
      ...refusal(error, "Failed to close the trust account"),
      ...(Array.isArray(problem?.blockers)
        ? { blockers: problem.blockers as TrustAccountCloseBlocker[] }
        : {}),
      ...(typeof problem?.activeBankingAccounts === "number"
        ? { activeBankingAccounts: problem.activeBankingAccounts }
        : {}),
    };
  }
  if (!wasPrimary) return { success: true };
  try {
    const accounts = await api.get<TrustAccount[]>("/api/trust-accounts");
    const primary = accounts.find((a) => a.isPrimary);
    return primary
      ? { success: true, promotedLabel: trustAccountLabel(primary) }
      : { success: true };
  } catch {
    return { success: true };
  }
}
