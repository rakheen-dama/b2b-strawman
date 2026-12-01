/** Phase 95 (§20.6.2): the one trust account label — "{name} · ••••{last4}", or the name alone. */
export function trustAccountLabel(a: {
  accountName: string;
  accountNumberLast4?: string | null;
}): string {
  return a.accountNumberLast4 ? `${a.accountName} · ••••${a.accountNumberLast4}` : a.accountName;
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
