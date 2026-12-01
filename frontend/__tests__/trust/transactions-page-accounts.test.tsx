import type React from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { act, cleanup, fireEvent, render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";

// Phase 95 679B: Trust › Transactions on the account in view (kind `banking`).

vi.mock("server-only", () => ({}));

const actions = vi.hoisted(() => ({ fetchTransactions: vi.fn(), recordDeposit: vi.fn() }));
vi.mock("@/app/(app)/org/[slug]/trust-accounting/transactions/actions", () => ({
  ...actions,
  recordPayment: vi.fn(),
  recordTransfer: vi.fn(),
  recordFeeTransfer: vi.fn(),
  recordRefund: vi.fn(),
  approveTransaction: vi.fn(),
  rejectTransaction: vi.fn(),
  reverseTransaction: vi.fn(),
}));

const mockFetchTrustAccounts = vi.hoisted(() => vi.fn());
const pending = vi.hoisted(() => ({
  fetchPendingApprovals: vi.fn(),
  fetchFirmPendingApprovals: vi.fn(),
}));
vi.mock("@/app/(app)/org/[slug]/trust-accounting/actions", () => ({
  fetchTrustAccounts: (...args: unknown[]) => mockFetchTrustAccounts(...args),
  ...pending,
  fetchTrustTransactionTypes: vi.fn().mockResolvedValue(
    [
      ["DEPOSIT", "Deposit", "IN", "NEEDS_APPROVAL"],
      ["PAYMENT", "Payment", "OUT", "IMMEDIATE"],
    ].map(([code, label, direction, reversal]) => ({
      code,
      label,
      direction,
      ledger: "CLIENT",
      origin: "FIRM",
      requiresApproval: false,
      reversal,
      clientVisible: true,
      takeOnOnly: false,
      clearedAtCutover: false,
    }))
  ),
}));

vi.mock("@/app/(app)/org/[slug]/clients/[id]/actions", () => ({
  fetchCustomerProjects: vi.fn().mockResolvedValue([]),
}));

const mockListClients = vi.hoisted(() => vi.fn());
vi.mock("@/lib/api/clients", () => ({
  listClients: (...args: unknown[]) => mockListClients(...args),
}));
const mockApiGet = vi.hoisted(() => vi.fn());
vi.mock("@/lib/api", () => ({ api: { get: (...args: unknown[]) => mockApiGet(...args) } }));
vi.mock("@/lib/auth", () => ({
  getCurrentUserEmail: vi.fn().mockResolvedValue("alice@e2e.local"),
}));

vi.mock("@/lib/api/settings", () => ({
  getOrgSettings: vi.fn().mockResolvedValue({
    enabledModules: ["trust_accounting"],
    defaultCurrency: "ZAR",
  }),
}));

const mockCapabilities = vi.hoisted(() => vi.fn());
vi.mock("@/lib/api/capabilities", () => ({ fetchMyCapabilities: () => mockCapabilities() }));

const nav = vi.hoisted(() => ({
  push: vi.fn(),
  replace: vi.fn(),
  params: new URLSearchParams(),
}));
vi.mock("next/navigation", () => ({
  notFound: () => {
    throw new Error("NEXT_NOT_FOUND");
  },
  useRouter: () => ({ push: nav.push, refresh: vi.fn(), replace: nav.replace, prefetch: vi.fn() }),
  usePathname: () => "/org/acme/trust-accounting/transactions",
  useSearchParams: () => nav.params,
}));

// The client components the server page feeds (RSC boundary): captured, still rendered
const clientProps = vi.hoisted(() => ({
  actions: [] as Record<string, unknown>[],
  switcher: [] as Record<string, unknown>[],
  table: [] as Record<string, unknown>[],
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
vi.mock("@/components/trust/transactions-data-table", async (importOriginal) => {
  const actual =
    await importOriginal<typeof import("@/components/trust/transactions-data-table")>();
  return {
    ...actual,
    TransactionsDataTable: (props: React.ComponentProps<typeof actual.TransactionsDataTable>) => {
      clientProps.table.push(props as unknown as Record<string, unknown>);
      return <actual.TransactionsDataTable {...props} />;
    },
  };
});
vi.mock("@/components/trust/transaction-actions", async (importOriginal) => {
  const actual = await importOriginal<typeof import("@/components/trust/transaction-actions")>();
  return {
    ...actual,
    TransactionActions: (props: React.ComponentProps<typeof actual.TransactionActions>) => {
      clientProps.actions.push(props as unknown as Record<string, unknown>);
      return <actual.TransactionActions {...props} />;
    },
  };
});

import TransactionsPage from "@/app/(app)/org/[slug]/trust-accounting/transactions/page";
import { pendingPage } from "../helpers/pending-approvals";
import { unserializableProps } from "../helpers/rsc-props";
import { A, B, I, X } from "../helpers/trust-accounts";

const PAGE = "/org/acme/trust-accounting/transactions";
const B_LOCKED = { ...B, lockedThrough: "2026-10-31" };

function tx(id: string, overrides: Record<string, unknown> = {}) {
  return {
    id,
    trustAccountId: "acc-a",
    transactionType: "PAYMENT",
    typeLabel: "Payment",
    direction: "OUT",
    ledger: "CLIENT",
    amount: 100,
    clientId: "cust-1",
    matterId: null,
    counterpartyClientId: null,
    invoiceId: null,
    reference: id.toUpperCase(),
    description: "",
    transactionDate: "2026-11-01",
    status: "RECORDED",
    approvedBy: null,
    approvedAt: null,
    secondApprovedBy: null,
    secondApprovedAt: null,
    rejectedBy: null,
    rejectedAt: null,
    rejectionReason: null,
    reversalOf: null,
    reversedById: null,
    reversalPending: false,
    bankStatementLineId: null,
    recordedBy: "member-2",
    createdAt: "2026-11-01T09:00:00Z",
    creditorAccountId: null,
    investmentId: null,
    postedAt: "2026-11-01T10:00:00Z",
    ...overrides,
  };
}

const ROWS = [tx("tx-posted"), tx("tx-pending", { status: "AWAITING_APPROVAL", postedAt: null })];

type Search = Record<string, string | string[]>;

function pageElement(search: Search = {}) {
  nav.params = new URLSearchParams(
    Object.entries(search).flatMap(([key, value]) => [value].flat().map((v) => [key, v]))
  );
  return TransactionsPage({
    params: Promise.resolve({ slug: "acme" }),
    searchParams: Promise.resolve(search as Record<string, string>),
  });
}

async function renderPage(search: Search = {}) {
  return render(await pageElement(search));
}

const chip = () => screen.getByTestId("trust-account-chip");
const hrefs = () => screen.getAllByRole("link").map((a) => a.getAttribute("href"));
const readAccounts = () => actions.fetchTransactions.mock.calls.map((call) => call[0]);

async function switchTo(name: RegExp) {
  const user = userEvent.setup();
  await user.click(screen.getByRole("combobox", { name: "Trust account" }));
  await user.click(await screen.findByRole("option", { name }));
}

describe("Transactions — the account in view (679B)", () => {
  beforeEach(() => {
    mockFetchTrustAccounts.mockResolvedValue([A, B_LOCKED, I, X]);
    mockListClients.mockResolvedValue([]);
    mockApiGet.mockResolvedValue([{ id: "member-1", email: "alice@e2e.local" }]);
    mockCapabilities.mockResolvedValue({ capabilities: [], isAdmin: false, isOwner: true });
    actions.fetchTransactions.mockResolvedValue({
      content: ROWS,
      totalElements: 45,
      totalPages: 3,
      pageSize: 20,
      pageNumber: 0,
    });
  });

  afterEach(() => {
    cleanup();
    vi.useRealTimers();
    vi.unstubAllGlobals();
    vi.clearAllMocks();
    for (const props of Object.values(clientProps)) props.length = 0;
    nav.params = new URLSearchParams();
  });

  it("opens on the default account, named", async () => {
    await renderPage();

    expect(mockFetchTrustAccounts.mock.calls).toEqual([[{ includeClosed: true }]]);
    expect(readAccounts()).toEqual(["acc-a"]);
    expect(chip()).toHaveTextContent(/^Main Trust · ••••7890$/);
    expect(screen.queryByTestId("trust-account-notice")).not.toBeInTheDocument();
  });

  it("?account= reads that account's rows, and its locked month", async () => {
    await renderPage({ account: "acc-b", status: "RECORDED", customerId: "cust-1" });

    expect(actions.fetchTransactions.mock.calls).toEqual([
      ["acc-b", expect.objectContaining({ status: "RECORDED", customerId: "cust-1", page: 0 })],
    ]);
    expect(chip()).toHaveTextContent(/^Second Trust · ••••2222$/);
    expect(clientProps.actions[0]).toMatchObject({
      account: { id: "acc-b" },
      lockedThrough: "2026-10-31",
    });
  });

  it.each([["foreign"], ["acc-i"], ["all"]])(
    "account=%s opens the default with a notice",
    async (account) => {
      await renderPage({ account });

      expect(screen.getByTestId("trust-account-notice")).toHaveTextContent(
        /^That trust account isn't available here\. Showing Main Trust · ••••7890\.$/
      );
      expect(readAccounts()).toEqual(["acc-a"]);
    }
  );

  it("a repeated account takes the first, and no link carries the list", async () => {
    await renderPage({ account: ["acc-b", "acc-a"], status: "RECORDED" });

    expect(readAccounts()).toEqual(["acc-b"]);
    for (const href of hrefs()) expect(href).not.toContain("acc-a");
    expect(hrefs()).toContain(`${PAGE}?status=RECORDED&account=acc-b&page=1`);
  });

  it("a closed account is read-only: its rows, a notice, no write even for an owner", async () => {
    await renderPage({ account: "acc-x" });

    expect(readAccounts()).toEqual(["acc-x"]);
    expect(screen.getByTestId("trust-account-notice")).toHaveTextContent(
      /^Old Trust · ••••5555 is closed\. Its history is read-only\.$/
    );
    expect(within(chip()).getByText("Closed")).toBeInTheDocument();
    expect(screen.getByText("TX-POSTED")).toBeInTheDocument();
    expect(screen.queryByTestId("record-transaction-button")).not.toBeInTheDocument();
    for (const name of [/approve/i, /reject/i, /reverse/i]) {
      expect(screen.queryByRole("button", { name })).not.toBeInTheDocument();
    }
    // Read for nothing on a read-only page
    expect(mockListClients).not.toHaveBeenCalled();
    expect(mockApiGet).not.toHaveBeenCalled();
  });

  it("the same rows on an open account offer them all", async () => {
    await renderPage({ account: "acc-b" });

    expect(screen.getByTestId("record-transaction-button")).toBeInTheDocument();
    for (const name of [/approve/i, /reject/i, /reverse/i]) {
      expect(screen.getAllByRole("button", { name }).length).toBeGreaterThan(0);
    }
  });

  it("the pager and the pills carry the account and the closed toggle", async () => {
    await renderPage({ account: "acc-b", closed: "1", status: "RECORDED", page: "0" });

    expect(hrefs()).toEqual(
      expect.arrayContaining([
        `${PAGE}?account=acc-b&closed=1`,
        `${PAGE}?account=acc-b&closed=1&status=APPROVED`,
        `${PAGE}?account=acc-b&closed=1&status=RECORDED&type=DEPOSIT`,
        `${PAGE}?account=acc-b&closed=1&status=RECORDED&page=1`,
      ])
    );
  });

  it("they name the account in view when the URL has none", async () => {
    await renderPage({ status: "RECORDED" });
    expect(hrefs()).toEqual(
      expect.arrayContaining([
        `${PAGE}?account=acc-a`,
        `${PAGE}?status=RECORDED&account=acc-a&type=DEPOSIT`,
        `${PAGE}?status=RECORDED&account=acc-a&page=1`,
      ])
    );
  });

  it("a date filter keeps the account and the closed toggle", async () => {
    await renderPage({ account: "acc-b", closed: "1", page: "2" });
    fireEvent.change(screen.getByLabelText("From"), { target: { value: "2026-11-01" } });
    expect(nav.push).toHaveBeenCalledWith(`${PAGE}?account=acc-b&closed=1&dateFrom=2026-11-01`);
  });

  it("switching drops the page and highlight and keeps the filters", async () => {
    await renderPage({
      account: "acc-a",
      status: "RECORDED",
      type: "PAYMENT",
      dateFrom: "2026-11-01",
      customerId: "cust-1",
      closed: "1",
      page: "2",
      highlight: "tx-posted",
    });
    await switchTo(/Second Trust/);
    expect(nav.replace.mock.calls).toEqual([
      [
        `${PAGE}?account=acc-b&status=RECORDED&type=PAYMENT&dateFrom=2026-11-01&customerId=cust-1&closed=1`,
        { scroll: false },
      ],
    ]);
  });

  it("another account in view drops a filter still being typed on the one before", async () => {
    const { rerender } = await renderPage({ account: "acc-a" });
    vi.useFakeTimers();
    fireEvent.change(screen.getByLabelText("Client ID"), { target: { value: "cust-1" } });

    rerender(await pageElement({ account: "acc-b" }));
    act(() => vi.advanceTimersByTime(1000));

    expect(nav.push).not.toHaveBeenCalled();
    expect(screen.getByLabelText("Client ID")).toHaveValue("");
  });

  it.each([["Client ID"], ["Matter ID"]])(
    "a switch still loading is not undone by a %s typed just before it",
    async (label) => {
      await renderPage({ account: "acc-a" });
      vi.useFakeTimers();
      // user-event and Testing Library wait on these timers
      vi.stubGlobal("jest", { advanceTimersByTime: vi.advanceTimersByTime });
      const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
      await user.click(screen.getByLabelText(label));
      await user.paste("cust-1");
      await user.click(screen.getByRole("combobox", { name: "Trust account" }));
      await user.click(screen.getByRole("option", { name: /Second Trust/ }));
      expect(nav.replace.mock.calls).toEqual([[`${PAGE}?account=acc-b`, { scroll: false }]]);
      const pushedBefore = nav.push.mock.calls.length;

      // acc-b's page is slow: acc-a's filters stay mounted past the timer, with no re-render
      act(() => vi.advanceTimersByTime(5000));
      expect(nav.push.mock.calls.slice(pushedBefore)).toEqual([]);
      for (const order of nav.push.mock.invocationCallOrder) {
        expect(order).toBeLessThan(nav.replace.mock.invocationCallOrder[0]);
      }
    }
  );

  it("a refresh of the same account keeps the filter being typed", async () => {
    const { rerender } = await renderPage({ account: "acc-b" });
    vi.useFakeTimers();
    fireEvent.change(screen.getByLabelText("Client ID"), { target: { value: "cust-1" } });

    rerender(await pageElement({ account: "acc-b" }));
    act(() => vi.advanceTimersByTime(1000));

    expect(nav.push).toHaveBeenCalledWith(`${PAGE}?account=acc-b&customerId=cust-1`);
  });

  it("another account in view closes a dialog opened on the one before", async () => {
    const user = userEvent.setup();
    const { rerender } = await renderPage({ account: "acc-a" });
    await user.click(screen.getByTestId("record-transaction-button"));
    await user.click(await screen.findByRole("menuitem", { name: "Record Deposit" }));
    expect(await screen.findByRole("dialog")).toHaveTextContent("Into: Main Trust · ••••7890");

    rerender(await pageElement({ account: "acc-a" }));
    expect(screen.getByRole("dialog")).toBeInTheDocument();

    rerender(await pageElement({ account: "acc-b" }));
    expect(chip()).toHaveTextContent("Second Trust");
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  });

  it("no open banking account: the empty state, nothing read, the toggle to closed history", async () => {
    mockFetchTrustAccounts.mockResolvedValue([I, X]);
    await renderPage();

    expect(
      screen.getByRole("heading", { name: "No open trust banking account" })
    ).toBeInTheDocument();
    expect(screen.queryByTestId("trust-account-chip")).not.toBeInTheDocument();
    expect(screen.getByRole("switch", { name: "Show closed accounts" })).toBeInTheDocument();
    expect(screen.queryByTestId("record-transaction-button")).not.toBeInTheDocument();
    expect(actions.fetchTransactions).not.toHaveBeenCalled();
  });

  it("the accounts cannot be read: the error card only", async () => {
    mockFetchTrustAccounts.mockRejectedValue(new Error("boom"));
    await renderPage();

    expect(
      screen.getByText("Unable to load trust accounts. Please try again later.")
    ).toBeInTheDocument();
    expect(screen.queryByText("No open trust banking account")).not.toBeInTheDocument();
    expect(actions.fetchTransactions).not.toHaveBeenCalled();
  });

  it.each([
    ["no account in view", () => mockFetchTrustAccounts.mockResolvedValue([I, X])],
    ["an accounts read that failed", () => mockFetchTrustAccounts.mockRejectedValue(new Error())],
  ])("%s: the client roster and the members are not read", async (_case, arrange) => {
    arrange();
    await renderPage();
    expect(mockListClients).not.toHaveBeenCalled();
    expect(mockApiGet).not.toHaveBeenCalled();
  });

  it("a repeated closed param stays on in every link", async () => {
    await renderPage({ account: "acc-b", closed: ["1", "0"] });
    expect(screen.getByRole("switch", { name: "Show closed accounts" })).toBeChecked();
    expect(hrefs()).toEqual(
      expect.arrayContaining([
        `${PAGE}?account=acc-b&closed=1`,
        `${PAGE}?account=acc-b&closed=1&status=RECORDED`,
        `${PAGE}?account=acc-b&closed=1&page=1`,
      ])
    );
    fireEvent.change(screen.getByLabelText("From"), { target: { value: "2026-11-01" } });
    expect(nav.push).toHaveBeenCalledWith(`${PAGE}?account=acc-b&closed=1&dateFrom=2026-11-01`);
  });

  it("the rows cannot be read: the error card, with filters that keep the account", async () => {
    actions.fetchTransactions.mockRejectedValue(new Error("boom"));
    await renderPage({ account: "acc-b", status: "RECORDED" });

    expect(
      screen.getByText("Unable to load transactions. Please try again later.")
    ).toBeInTheDocument();
    expect(hrefs()).toContain(`${PAGE}?account=acc-b`);
  });

  it("with one account there is nothing to switch to, and the chip still names it", async () => {
    mockFetchTrustAccounts.mockResolvedValue([A]);
    await renderPage();
    expect(chip()).toHaveTextContent("Main Trust · ••••7890");
    expect(screen.queryByTestId("trust-account-switcher")).not.toBeInTheDocument();
  });

  it("hands the client components plain data and no full account number (HB-10)", async () => {
    await renderPage({ account: "acc-b", closed: "1" });

    expect(unserializableProps(clientProps.switcher[0], new Set())).toEqual([]);
    expect(unserializableProps(clientProps.actions[0], new Set())).toEqual([]);
    expect(unserializableProps(clientProps.table[0], new Set(["toolbar", "empty"]))).toEqual([]);
    const table = { ...clientProps.table[0], toolbar: undefined, empty: undefined };
    for (const props of [clientProps.switcher[0], clientProps.actions[0], table]) {
      const payload = JSON.stringify(props);
      expect(payload).not.toContain('accountNumber"');
      for (const { accountNumber } of [A, B, I, X]) expect(payload).not.toContain(accountNumber);
    }
    expect(JSON.stringify(clientProps.actions[0])).toContain("2222");
  });
});

describe("Transactions — what awaits approval on other accounts (680A)", () => {
  const line = () => screen.getByTestId("other-accounts-approvals");

  beforeEach(() => {
    mockFetchTrustAccounts.mockResolvedValue([A, B_LOCKED, I, X]);
    mockListClients.mockResolvedValue([]);
    mockApiGet.mockResolvedValue([]);
    mockCapabilities.mockResolvedValue({ capabilities: [], isAdmin: false, isOwner: true });
    // The rows on screen are one page of a filter: their total is never the count
    actions.fetchTransactions.mockResolvedValue({
      content: ROWS,
      totalElements: 1,
      totalPages: 1,
      pageSize: 20,
      pageNumber: 0,
    });
    pending.fetchPendingApprovals.mockResolvedValue([tx("p1"), tx("p2"), tx("p3")]);
    pending.fetchFirmPendingApprovals.mockResolvedValue({
      state: "ok",
      data: pendingPage([], { totalElements: 5, size: 1 }),
    });
  });

  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
    for (const props of Object.values(clientProps)) props.length = 0;
    nav.params = new URLSearchParams();
  });

  it("the Awaiting Approval filter counts the other accounts' and links to the firm's list", async () => {
    await renderPage({ account: "acc-b", status: "AWAITING_APPROVAL", type: "REFUND" });

    expect(pending.fetchFirmPendingApprovals.mock.calls).toEqual([[{ size: 1 }]]);
    expect(pending.fetchPendingApprovals.mock.calls).toEqual([["acc-b"]]);
    expect(line()).toHaveTextContent(/^2 more awaiting approval on other accounts · View all$/);
    const link = within(line()).getByRole("link");
    expect(link).toHaveTextContent(/^View all$/);
    expect(link).toHaveAttribute("href", "/org/acme/trust-accounting/approvals");
  });

  it("on a closed account in view too", async () => {
    pending.fetchPendingApprovals.mockResolvedValue([]);
    await renderPage({ account: "acc-x", status: "AWAITING_APPROVAL" });
    expect(line()).toHaveTextContent(/^5 more awaiting approval on other accounts · View all$/);
  });

  it.each([
    ["no others", 3],
    // Two snapshots: never a negative count
    ["fewer than the account's own", 2],
  ])("%s: no line", async (_case, totalElements) => {
    pending.fetchFirmPendingApprovals.mockResolvedValue({
      state: "ok",
      data: pendingPage([], { totalElements, size: 1 }),
    });
    await renderPage({ account: "acc-b", status: "AWAITING_APPROVAL" });
    expect(screen.queryByTestId("other-accounts-approvals")).not.toBeInTheDocument();
  });

  it.each([
    ["another status", { account: "acc-b", status: "RECORDED" }],
    ["no status", { account: "acc-b" }],
  ])("%s: nothing is read and no line shows", async (_case, search) => {
    await renderPage(search as Search);
    expect(pending.fetchFirmPendingApprovals).not.toHaveBeenCalled();
    expect(pending.fetchPendingApprovals).not.toHaveBeenCalled();
    expect(screen.queryByTestId("other-accounts-approvals")).not.toBeInTheDocument();
  });

  it("no account in view: nothing is read", async () => {
    mockFetchTrustAccounts.mockResolvedValue([I]);
    await renderPage({ status: "AWAITING_APPROVAL" });
    expect(pending.fetchFirmPendingApprovals).not.toHaveBeenCalled();
  });

  it.each([
    ["the account's read", () => pending.fetchPendingApprovals.mockRejectedValue(new Error())],
    [
      "the firm's read",
      () => pending.fetchFirmPendingApprovals.mockResolvedValue({ state: "error" }),
    ],
  ])("%s fails: no line, the rows stay", async (_case, arrange) => {
    arrange();
    await renderPage({ account: "acc-b", status: "AWAITING_APPROVAL" });
    expect(screen.queryByTestId("other-accounts-approvals")).not.toBeInTheDocument();
    expect(screen.getByText("TX-POSTED")).toBeInTheDocument();
  });
});
