import type React from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { act, cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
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
  redirect: (href: string) => {
    throw new Error(`NEXT_REDIRECT ${href}`);
  },
  notFound: () => {
    throw new Error("NEXT_NOT_FOUND");
  },
  useRouter: () => ({ push: vi.fn(), refresh: vi.fn(), replace: nav.replace, prefetch: vi.fn() }),
  usePathname: () => "/org/acme/trust-accounting/investments",
  useSearchParams: () => nav.params,
}));

// The client components the server page feeds (RSC boundary): captured, still rendered
const clientProps = vi.hoisted(() => ({
  switcher: [] as Record<string, unknown>[],
  table: [] as Record<string, unknown>[],
  place: [] as Record<string, unknown>[],
}));
vi.mock("@/components/trust/TrustAccountSwitcher", async (importOriginal) => {
  const actual = await importOriginal<typeof import("@/components/trust/TrustAccountSwitcher")>();
  return {
    ...actual,
    TrustAccountSwitcher: (props: React.ComponentProps<typeof actual.TrustAccountSwitcher>) => {
      clientProps.switcher.push(props as unknown as Record<string, unknown>);
      return <actual.TrustAccountSwitcher {...props} />;
    },
  };
});
vi.mock("@/components/trust/investments-data-table", async (importOriginal) => {
  const actual = await importOriginal<typeof import("@/components/trust/investments-data-table")>();
  return {
    ...actual,
    InvestmentsDataTable: (props: React.ComponentProps<typeof actual.InvestmentsDataTable>) => {
      clientProps.table.push(props as unknown as Record<string, unknown>);
      return <actual.InvestmentsDataTable {...props} />;
    },
  };
});
vi.mock(
  "@/app/(app)/org/[slug]/trust-accounting/investments/InvestmentPageClient",
  async (importOriginal) => {
    const actual =
      await importOriginal<
        typeof import("@/app/(app)/org/[slug]/trust-accounting/investments/InvestmentPageClient")
      >();
    return {
      ...actual,
      InvestmentPageClient: (props: React.ComponentProps<typeof actual.InvestmentPageClient>) => {
        if (props.variant === "place") {
          clientProps.place.push(props as unknown as Record<string, unknown>);
        }
        return <actual.InvestmentPageClient {...props} />;
      },
    };
  }
);

import InvestmentsPage from "@/app/(app)/org/[slug]/trust-accounting/investments/page";
import { InvestmentPageClient } from "@/app/(app)/org/[slug]/trust-accounting/investments/InvestmentPageClient";
import type { TrustInvestment } from "@/lib/types/trust";
import type { PostingAccount } from "@/lib/trust/resolve-trust-account";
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
    accountNumberLast4: null,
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
    page: { totalElements: rows.length, totalPages: 1, size: 100, number: 0, ...page },
  };
}

type Search = Record<string, string | string[]>;

function pageElement(search: Search = {}) {
  nav.params = new URLSearchParams(
    Object.entries(search).flatMap(([key, value]) => [value].flat().map((v) => [key, v]))
  );
  return InvestmentsPage({
    params: Promise.resolve({ slug: "acme" }),
    searchParams: Promise.resolve(search as Record<string, string>),
  });
}

