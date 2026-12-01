import type React from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { cleanup, render, screen, within } from "@testing-library/react";

// Phase 95 680A: Trust › Awaiting approval, every account's (no account in view).

vi.mock("server-only", () => ({}));

const mockFetch = vi.hoisted(() => vi.fn());
vi.mock("@/app/(app)/org/[slug]/trust-accounting/actions", () => ({
  fetchFirmPendingApprovals: (...args: unknown[]) => mockFetch(...args),
}));
vi.mock("@/app/(app)/org/[slug]/trust-accounting/transactions/actions", () => ({
  approveTransaction: vi.fn(),
  rejectTransaction: vi.fn(),
}));

const mockSettings = vi.hoisted(() => vi.fn());
vi.mock("@/lib/api/settings", () => ({ getOrgSettings: () => mockSettings() }));
const mockCapabilities = vi.hoisted(() => vi.fn());
vi.mock("@/lib/api/capabilities", () => ({ fetchMyCapabilities: () => mockCapabilities() }));

vi.mock("next/navigation", () => ({
  redirect: (href: string) => {
    throw new Error(`NEXT_REDIRECT ${href}`);
  },
  notFound: () => {
    throw new Error("NEXT_NOT_FOUND");
  },
  useRouter: () => ({ push: vi.fn(), refresh: vi.fn(), replace: vi.fn(), prefetch: vi.fn() }),
}));
vi.mock("sonner", () => ({ toast: { success: vi.fn(), error: vi.fn() } }));

// What the server page hands the client table (RSC boundary): captured, still rendered
const tableProps = vi.hoisted(() => [] as Record<string, unknown>[]);
vi.mock("@/components/trust/PendingApprovalsTable", async (importOriginal) => {
  const actual = await importOriginal<typeof import("@/components/trust/PendingApprovalsTable")>();
  return {
    ...actual,
    PendingApprovalsTable: (props: React.ComponentProps<typeof actual.PendingApprovalsTable>) => {
      tableProps.push(props as unknown as Record<string, unknown>);
      return <actual.PendingApprovalsTable {...props} />;
    },
  };
});

import ApprovalsPage from "@/app/(app)/org/[slug]/trust-accounting/approvals/page";
import { pendingApproval, pendingPage } from "../helpers/pending-approvals";
import { unserializableProps } from "../helpers/rsc-props";
import { A, B, X } from "../helpers/trust-accounts";

const PAGE = "/org/acme/trust-accounting/approvals";

async function renderPage(search: Record<string, string | string[]> = {}) {
  return render(
    await ApprovalsPage({
      params: Promise.resolve({ slug: "acme" }),
      searchParams: Promise.resolve(search),
    })
  );
}

