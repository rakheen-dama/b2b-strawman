import { describe, it, expect, vi, beforeEach, afterEach } from "vitest";
import { cleanup, render, fireEvent } from "@testing-library/react";

vi.mock("server-only", () => ({}));
vi.mock("next/cache", () => ({ revalidatePath: vi.fn() }));

const mockApiGet = vi.fn();
vi.mock("@/lib/api", () => ({
  api: { get: (...a: unknown[]) => mockApiGet(...a), post: vi.fn() },
  ApiError: class ApiError extends Error {},
}));

const mockPush = vi.fn();
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: mockPush, refresh: vi.fn() }),
}));

import { fetchTransactions } from "@/app/(app)/org/[slug]/trust-accounting/transactions/actions";
import { TransactionFilters } from "@/components/trust/transaction-filters";
import { announceAccountSwitch } from "@/lib/trust/account-switch-event";

describe("F-646E-2 transaction filters reach the request", () => {
  beforeEach(() => {
    mockApiGet.mockReset();
    mockPush.mockReset();
    mockApiGet.mockResolvedValue({
      content: [],
      page: { totalElements: 0, totalPages: 0, size: 20, number: 0 },
    });
  });
  afterEach(() => cleanup());

  it("sends dateFrom, dateTo, clientId and matterId to the list endpoint", async () => {
    await fetchTransactions("acc-1", {
      dateFrom: "2026-04-01",
      dateTo: "2026-04-30",
      customerId: "c-1",
      projectId: "m-1",
    });
    const url = new URL(mockApiGet.mock.calls[0][0] as string, "http://x");
    expect(url.pathname).toBe("/api/trust-accounts/acc-1/transactions");
    expect(url.searchParams.get("dateFrom")).toBe("2026-04-01");
    expect(url.searchParams.get("dateTo")).toBe("2026-04-30");
    expect(url.searchParams.get("clientId")).toBe("c-1");
    expect(url.searchParams.get("matterId")).toBe("m-1");
  });

  it("omits a cleared filter from the request", async () => {
    await fetchTransactions("acc-1", { dateFrom: undefined, customerId: "" });
    const url = new URL(mockApiGet.mock.calls[0][0] as string, "http://x");
    expect(url.searchParams.has("dateFrom")).toBe(false);
    expect(url.searchParams.has("clientId")).toBe(false);
  });

  it("clearing a date drops it from the page URL and keeps the others", () => {
    render(
      <TransactionFilters
        slug="acme"
        search={{ dateFrom: "2026-04-01", dateTo: "2026-04-30", status: "RECORDED" }}
      />
    );
    fireEvent.change(document.getElementById("filter-dateFrom")!, { target: { value: "" } });
    const pushed = mockPush.mock.calls[0][0] as string;
    expect(pushed).not.toContain("dateFrom");
    expect(pushed).toContain("dateTo=2026-04-30");
    expect(pushed).toContain("status=RECORDED");
  });

  it("a filter change keeps the account and the closed toggle and drops the page (679B)", () => {
    render(
      <TransactionFilters slug="acme" search={{ account: "acc-b", closed: "1", page: "3" }} />
    );
    fireEvent.change(document.getElementById("filter-dateTo")!, {
      target: { value: "2026-04-30" },
    });
    expect(mockPush.mock.calls).toEqual([
      ["/org/acme/trust-accounting/transactions?account=acc-b&closed=1&dateTo=2026-04-30"],
    ]);
  });

  it("a typed id is sent after half a second, and never after the filters are gone (679B)", () => {
    vi.useFakeTimers();
    const filters = (account: string) => (
      <TransactionFilters key={account} slug="acme" search={{ account }} />
    );
    const type = (value: string) =>
      fireEvent.change(document.getElementById("filter-customerId")!, { target: { value } });
    const { rerender } = render(filters("acc-a"));
    type("c-1");
    vi.advanceTimersByTime(500);
    expect(mockPush.mock.calls).toEqual([
      ["/org/acme/trust-accounting/transactions?account=acc-a&customerId=c-1"],
    ]);

    type("c-2");
    rerender(filters("acc-b"));
    vi.advanceTimersByTime(1000);
    expect(mockPush).toHaveBeenCalledTimes(1);
    vi.useRealTimers();
  });

  it("a switch of account that has started drops what is still being typed (679B)", () => {
    vi.useFakeTimers();
    render(<TransactionFilters slug="acme" search={{ account: "acc-a" }} />);
    fireEvent.change(document.getElementById("filter-projectId")!, { target: { value: "m-1" } });
    announceAccountSwitch();
    // The other account is slow: these filters are still on screen, with the same query
    vi.advanceTimersByTime(5000);
    expect(mockPush).not.toHaveBeenCalled();
    vi.useRealTimers();
  });

  it("both ids typed within half a second are sent, together (679B)", () => {
    vi.useFakeTimers();
    render(<TransactionFilters slug="acme" search={{ account: "acc-a" }} />);
    fireEvent.change(document.getElementById("filter-customerId")!, { target: { value: "c-1" } });
    vi.advanceTimersByTime(200);
    fireEvent.change(document.getElementById("filter-projectId")!, { target: { value: "m-1" } });
    vi.advanceTimersByTime(500);
    expect(mockPush.mock.calls).toEqual([
      ["/org/acme/trust-accounting/transactions?account=acc-a&customerId=c-1&projectId=m-1"],
    ]);
    vi.useRealTimers();
  });

  it("a date picked right after typing sends both, once (679B)", () => {
    vi.useFakeTimers();
    render(<TransactionFilters slug="acme" search={{ account: "acc-a" }} />);
    fireEvent.change(document.getElementById("filter-customerId")!, { target: { value: "c-1" } });
    fireEvent.change(document.getElementById("filter-dateTo")!, {
      target: { value: "2026-04-30" },
    });
    vi.advanceTimersByTime(1000);
    expect(mockPush.mock.calls).toEqual([
      ["/org/acme/trust-accounting/transactions?account=acc-a&customerId=c-1&dateTo=2026-04-30"],
    ]);
    vi.useRealTimers();
  });

  it("a type chosen right after typing keeps the typed id (OBS G-1, 679B)", () => {
    vi.useFakeTimers();
    const { rerender } = render(<TransactionFilters slug="acme" search={{ account: "acc-a" }} />);
    const field = document.getElementById("filter-customerId")!;
    fireEvent.change(field, { target: { value: "c-1" } });
    fireEvent.blur(field);
    // The pill's page arrives before the id is sent: same account, same filters
    rerender(<TransactionFilters slug="acme" search={{ account: "acc-a", type: "DEPOSIT" }} />);
    vi.advanceTimersByTime(500);
    expect(mockPush.mock.calls).toEqual([
      ["/org/acme/trust-accounting/transactions?account=acc-a&type=DEPOSIT&customerId=c-1"],
    ]);
    vi.useRealTimers();
  });
});
