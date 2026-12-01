import type React from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";

// Phase 95 679A: Trust › Investments on one funding account or "All banking accounts".

vi.mock("server-only", () => ({}));

const actions = vi.hoisted(() => ({
  fetchInvestments: vi.fn(),
  fetchFirmInvestments: vi.fn(),
  placeInvestment: vi.fn(),
}));
vi.mock("@/app/(app)/org/[slug]/trust-accounting/investments/actions", () => ({
  ...actions,
  recordInvestmentInterest: vi.fn(),
  fetchUnmatchedCreditLines: vi.fn(),
  withdrawInvestment: vi.fn(),
}));

const mockFetchTrustAccounts = vi.hoisted(() => vi.fn());
vi.mock("@/app/(app)/org/[slug]/trust-accounting/actions", () => ({
  fetchTrustAccounts: (...args: unknown[]) => mockFetchTrustAccounts(...args),
  createTrustAccount: vi.fn(),
}));

vi.mock("@/lib/api/settings", () => ({
  getOrgSettings: vi.fn().mockResolvedValue({
    enabledModules: ["trust_accounting"],
    defaultCurrency: "ZAR",
  }),
}));

const mockCapabilities = vi.hoisted(() => vi.fn());
vi.mock("@/lib/api/capabilities", () => ({ fetchMyCapabilities: () => mockCapabilities() }));

const nav = vi.hoisted(() => ({ replace: vi.fn(), params: new URLSearchParams() }));
vi.mock("next/navigation", () => ({
  notFound: () => {
    throw new Error("NEXT_NOT_FOUND");
  },
  useRouter: () => ({ push: vi.fn(), refresh: vi.fn(), replace: nav.replace, prefetch: vi.fn() }),
  usePathname: () => "/org/acme/trust-accounting/investments",
  useSearchParams: () => nav.params,
}));

// The client component the server page feeds (RSC boundary): captured, still rendered
const clientProps = vi.hoisted(() => [] as Record<string, unknown>[]);
vi.mock("@/components/trust/TrustAccountSwitcher", async (importOriginal) => {
  const actual = await importOriginal<typeof import("@/components/trust/TrustAccountSwitcher")>();
  return {
    ...actual,
    TrustAccountSwitcher: (props: React.ComponentProps<typeof actual.TrustAccountSwitcher>) => {
      clientProps.push(props as unknown as Record<string, unknown>);
      return <actual.TrustAccountSwitcher {...props} />;
    },
  };
});
vi.mock("@/components/trust/investments-data-table", async (importOriginal) => {
  const actual = await importOriginal<typeof import("@/components/trust/investments-data-table")>();
  return {
    ...actual,
    InvestmentsDataTable: (props: React.ComponentProps<typeof actual.InvestmentsDataTable>) => {
      clientProps.push(props as unknown as Record<string, unknown>);
      return <actual.InvestmentsDataTable {...props} />;
    },
  };
});

import InvestmentsPage from "@/app/(app)/org/[slug]/trust-accounting/investments/page";
import type { TrustInvestment } from "@/lib/types/trust";
import { unserializableProps } from "../helpers/rsc-props";
import { A, B, I, X, trustAccount } from "../helpers/trust-accounts";

const CALL_ACCOUNT = "f1f1f1f1-0000-4000-8000-000000000001";
const CALL = trustAccount(CALL_ACCOUNT, {
  accountName: "Call Account",
  accountType: "INVESTMENT",
  investmentBasis: "FIRM_DISCRETION",
  section: "S86_3",
});

function investment(id: string, trustAccountId: string): TrustInvestment {
  return {
    id,
    trustAccountId,
    investmentAccountId: CALL_ACCOUNT,
    investmentAccountName: "Call Account",
    clientId: null,
    clientName: null,
    matterId: null,
    institution: "FNB",
    accountNumber: "INV-1",
    principal: 100,
    interestRate: 0.07,
    depositDate: "2026-03-01",
    maturityDate: null,
    grossInterest: 0,
    fundShare: 0,
    netInterest: 0,
    balance: 100,
    status: "ACTIVE",
    awaitingApproval: false,
    withdrawalDate: null,
    withdrawalAmount: null,
    depositTransactionId: "t",
    withdrawalTransactionId: null,
    notes: null,
    investmentBasis: "FIRM_DISCRETION",
    createdAt: "2026-03-01T09:00:00Z",
    updatedAt: "2026-03-01T09:00:00Z",
  };
}