describe("Awaiting approval page (680A)", () => {
  beforeEach(() => {
    mockSettings.mockResolvedValue({
      enabledModules: ["trust_accounting"],
      defaultCurrency: "ZAR",
    });
    mockCapabilities.mockResolvedValue({
      capabilities: [],
      isAdmin: true,
      isOwner: false,
      memberId: "member-alice",
    });
    mockFetch.mockResolvedValue({
      state: "ok",
      data: pendingPage([
        pendingApproval("pay-a", { account: A }),
        pendingApproval("pay-b", { account: B }),
        pendingApproval("pay-x", { account: X }),
      ]),
    });
  });

  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
    tableProps.length = 0;
  });

  it("lists every account's, under its title, with no account in view", async () => {
    await renderPage();

    expect(screen.getByRole("heading", { level: 1 })).toHaveTextContent(/^Awaiting approval$/);
    expect(mockFetch.mock.calls).toEqual([[{ page: 0, size: 20 }]]);
    for (const label of [
      "Main Trust · ••••7890",
      "Second Trust · ••••2222",
      "Old Trust · ••••5555",
    ]) {
      expect(screen.getByText(label)).toBeInTheDocument();
    }
    expect(screen.queryByTestId("trust-account-chip")).not.toBeInTheDocument();
    expect(screen.queryByTestId("trust-account-switcher")).not.toBeInTheDocument();
  });

  it("the viewer is the capabilities' member, who may not approve what they recorded", async () => {
    mockCapabilities.mockResolvedValue({
      capabilities: ["VIEW_TRUST", "APPROVE_TRUST_PAYMENT"],
      isAdmin: false,
      isOwner: false,
      memberId: "member-bob",
    });
    await renderPage();
    const row = within(screen.getByTestId("pending-approval-row-pay-b"));
    expect(row.getByRole("button", { name: "Approve" })).toBeDisabled();
    expect(row.getByRole("button", { name: "Reject" })).toBeEnabled();
  });

  it("a member with VIEW_TRUST only sees the rows and no buttons (X1)", async () => {
    mockCapabilities.mockResolvedValue({
      capabilities: ["VIEW_TRUST"],
      isAdmin: false,
      isOwner: false,
      memberId: "member-carol",
    });
    await renderPage();
    expect(screen.getByText("PAY-B")).toBeInTheDocument();
    expect(screen.queryByRole("button")).not.toBeInTheDocument();
  });

  it.each([
    ["the module off", () => mockSettings.mockResolvedValue({ enabledModules: [] })],
    ["settings that cannot be read", () => mockSettings.mockRejectedValue(new Error("boom"))],
    [
      "no VIEW_TRUST",
      () =>
        mockCapabilities.mockResolvedValue({
          capabilities: ["APPROVE_TRUST_PAYMENT"],
          isAdmin: false,
          isOwner: false,
          memberId: "m",
        }),
    ],
  ])("%s: not found, nothing read", async (_case, arrange) => {
    arrange();
    await expect(renderPage()).rejects.toThrow("NEXT_NOT_FOUND");
    expect(mockFetch).not.toHaveBeenCalled();
  });

  it("a read the server does not allow: not found", async () => {
    mockFetch.mockResolvedValue({ state: "absent" });
    await expect(renderPage()).rejects.toThrow("NEXT_NOT_FOUND");
  });

  it("a read that fails: says so", async () => {
    mockFetch.mockResolvedValue({ state: "error" });
    await renderPage();
    expect(
      screen.getByText("Unable to load what is awaiting approval. Please try again later.")
    ).toBeInTheDocument();
    expect(screen.queryByText("Nothing is awaiting approval.")).not.toBeInTheDocument();
  });

  it("nothing pending, on any page: the empty text", async () => {
    mockFetch.mockResolvedValue({ state: "ok", data: pendingPage([]) });
    await renderPage({ page: "3" });
    expect(screen.getByText("Nothing is awaiting approval.")).toBeInTheDocument();
  });

  it.each([
    ["1", 1],
    [["1", "2"], 1],
    ["-4", 0],
    ["x", 0],
  ])("?page=%s reads page %i", async (page, read) => {
    mockFetch.mockResolvedValue({
      state: "ok",
      data: pendingPage([pendingApproval("p")], { number: read, totalElements: 45 }),
    });
    await renderPage({ page });
    expect(mockFetch.mock.calls).toEqual([[{ page: read, size: 20 }]]);
    const hrefs = screen.getAllByRole("link").map((a) => a.getAttribute("href"));
    expect(hrefs).toContain(`${PAGE}?page=${read + 1}`);
  });

  it("past the end: the last page", async () => {
    mockFetch.mockResolvedValue({
      state: "ok",
      data: pendingPage([], { number: 2, totalElements: 40 }),
    });
    await expect(renderPage({ page: "2" })).rejects.toThrow(`NEXT_REDIRECT ${PAGE}?page=1`);
  });

  it("hands the client table plain data and no full account number (HB-10)", async () => {
    await renderPage({ page: "0" });
    expect(unserializableProps(tableProps[0], new Set(["empty"]))).toEqual([]);
    const payload = JSON.stringify({ ...tableProps[0], empty: undefined });
    expect(payload).not.toContain('accountNumber"');
    for (const { accountNumber } of [A, B, X]) expect(payload).not.toContain(accountNumber);
    expect(payload).toContain("2222");
  });
});