async function renderPage(search: Search = {}) {
  return render(await pageElement(search));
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
    for (const props of Object.values(clientProps)) props.length = 0;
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
    actions.fetchInvestments.mockResolvedValue(
      pageOf([investment("inv-b", "acc-b")], { totalElements: 201, totalPages: 3 })
    );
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
    actions.fetchFirmInvestments.mockResolvedValue(
      pageOf([investment("inv-a", "acc-a"), investment("inv-b", "acc-b")], {
        totalElements: 102,
        totalPages: 2,
      })
    );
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

  // HB-4: the money would return to a closed account, which the server refuses
  it("All banking accounts: Withdraw on an open account's investment, none on a closed one's", async () => {
    actions.fetchFirmInvestments.mockResolvedValue(
      pageOf([
        investment("inv-a", "acc-a"),
        investment("inv-x", "acc-x"),
        { ...investment("inv-x4", "acc-x"), investmentBasis: "CLIENT_INSTRUCTION" },
      ])
    );
    await renderPage({ account: "all" });
    const buttons = (id: string) =>
      within(screen.getByTestId(`investment-row-${id}`))
        .queryAllByRole("button")
        .map((button) => button.textContent);
    expect(buttons("inv-a")).toEqual(["Withdraw"]);
    expect(buttons("inv-x")).toEqual([]);
    // Interest is entered on the investment account, which is open
    expect(buttons("inv-x4")).toEqual(["Record interest", "Interest entries"]);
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

  it("a repeated account keeps the one in view in the pager", async () => {
    actions.fetchFirmInvestments.mockResolvedValue(
      pageOf([investment("inv-a", "acc-a")], { totalElements: 123, totalPages: 2 })
    );
    await renderPage({ account: ["all", "acc-b"], investmentBasis: "FIRM_DISCRETION" });

    expect(chip()).toHaveTextContent(/^All banking accounts$/);
    expect(screen.getAllByRole("link").map((a) => a.getAttribute("href"))).toContain(
      "/org/acme/trust-accounting/investments?investmentBasis=FIRM_DISCRETION&account=all&page=1"
    );
  });

  it("the pager names the account in view when the URL does not", async () => {
    actions.fetchInvestments.mockResolvedValue(
      pageOf([investment("inv-a", "acc-a")], { totalElements: 123, totalPages: 2 })
    );
    await renderPage();

    expect(screen.getAllByRole("link").map((a) => a.getAttribute("href"))).toContain(
      "/org/acme/trust-accounting/investments?account=acc-a&page=1"
    );
  });

  it("a page past the end goes to the last one, keeping the account and the filter", async () => {
    actions.fetchFirmInvestments.mockResolvedValue(
      pageOf([], { totalElements: 123, totalPages: 2 })
    );
    await expect(
      pageElement({ account: "all", investmentBasis: "FIRM_DISCRETION", closed: "1", page: "99" })
    ).rejects.toThrow(
      "NEXT_REDIRECT /org/acme/trust-accounting/investments?account=all&investmentBasis=FIRM_DISCRETION&closed=1&page=1"
    );
  });

  it("a page past an empty register shows the empty state", async () => {
    actions.fetchInvestments.mockResolvedValue(pageOf([], { totalPages: 0 }));
    await renderPage({ page: "3" });
    expect(screen.getByTestId("empty-investments")).toBeInTheDocument();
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
    // F-679A-15: an unbroken name wraps inside the menu, the last four in view at 390 px
    expect(menu).toHaveClass("max-w-(--radix-dropdown-menu-content-available-width)");
    for (const item of within(menu).getAllByRole("menuitem")) {
      expect(item).toHaveClass("wrap-anywhere");
    }
    await user.click(within(menu).getByRole("menuitem", { name: /Second Trust/ }));
    expect(await screen.findByTestId("place-investment-dialog")).toHaveTextContent(
      "From: Second Trust · ••••2222"
    );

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

  it("another account in view closes the Place dialog opened on the one before", async () => {
    const user = userEvent.setup();
    const { rerender } = await renderPage({ account: "acc-a" });
    await user.click(screen.getByRole("button", { name: "Place Investment" }));
    expect(await screen.findByTestId("place-investment-dialog")).toBeInTheDocument();

    rerender(await pageElement({ account: "acc-b" }));

    expect(chip()).toHaveTextContent("Second Trust");
    expect(screen.queryByTestId("place-investment-dialog")).not.toBeInTheDocument();
  });

  it("a refresh on the same account keeps the Place dialog open", async () => {
    const user = userEvent.setup();
    const { rerender } = await renderPage({ account: "acc-a" });
    await user.click(screen.getByRole("button", { name: "Place Investment" }));
    rerender(await pageElement({ account: "acc-a" }));
    expect(await screen.findByTestId("place-investment-dialog")).toBeInTheDocument();
  });

  it("the dialog places from the account it was opened on, whatever the account becomes", async () => {
    const user = userEvent.setup();
    actions.placeInvestment.mockResolvedValue({ success: true });
    const place = (account: PostingAccount) => (
      <InvestmentPageClient account={account} variant="place" investmentAccounts={[CALL]} />
    );
    const { rerender } = render(place(A));
    await user.click(screen.getByRole("button", { name: "Place Investment" }));
    rerender(place(B));
    expect(await screen.findByTestId("place-investment-dialog")).toHaveTextContent(
      "From: Main Trust · ••••7890"
    );

    await fillAndSubmitPlacement(user);
    await waitFor(() => expect(actions.placeInvestment).toHaveBeenCalledTimes(1));
    expect(actions.placeInvestment.mock.calls[0][0]).toBe("acc-a");
  });

  it("a late answer for one account leaves another account's dialog open", async () => {
    const user = userEvent.setup();
    let answer!: (result: { success: boolean }) => void;
    actions.placeInvestment.mockReturnValue(new Promise((resolve) => (answer = resolve)));
    await renderPage({ account: "all" });
    const choose = async (name: RegExp) => {
      await user.click(screen.getByTestId("place-investment-menu"));
      await user.click(await screen.findByRole("menuitem", { name }));
    };
    await choose(/Main Trust/);
    await fillAndSubmitPlacement(user);
    await waitFor(() => expect(actions.placeInvestment).toHaveBeenCalledTimes(1));
    await user.keyboard("{Escape}");
    await choose(/Second Trust/);
    expect(await screen.findByTestId("place-investment-dialog")).toBeInTheDocument();

    await act(async () => answer({ success: true }));

    expect(screen.getByTestId("place-investment-dialog")).toBeInTheDocument();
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

  it("with nothing to place from, an empty register does not invite a placement", async () => {
    actions.fetchInvestments.mockResolvedValue(pageOf([], { totalPages: 0 }));
    await renderPage({ account: "acc-x" });
    expect(screen.getByTestId("empty-investments")).toHaveTextContent(/^No investments found\.$/);
    cleanup();

    await renderPage({ account: "acc-a" });
    expect(screen.getByTestId("empty-investments")).toHaveTextContent(
      /^No investments yet\. Place one to get started\.$/
    );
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
    actions.fetchFirmInvestments.mockResolvedValue(
      pageOf([investment("inv-a", "acc-a")], { totalElements: 101, totalPages: 2 })
    );
    await renderPage({ account: "all", page: "1" });

    await user.click(screen.getByTestId("investment-basis-filter"));
    await user.click(screen.getByRole("option", { name: "Firm Discretion" }));
    expect(nav.replace).toHaveBeenCalledWith(
      "/org/acme/trust-accounting/investments?account=all&investmentBasis=FIRM_DISCRETION"
    );
  });

  it("switching the account drops the page and keeps the basis", async () => {
    const user = userEvent.setup();
    actions.fetchFirmInvestments.mockResolvedValue(
      pageOf([investment("inv-a", "acc-a")], { totalElements: 101, totalPages: 2 })
    );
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

    const [switcherProps] = clientProps.switcher;
    const [tableProps] = clientProps.table;
    const [placeProps] = clientProps.place;
    expect(unserializableProps(switcherProps, new Set())).toEqual([]);
    expect(unserializableProps(tableProps, new Set(["toolbar", "empty"]))).toEqual([]);
    expect(unserializableProps(placeProps, new Set())).toEqual([]);
    expect(placeProps.fundingAccounts).toHaveLength(2);
    // `investmentAccounts` of the Place dialog are the API's rows, which carry no full number since
    // FU-95-7 (XC-2); the option names each by its label (account-number-masking.test.tsx)
    for (const payload of [
      JSON.stringify(switcherProps.resolved),
      JSON.stringify(tableProps.fundingAccounts),
      JSON.stringify(placeProps.fundingAccounts),
    ]) {
      expect(payload).toContain("7890");
      expect(payload).not.toContain('accountNumber"');
      for (const { accountNumber } of [A, B, I, CALL, X]) {
        expect(payload).not.toContain(accountNumber);
      }
    }
  });
});
