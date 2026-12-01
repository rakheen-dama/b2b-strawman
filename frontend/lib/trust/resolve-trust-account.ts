import type { TrustAccount, TrustAccountType } from "@/lib/types/trust";

/**
 * Which accounts a screen works on: `banking` and `investment-funding` the GENERAL and SECTION_86
 * ones (`investment-funding` also takes `account=all`), `any` every type.
 */
export type TrustAccountKind = "banking" | "investment-funding" | "any";

/** What a trust screen's client components need of an account — never the full account number. */
export type TrustAccountOption = Pick<
  TrustAccount,
  | "id"
  | "accountName"
  | "accountNumberLast4"
  | "accountType"
  | "investmentBasis"
  | "status"
  | "isPrimary"
  | "isDefault"
>;

/** What a posting dialog needs of the account it posts to — never the full account number. */
export type PostingAccount = Pick<TrustAccountOption, "id" | "accountName" | "accountNumberLast4">;

/** Field by field, not a spread: what crosses to a dialog has no account number. */
export function toPostingAccount({
  id,
  accountName,
  accountNumberLast4,
}: PostingAccount): PostingAccount {
  return { id, accountName, accountNumberLast4 };
}

/** A trust banking account (GENERAL or SECTION_86), where money is posted; not an investment one. */
export function isBankingAccount(a: { accountType: TrustAccountType }): boolean {
  return a.accountType !== "INVESTMENT";
}

export type AccountNotice =
  /** The requested account is unknown, another tenant's, or the wrong type for the screen. */
  | { kind: "unavailable"; requestedId: string }
  /** The account in view is closed: shown read-only. */
  | { kind: "closed" };

export interface ResolvedTrustAccount {
  /** null = "All banking accounts" (scope "all") or no eligible account (scope "none"). */
  account: TrustAccountOption | null;
  scope: "account" | "all" | "none";
  /** A CLOSED account in view: no posting action is rendered. */
  readOnly: boolean;
  /** What the switcher lists: the open accounts of the kind; the closed ones too when shown. */
  eligible: TrustAccountOption[];
  /** Whether the kind has a closed account (the toggle is offered only then). */
  hasClosed: boolean;
  /** `closed=1` in the URL. */
  showClosed: boolean;
  notice: AccountNotice | null;
}

/** The params the resolver reads from a page's awaited `searchParams`. */
export type AccountSearchParams = {
  account?: string | string[];
  closed?: string | string[];
};

const first = (value: string | string[] | undefined): string | undefined =>
  (Array.isArray(value) ? value[0] : value) || undefined;

/**
 * The account the URL asks for, unchecked: only for links beside an accounts read that failed (there
 * is nothing to resolve against), so a retry opens it and the resolver checks it then.
 */
export function requestedAccountId(searchParams: AccountSearchParams): string | null {
  return first(searchParams.account) ?? null;
}

function passes(account: TrustAccount, kind: TrustAccountKind): boolean {
  return kind === "any" || isBankingAccount(account);
}

/** Field by field, not a spread: an option crosses to the client, the account number must not. */
function toOption(a: TrustAccount): TrustAccountOption {
  return {
    id: a.id,
    accountName: a.accountName,
    accountNumberLast4: a.accountNumberLast4,
    accountType: a.accountType,
    investmentBasis: a.investmentBasis,
    status: a.status,
    isPrimary: a.isPrimary,
    isDefault: a.isDefault,
  };
}

/**
 * The account in view (Phase 95 679A, ADR-405, §20.6.2): `?account=<id>` against the firm's
 * accounts, once per request. No id opens the server's default (`isDefault`; under `any` with no
 * banking account open, the first open account of the list); an id that is not one of the kind's
 * accounts opens the default with a notice; a closed account opens read-only with a notice.
 *
 * @param accounts `GET /api/trust-accounts?includeClosed=true`, in the server's order
 */
export function resolveTrustAccount(
  accounts: readonly TrustAccount[],
  searchParams: AccountSearchParams,
  { kind }: { kind: TrustAccountKind }
): ResolvedTrustAccount {
  const requested = requestedAccountId(searchParams);
  const showClosed = first(searchParams.closed) === "1";
  const ofKind = accounts.filter((a) => passes(a, kind));
  const hasClosed = ofKind.some((a) => a.status === "CLOSED");

  const build = (
    scope: ResolvedTrustAccount["scope"],
    account: TrustAccount | null,
    notice: AccountNotice | null
  ): ResolvedTrustAccount => ({
    account: account && toOption(account),
    scope,
    readOnly: account?.status === "CLOSED",
    // A closed account in view stays listed even while closed accounts are hidden
    eligible: ofKind
      .filter((a) => a.status === "ACTIVE" || showClosed || a.id === account?.id)
      .map(toOption),
    hasClosed,
    showClosed,
    notice,
  });

  if (requested === "all" && kind === "investment-funding") return build("all", null, null);

  const match = requested ? ofKind.find((a) => a.id === requested) : undefined;
  if (match) {
    return build("account", match, match.status === "CLOSED" ? { kind: "closed" } : null);
  }

  const fallback =
    ofKind.find((a) => a.isDefault) ??
    (kind === "any" ? ofKind.find((a) => a.status === "ACTIVE") : undefined);
  if (!fallback) return build("none", null, null);
  return build(
    "account",
    fallback,
    requested ? { kind: "unavailable", requestedId: requested } : null
  );
}
