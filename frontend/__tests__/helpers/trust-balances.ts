import { formatCurrency } from "@/lib/format";
import type {
  ClientAccountBalance,
  ClientTrustBalances,
  MatterAccountBalance,
  TrustAccount,
} from "@/lib/types/trust";

// The client's and the matter's balances per account (Phase 95 681A). Not a test file.

/** One account of a client: general + invested. */
export function clientRow(
  account: TrustAccount,
  generalBalance: number,
  investedBalance = 0,
  lastTransactionDate: string | null = "2026-11-02"
): ClientAccountBalance {
  return {
    trustAccountId: account.id,
    accountName: account.accountName,
    accountNumberLast4: account.accountNumberLast4,
    accountType: account.accountType,
    status: account.status,
    isPrimary: account.isPrimary,
    generalBalance,
    investedBalance,
    totalHeld: generalBalance + investedBalance,
    lastTransactionDate,
  };
}

export function clientBalances(
  clientId: string,
  accounts: ClientAccountBalance[] = []
): ClientTrustBalances {
  const sum = (amount: (row: ClientAccountBalance) => number) =>
    accounts.reduce((total, row) => total + amount(row), 0);
  return {
    clientId,
    asAt: null,
    currency: "ZAR",
    accounts,
    generalTotal: sum((row) => row.generalBalance),
    investedTotal: sum((row) => row.investedBalance),
    totalHeld: sum((row) => row.totalHeld),
    accountsHolding: accounts.filter((row) => row.totalHeld !== 0).length,
  };
}

/** What the card's `client-trust-balances-` read answers: each client's result by id. */
export function balancesOf(...balances: ClientTrustBalances[]) {
  return Object.fromEntries(
    balances.map((data) => [data.clientId, { state: "ok" as const, data }])
  );
}

/** One client's money on the matter on one account. */
export function matterRow(
  account: TrustAccount,
  client: { id: string; name: string },
  generalBalance: number,
  investedBalance = 0
): MatterAccountBalance {
  return {
    trustAccountId: account.id,
    accountName: account.accountName,
    accountNumberLast4: account.accountNumberLast4,
    clientId: client.id,
    clientName: client.name,
    generalBalance,
    investedBalance,
    totalHeld: generalBalance + investedBalance,
  };
}

export function matterBalance(matterId: string, accounts: MatterAccountBalance[]) {
  return {
    state: "ok" as const,
    data: {
      matterId,
      balance: accounts.reduce((total, row) => total + row.totalHeld, 0),
      currency: "ZAR",
      accounts,
    },
  };
}

/** As a text matcher sees it: the no-break spaces are spaces. */
export function rand(amount: number): string {
  return formatCurrency(amount, "ZAR").replace(/\s/g, " ");
}
