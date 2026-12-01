import { describe, it, expect, vi, beforeEach } from "vitest";

// D-133 (after D-131): the trust dashboard's "Active Clients" figure is the number of distinct
// clients holding money in trust on any of the firm's trust accounts — a general balance or s86(4)
// invested money on at least one account (the D-126 rule per account), each client counted once.
// The server computes it (`GET /api/trust-active-clients`); the dashboard reads that figure instead
// of one account's `nonZeroOnly` count.
vi.mock("server-only", () => ({}));

const mockGet = vi.fn();
vi.mock("@/lib/api", () => ({
  api: { get: (...args: unknown[]) => mockGet(...args), post: vi.fn() },
}));

import {
  fetchDashboardData,
  fetchFirmPendingApprovals,
} from "@/app/(app)/org/[slug]/trust-accounting/actions";
import { ApiError } from "@/lib/api/client";

interface FakeLedger {
  clientId: string;
  clientName: string;
  balance: number;
  investedBalance: number;
}

function ledger(clientId: string, balance: number, investedBalance = 0): FakeLedger {
  return { clientId, clientName: `Client ${clientId}`, balance, investedBalance };
}

const holdsMoney = (l: FakeLedger) => l.balance !== 0 || l.investedBalance !== 0;

/**
 * A fake of the backend for a firm with several trust accounts: `/client-ledgers` pages and filters
 * one account's ledgers the way `ClientLedgerController` does (nonZeroOnly = general ≠ 0 OR
 * invested ≠ 0, D-126); `/api/trust-active-clients` returns the distinct clients holding money on
 * any account (D-133). Cashbook and transactions are per account. Any other read fails, as it would
 * fail the dashboard: nothing is read here that no figure uses (680A).
 */
function serveFirm(accounts: Record<string, FakeLedger[]>) {
  mockGet.mockImplementation(async (url: string) => {
    const [path, qs] = url.split("?");
    const q = new URLSearchParams(qs ?? "");
    if (path === "/api/trust-active-clients") {
      const active = new Set(
        Object.values(accounts)
          .flat()
          .filter(holdsMoney)
          .map((l) => l.clientId)
      );
      return { activeClients: active.size };
    }
    const m = path.match(/^\/api\/trust-accounts\/([^/]+)\/(.+)$/);
    if (!m || !(m[1] in accounts)) throw new Error(`unexpected GET ${url}`);
    const [, accountId, rest] = m;
    const ledgers = accounts[accountId];
    if (rest === "cashbook-balance") {
      return { balance: ledgers.reduce((sum, l) => sum + l.balance, 0) };
    }
    if (rest === "transactions") {
      return { content: [], page: { totalElements: 0, totalPages: 0, size: 10, number: 0 } };
    }
    if (rest === "client-ledgers") {
      const rows = q.get("nonZeroOnly") === "true" ? ledgers.filter(holdsMoney) : ledgers;
      const size = Number(q.get("size") ?? "20");
      const number = Number(q.get("page") ?? "0");
      return {
        content: rows.slice(number * size, (number + 1) * size),
        page: {
          totalElements: rows.length,
          totalPages: Math.ceil(rows.length / size),
          size,
          number,
        },
      };
    }
    throw new Error(`unexpected GET ${url}`);
  });
}

function requestedPaths(): string[] {
  return mockGet.mock.calls.map((c) => (c[0] as string).split("?")[0]);
}

describe("fetchDashboardData — Active Clients across every trust account (D-133)", () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it("counts a client whose money is only on a second trust account", async () => {
    serveFirm({
      "acc-1": [ledger("plain", 1000), ledger("settled", 0)],
      "acc-2": [ledger("only-second", 2500)],
    });

    const data = await fetchDashboardData("acc-1");

    expect(data.activeClients).toBe(2);
  });

  it("counts a client with money on two accounts once, and s86(4) holders (D-126)", async () => {
    serveFirm({
      "acc-1": [ledger("both", 500), ledger("settled", 0)],
      "acc-2": [
        ledger("both", 700),
        ledger("holder", 0, 20000), // general R0 on its funding account, R20 000 invested
        ledger("only-second", 100),
      ],
      "inv-1": [], // the investment account: nothing is placed from it
    });

    const data = await fetchDashboardData("acc-1");

    expect(data.activeClients).toBe(3);
  });

  it("reads the firm-wide figure from the server once, not one account's client ledgers", async () => {
    serveFirm({ "acc-1": [ledger("plain", 1000)], "acc-2": [ledger("other", 1)] });

    await fetchDashboardData("acc-1");

    const paths = requestedPaths();
    expect(paths.filter((p) => p === "/api/trust-active-clients")).toHaveLength(1);
    expect(paths.filter((p) => p.endsWith("/client-ledgers"))).toHaveLength(0);
  });

  it("reads 0 when no client holds money on any trust account", async () => {
    serveFirm({ "acc-1": [ledger("settled", 0)], "acc-2": [] });

    const data = await fetchDashboardData("acc-1");

    expect(data.activeClients).toBe(0);
  });

  it("keeps the other figures on the account the dashboard shows", async () => {
    serveFirm({ "acc-1": [ledger("plain", 1000)], "acc-2": [ledger("other", 31000)] });

    const data = await fetchDashboardData("acc-1");

    expect(data.totalBalance).toBe(1000);
    expect(data.recentTransactions).toEqual([]);
    expect(data).not.toHaveProperty("alerts");
    // The Pending Approvals tile reads the trust position, so no read of the account's list here
    expect(data).not.toHaveProperty("pendingApprovals");
    expect(requestedPaths().sort()).toEqual([
      "/api/trust-accounts/acc-1/cashbook-balance",
      "/api/trust-accounts/acc-1/transactions",
      "/api/trust-active-clients",
    ]);
  });
});

describe("fetchFirmPendingApprovals — every account's (680A)", () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.spyOn(console, "error").mockImplementation(() => {});
  });

  it.each([
    [undefined, "/api/trust-pending-approvals?page=0&size=20"],
    [{ size: 100 }, "/api/trust-pending-approvals?page=0&size=100"],
    [{ page: 2, size: 20 }, "/api/trust-pending-approvals?page=2&size=20"],
  ])("%j reads %s", async (options, url) => {
    const page = { content: [], page: { totalElements: 0, totalPages: 0, size: 20, number: 0 } };
    mockGet.mockResolvedValue(page);
    expect(await fetchFirmPendingApprovals(options)).toEqual({ state: "ok", data: page });
    expect(mockGet.mock.calls).toEqual([[url]]);
  });

  it.each([
    [403, "absent"],
    [404, "absent"],
    [500, "error"],
  ])("a %i is %s", async (status, state) => {
    mockGet.mockRejectedValue(new ApiError(status, "no"));
    expect(await fetchFirmPendingApprovals()).toEqual({ state });
  });
});
