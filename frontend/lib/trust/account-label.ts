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

/**
 * FU-95-7 review: a picker's option texts, one per item id, none the same as another. Masked
 * labels can collide (FD-12 only warns about a second account with the same name and last four),
 * so items whose `label` is shared get `detail` appended (when given), and items still alike are
 * numbered "(1 of 2)" in id order — stable however the list is ordered.
 */
export function distinctOptionLabels<T extends { id: string }>(
  items: readonly T[],
  label: (item: T) => string,
  detail?: (item: T) => string
): Map<string, string> {
  const shared = (texts: Map<string, string>) => {
    const count = new Map<string, number>();
    for (const text of texts.values()) count.set(text, (count.get(text) ?? 0) + 1);
    return (text: string) => (count.get(text) ?? 0) > 1;
  };
  const texts = new Map(items.map((item) => [item.id, label(item)]));
  if (detail) {
    const isShared = shared(texts);
    for (const item of items) {
      const text = texts.get(item.id)!;
      if (isShared(text)) texts.set(item.id, `${text} · ${detail(item)}`);
    }
  }
  const isShared = shared(texts);
  const alike = new Map<string, string[]>();
  for (const id of [...texts.keys()].sort()) {
    const text = texts.get(id)!;
    if (isShared(text)) alike.set(text, [...(alike.get(text) ?? []), id]);
  }
  for (const [text, ids] of alike) {
    ids.forEach((id, i) => texts.set(id, `${text} (${i + 1} of ${ids.length})`));
  }
  return texts;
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
