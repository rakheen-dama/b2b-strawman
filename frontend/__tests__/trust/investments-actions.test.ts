import { beforeEach, describe, expect, it, vi } from "vitest";

vi.mock("server-only", () => ({}));

const { mockGet } = vi.hoisted(() => ({ mockGet: vi.fn() }));
vi.mock("@/lib/api", () => ({ api: { get: (...args: unknown[]) => mockGet(...args) } }));

import {
  fetchFirmInvestments,
  fetchInvestments,
  fetchUnmatchedCreditLines,
} from "@/app/(app)/org/[slug]/trust-accounting/investments/actions";

const PAGE = { content: [], page: { totalElements: 0, totalPages: 0, size: 100, number: 0 } };

describe("the investment register's reads (679A)", () => {
  beforeEach(() => {
    mockGet.mockReset();
    mockGet.mockResolvedValue(PAGE);
  });

  it("reads one page of one funding account", async () => {
    await expect(fetchInvestments("acc-b")).resolves.toBe(PAGE);
    expect(mockGet).toHaveBeenLastCalledWith(
      "/api/trust-accounts/acc-b/investments?page=0&size=100&sort=depositDate,desc"
    );
    await fetchInvestments("acc-b", { basis: "FIRM_DISCRETION", page: 2 });
    expect(mockGet).toHaveBeenLastCalledWith(
      "/api/trust-accounts/acc-b/investments?page=2&size=100&sort=depositDate,desc&investmentBasis=FIRM_DISCRETION"
    );
  });

  it("reads one page of the firm, in the server's own order", async () => {
    await expect(fetchFirmInvestments()).resolves.toBe(PAGE);
    expect(mockGet).toHaveBeenLastCalledWith("/api/trust-investments?page=0&size=100");
    await fetchFirmInvestments({ basis: "CLIENT_INSTRUCTION", page: 1 });
    expect(mockGet).toHaveBeenLastCalledWith(
      "/api/trust-investments?page=1&size=100&basis=CLIENT_INSTRUCTION"
    );
  });
});

describe("the Record interest picker's lines (FU-95-2c)", () => {
  const line = (id: string, date: string, amount: number, matchStatus = "UNMATCHED") => ({
    id,
    lineNumber: 1,
    transactionDate: date,
    amount,
    matchStatus,
  });
  const recon = (id: string, status: string, bankStatementId: string | null) => ({
    id,
    status,
    bankStatementId,
  });

  beforeEach(() => {
    mockGet.mockReset();
  });

  it("offers no line when no draft reconciliation uses a statement, and opens no statement", async () => {
    mockGet.mockResolvedValueOnce([
      recon("r-done", "COMPLETED", "s-reconciled"),
      recon("r-empty", "DRAFT", null),
    ]);

    await expect(fetchUnmatchedCreditLines("inv-acc")).resolves.toEqual({
      draftInUse: false,
      lines: [],
    });
    expect(mockGet).toHaveBeenCalledTimes(1);
    expect(mockGet).toHaveBeenCalledWith("/api/trust-accounts/inv-acc/reconciliations");
  });

  it("offers only the unmatched credits of the statements drafts use, newest first", async () => {
    mockGet.mockImplementation(async (url: string) => {
      if (url === "/api/trust-accounts/inv-acc/reconciliations") {
        return [
          recon("r-mar", "DRAFT", "s-draft"),
          recon("r-apr", "DRAFT", "s-draft"),
          recon("r-feb", "COMPLETED", "s-reconciled"),
        ];
      }
      if (url === "/api/bank-statements/s-draft") {
        return {
          id: "s-draft",
          lines: [
            line("credit-early", "2026-03-05", 95),
            line("debit", "2026-03-06", -1),
            line("recorded", "2026-03-07", 40, "RECORDED"),
            line("credit-late", "2026-03-20", 10),
          ],
        };
      }
      throw new Error(`unexpected read ${url}`);
    });

    const result = await fetchUnmatchedCreditLines("inv-acc");

    expect(result.draftInUse).toBe(true);
    expect(result.lines.map((l) => l.id)).toEqual(["credit-late", "credit-early"]);
    // The statement two drafts share is read once; a completed reconciliation's is never read
    expect(mockGet).toHaveBeenCalledTimes(2);
    expect(mockGet).not.toHaveBeenCalledWith("/api/bank-statements/s-reconciled");
  });
});
