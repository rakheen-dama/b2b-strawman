/**
 * The account a posting is offered on until another is chosen (§20.5.2): the one of `eligible` that
 * holds the most, or the firm's default on a tie or when none holds anything.
 */
export function defaultPostingAccount<T extends { id: string; isDefault: boolean }>(
  eligible: readonly T[],
  heldByAccount: ReadonlyMap<string, number>
): T | null {
  const held = (account: T) => heldByAccount.get(account.id) ?? 0;
  const largest = Math.max(0, ...eligible.map(held));
  const holders = largest > 0 ? eligible.filter((account) => held(account) === largest) : [];
  if (holders.length === 1) return holders[0];
  return eligible.find((account) => account.isDefault) ?? null;
}
