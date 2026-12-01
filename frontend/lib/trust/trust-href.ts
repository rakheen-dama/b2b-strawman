/** Account-scoped params: they name something inside the account left behind. */
export const DEFAULT_PARAMS_TO_DROP: readonly string[] = [
  "page",
  "statementId",
  "reconciliationId",
  "investmentId",
];

/**
 * A link to a trust screen that opens on `accountId` (679A, §20.6.3). `path` is relative to
 * `/org/{slug}/trust-accounting` ("" = the dashboard, "client-ledgers/<id>"); callers encode ids in
 * it. `accountId` null = the target opens on its default; "all" is for Investments. Empty params
 * are dropped, and an `account` in `params` never wins over `accountId`.
 */
export function trustHref(
  slug: string,
  path: string,
  accountId: string | null,
  params: Readonly<Record<string, string | undefined>> = {}
): string {
  const query = new URLSearchParams();
  if (accountId) query.set("account", accountId);
  for (const [key, value] of Object.entries(params)) {
    if (value && key !== "account") query.set(key, value);
  }
  const base = `/org/${slug}/trust-accounting${path ? `/${path}` : ""}`;
  const qs = query.toString();
  return qs ? `${base}?${qs}` : base;
}

/** The current page on another account: every param kept but `paramsToDrop`. */
export function accountSwitchHref(
  pathname: string,
  current: { toString(): string },
  accountId: string,
  paramsToDrop: readonly string[] = DEFAULT_PARAMS_TO_DROP
): string {
  const params = new URLSearchParams(current.toString());
  for (const key of paramsToDrop) params.delete(key);
  params.set("account", accountId);
  return `${pathname}?${params.toString()}`;
}

/** The current page with "Show closed accounts" on or off; nothing else changes. */
export function closedToggleHref(
  pathname: string,
  current: { toString(): string },
  showClosed: boolean
): string {
  const params = new URLSearchParams(current.toString());
  if (showClosed) params.set("closed", "1");
  else params.delete("closed");
  const qs = params.toString();
  return qs ? `${pathname}?${qs}` : pathname;
}
