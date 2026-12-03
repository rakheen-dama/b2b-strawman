import type { InvestmentBasis, TrustAccountType } from "@/lib/types/trust";

/** Phase 95 (§20.6.2): the one trust account label — "{name} · ••••{last4}", or the name alone. */
export function trustAccountLabel(a: {
  accountName: string;
  accountNumberLast4?: string | null;
}): string {
  return a.accountNumberLast4 ? `${a.accountName} · ••••${a.accountNumberLast4}` : a.accountName;
}

/**
 * FU-95-7: an investment placement named like an account — "{institution} · ••••{last4}", or the
 * institution alone when its number is too short to mask. Never the full number.
 */
export function investmentLabel(i: {
  institution: string;
  accountNumberLast4?: string | null;
}): string {
  return trustAccountLabel({
    accountName: i.institution,
    accountNumberLast4: i.accountNumberLast4,
  });
}

/** X3: the Investments page's option over every banking account (679A). */
export const ALL_BANKING_ACCOUNTS = "All banking accounts";

/** X3: the empty choice of a report already firm-wide over every trust account (682A). */
export const ALL_TRUST_ACCOUNTS = "All trust accounts";

/** 682A (§20.3.10): a report parameter's `allOption` as the picker's empty-choice label. */
export function allOptionLabel(option: "ALL_BANKING" | "ALL_TRUST"): string {
  return option === "ALL_BANKING" ? ALL_BANKING_ACCOUNTS : ALL_TRUST_ACCOUNTS;
}

/** X3 type badge; an investment account is named by its basis (section 86(3) or 86(4)). */
export function trustAccountTypeLabel(a: {
  accountType: TrustAccountType;
  investmentBasis: InvestmentBasis | null;
}): string {
  if (a.accountType === "GENERAL") return "General";
  if (a.accountType === "SECTION_86") return "Section 86";
  return a.investmentBasis === "FIRM_DISCRETION"
    ? "Section 86(3) investment"
    : "Section 86(4) investment";
}

/**
 * The last four characters of an account number being typed, or null when it is too short to mask
 * (trimmed length of four or less) — the backend's `TrustAccountLabels.maskedLast4`.
 */
export function maskedLast4(accountNumber: string): string | null {
  const trimmed = accountNumber.trim();
  return trimmed.length > 4 ? trimmed.slice(-4) : null;
}

/** FD-12: shown when {@link isDuplicateTrustAccount}; a warning, never a block. */
export const DUPLICATE_TRUST_ACCOUNT_WARNING =
  "Another trust account has this name and the same last four digits.";

/**
 * FD-12: whether another of the firm's accounts (open or closed) has the typed name — ignoring case
 * and surrounding spaces — and the same last four digits, so their labels could not be told apart.
 * `excludeId` is the account being edited.
 */
export function isDuplicateTrustAccount(
  accounts: readonly { id: string; accountName: string; accountNumberLast4?: string | null }[],
  typed: { accountName?: string; accountNumber?: string },
  excludeId?: string
): boolean {
  const last4 = maskedLast4(typed.accountNumber ?? "");
  const name = (typed.accountName ?? "").trim().toLowerCase();
  if (last4 === null || name === "") return false;
  return accounts.some(
    (a) =>
      a.id !== excludeId &&
      a.accountNumberLast4 === last4 &&
      a.accountName.trim().toLowerCase() === name
  );
}