function pageOf(
  rows: TrustInvestment[],
  page: Partial<{ totalElements: number; totalPages: number }> = {}
) {
  return {
    content: rows,
    page: { totalElements: rows.length, totalPages: 1, size: 20, number: 0, ...page },
  };
}

async function renderPage(search: Record<string, string> = {}) {
  nav.params = new URLSearchParams(search);
  render(
    await InvestmentsPage({
      params: Promise.resolve({ slug: "acme" }),
      searchParams: Promise.resolve(search),
    })
  );
}

/** Fills the open Place dialog (a section 86(3) placement) and submits it. */
async function fillAndSubmitPlacement(user: ReturnType<typeof userEvent.setup>) {
  const dialog = within(await screen.findByTestId("place-investment-dialog"));
  await user.click(dialog.getByTestId("investment-account-select"));
  await user.click(screen.getByRole("option", { name: /Call Account/ }));
  fireEvent.change(dialog.getByPlaceholderText("e.g. FNB Money Market"), {
    target: { value: "FNB" },
  });
  fireEvent.change(dialog.getByPlaceholderText("Investment account number"), {
    target: { value: "INV-9" },
  });
  fireEvent.change(dialog.getByLabelText("Principal"), { target: { value: "100" } });
  fireEvent.change(dialog.getByLabelText("Interest Rate %"), { target: { value: "7" } });
  fireEvent.submit(dialog.getByLabelText("Principal").closest("form")!);
}

const chip = () => screen.getByTestId("trust-account-chip");
const switcher = () => screen.getByRole("combobox", { name: "Trust account" });

