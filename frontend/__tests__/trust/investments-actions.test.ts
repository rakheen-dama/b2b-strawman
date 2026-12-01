import { beforeEach, describe, expect, it, vi } from "vitest";

vi.mock("server-only", () => ({}));

const { mockGet } = vi.hoisted(() => ({ mockGet: vi.fn() }));
vi.mock("@/lib/api", () => ({ api: { get: (...args: unknown[]) => mockGet(...args) } }));

import {
  fetchFirmInvestments,
  fetchInvestments,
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