describe("Investments — the funding account in view (679A)", () => {
  beforeEach(() => {
    mockFetchTrustAccounts.mockResolvedValue([A, B, I, CALL, X]);
    mockCapabilities.mockResolvedValue({
      capabilities: ["VIEW_TRUST", "MANAGE_TRUST"],
      isAdmin: false,
      isOwner: false,
    });
    actions.fetchInvestments.mockResolvedValue(pageOf([investment("inv-a", "acc-a")]));
    actions.fetchFirmInvestments.mockResolvedValue(
      pageOf([investment("inv-a", "acc-a"), investment("inv-b", "acc-b")])
    );
  });

  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
    clientProps.length = 0;
    nav.params = new URLSearchParams();
  });

  it("opens on the default account's investments, without a Funding account column", async () => {
    await renderPage();

    expect(mockFetchTrustAccounts).toHaveBeenCalledWith({ includeClosed: true });
    expect(actions.fetchInvestments.mock.calls).toEqual([["acc-a", { basis: undefined, page: 0 }]]);
    expect(actions.fetchFirmInvestments).not.toHaveBeenCalled();
    expect(chip()).toHaveTextContent(/^Main Trust · ••••7890$/);
    expect(screen.queryByTestId("investment-funding-cell")).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Place Investment" })).toBeInTheDocument();
    expect(screen.queryByTestId("place-investment-menu")).not.toBeInTheDocument();
  });

  it("?account= reads that account's, with the basis and the page", async () => {
    await renderPage({ account: "acc-b", page: "2", investmentBasis: "FIRM_DISCRETION" });

    expect(actions.fetchInvestments.mock.calls).toEqual([
      ["acc-b", { basis: "FIRM_DISCRETION", page: 2 }],
    ]);
    expect(chip()).toHaveTextContent("Second Trust · ••••2222");
  });

  it.each([["abc"], ["-1"], [""]])("page=%s reads the first page", async (page) => {
    await renderPage({ page });
    expect(actions.fetchInvestments).toHaveBeenCalledWith("acc-a", { basis: undefined, page: 0 });
  });

  it("All banking accounts: one list of the firm's, each row naming its funding account", async () => {
    await renderPage({ account: "all", investmentBasis: "FIRM_DISCRETION", page: "1" });

    expect(actions.fetchFirmInvestments.mock.calls).toEqual([
      [{ basis: "FIRM_DISCRETION", page: 1 }],
    ]);
    expect(actions.fetchInvestments).not.toHaveBeenCalled();
    expect(chip()).toHaveTextContent(/^All banking accounts$/);
    expect(switcher()).toHaveTextContent("All banking accounts");
    expect(screen.getAllByTestId("investment-funding-cell").map((c) => c.textContent)).toEqual([
      "Main Trust · ••••7890",
      "Second Trust · ••••2222",
    ]);
  });

  it("names the funding account of a closed account's investment too", async () => {
    actions.fetchFirmInvestments.mockResolvedValue(pageOf([investment("inv-x", "acc-x")]));
    await renderPage({ account: "all" });
    expect(screen.getByTestId("investment-funding-cell")).toHaveTextContent("Old Trust · ••••5555");
  });

  it("counts every page and keeps the account and basis in the pager", async () => {
    actions.fetchFirmInvestments.mockResolvedValue(
      pageOf([investment("inv-a", "acc-a")], { totalElements: 23, totalPages: 2 })
    );
    await renderPage({ account: "all", investmentBasis: "FIRM_DISCRETION" });

    expect(screen.getByText("23 investments found")).toBeInTheDocument();
    expect(screen.getAllByRole("link").map((a) => a.getAttribute("href"))).toContain(
      "/org/acme/trust-accounting/investments?account=all&investmentBasis=FIRM_DISCRETION&page=1"
    );
  });

  it("in All, Place asks for an open banking account first and places from it", async () => {
    const user = userEvent.setup();
    actions.placeInvestment.mockResolvedValue({ success: true });
    await renderPage({ account: "all" });

    await user.click(screen.getByTestId("place-investment-menu"));
    const menu = await screen.findByRole("menu");
    expect(within(menu).getByText("Trust account")).toBeInTheDocument();
    expect(
      within(menu)
        .getAllByRole("menuitem")
        .map((m) => m.textContent)
    ).toEqual(["Main Trust · ••••7890", "Second Trust · ••••2222"]);
    expect(screen.queryByTestId("place-investment-dialog")).not.toBeInTheDocument();
    await user.click(within(menu).getByRole("menuitem", { name: /Second Trust/ }));

    await fillAndSubmitPlacement(user);
    await waitFor(() => expect(actions.placeInvestment).toHaveBeenCalledTimes(1));
    expect(actions.placeInvestment.mock.calls[0][0]).toBe("acc-b");
  });

  it("on one account, Place opens the dialog for that account", async () => {
    const user = userEvent.setup();
    actions.placeInvestment.mockResolvedValue({ success: true });
    await renderPage({ account: "acc-b" });
    expect(screen.queryByTestId("place-investment-dialog")).not.toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Place Investment" }));
    await fillAndSubmitPlacement(user);
    await waitFor(() => expect(actions.placeInvestment).toHaveBeenCalledTimes(1));
    expect(actions.placeInvestment.mock.calls[0][0]).toBe("acc-b");
  });

  it("an investment account's id opens the default with a notice", async () => {
    await renderPage({ account: "acc-i" });

    expect(screen.getByTestId("trust-account-notice")).toHaveTextContent(
      "That trust account isn't available here. Showing Main Trust · ••••7890."
    );
    expect(actions.fetchInvestments).toHaveBeenCalledWith("acc-a", expect.anything());
  });

  it("a closed account is read-only: its list, a notice, no Place and no row actions", async () => {
    actions.fetchInvestments.mockResolvedValue(pageOf([investment("inv-x", "acc-x")]));
    await renderPage({ account: "acc-x" });

    expect(actions.fetchInvestments).toHaveBeenCalledWith("acc-x", expect.anything());
    expect(screen.getByTestId("trust-account-notice")).toHaveTextContent(
      "Old Trust · ••••5555 is closed. Its history is read-only."
    );
    expect(screen.queryByRole("button", { name: "Place Investment" })).not.toBeInTheDocument();
    const row = screen.getByTestId("investment-row-inv-x");
    expect(within(row).queryByRole("button")).not.toBeInTheDocument();
  });

  it.each([["acc-b"], ["all"]])(
    "without MANAGE_TRUST nothing can be placed (%s)",
    async (account) => {
      mockCapabilities.mockResolvedValue({
        capabilities: ["VIEW_TRUST"],
        isAdmin: false,
        isOwner: false,
      });
      await renderPage({ account });

      expect(screen.queryByRole("button", { name: "Place Investment" })).not.toBeInTheDocument();
      expect(screen.queryByRole("button", { name: "Withdraw" })).not.toBeInTheDocument();
      expect(screen.getByTestId("investments-table")).toBeInTheDocument();
    }
  );

  it("no open banking account: the empty state, nothing read", async () => {
    mockFetchTrustAccounts.mockResolvedValue([I]);
    await renderPage();

    expect(
      screen.getByRole("heading", { name: "No open trust banking account" })
    ).toBeInTheDocument();
    expect(screen.queryByTestId("trust-account-chip")).not.toBeInTheDocument();
    expect(actions.fetchInvestments).not.toHaveBeenCalled();
    expect(actions.fetchFirmInvestments).not.toHaveBeenCalled();
  });

  it("All with no open banking account reads the list but offers no Place", async () => {
    mockFetchTrustAccounts.mockResolvedValue([I, X]);
    await renderPage({ account: "all" });

    expect(actions.fetchFirmInvestments).toHaveBeenCalledTimes(1);
    expect(screen.queryByRole("button", { name: "Place Investment" })).not.toBeInTheDocument();
  });

  it.each([["accounts"], ["investments"]])(
    "shows the error card when the %s cannot be read",
    async (what) => {
      if (what === "accounts") mockFetchTrustAccounts.mockRejectedValue(new Error("boom"));
      else actions.fetchInvestments.mockRejectedValue(new Error("boom"));
      await renderPage();

      expect(
        screen.getByText("Unable to load investment data. Please try again later.")
      ).toBeInTheDocument();
      expect(screen.queryByText("No open trust banking account")).not.toBeInTheDocument();
      expect(screen.queryByTestId("investments-table")).not.toBeInTheDocument();
    }
  );

  it("the basis filter keeps the account and starts at the first page", async () => {
    const user = userEvent.setup();
    await renderPage({ account: "all", page: "1" });

    await user.click(screen.getByTestId("investment-basis-filter"));
    await user.click(screen.getByRole("option", { name: "Firm Discretion" }));
    expect(nav.replace).toHaveBeenCalledWith(
      "/org/acme/trust-accounting/investments?account=all&investmentBasis=FIRM_DISCRETION"
    );
  });

  it("switching the account drops the page and keeps the basis", async () => {
    const user = userEvent.setup();
    await renderPage({ account: "all", investmentBasis: "FIRM_DISCRETION", page: "1" });

    await user.click(switcher());
    await user.click(await screen.findByRole("option", { name: /Second Trust/ }));
    expect(nav.replace).toHaveBeenCalledWith(
      "/org/acme/trust-accounting/investments?account=acc-b&investmentBasis=FIRM_DISCRETION",
      { scroll: false }
    );
  });

  it("hands the client components plain data, no full account number in the new ones (HB-10)", async () => {
    await renderPage({ account: "all", closed: "1" });

    expect(clientProps).toHaveLength(2);
    const [first, second] = clientProps;
    expect(unserializableProps(first, new Set())).toEqual([]);
    expect(unserializableProps(second, new Set(["toolbar", "empty"]))).toEqual([]);
    const payload = JSON.stringify([first.resolved, second.fundingLabels]);
    expect(payload).toContain("7890");
    for (const { accountNumber } of [A, B, I, CALL, X]) {
      expect(payload).not.toContain(accountNumber);
    }
  });
});
