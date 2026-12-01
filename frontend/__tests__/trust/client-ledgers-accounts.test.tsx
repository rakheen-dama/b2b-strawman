import type React from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";

// Phase 95 679B: Trust › Client Ledgers (list and card) on the account in view (kind `banking`).

vi.mock("server-only", () => ({}));

const actions = vi.hoisted(() => ({
  fetchClientLedgers: vi.fn(),
  fetchClientLedger: vi.fn(),
  fetchClientHistory: vi.fn(),
  generateStatementPdf: vi.fn(),
}));
vi.mock("@/app/(app)/org/[slug]/trust-accounting/client-ledgers/actions", () => actions);

const mockFetchTrustAccounts = vi.hoisted(() => vi.fn());
vi.mock("@/app/(app)/org/[slug]/trust-accounting/actions", () => ({
  fetchTrustAccounts: (...args: unknown[]) => mockFetchTrustAccounts(...args),
  fetchTrustTransactionTypes: vi.fn().mockResolvedValue([
    {
      code: "DEPOSIT",
      label: "Deposit",
      direction: "IN",
      ledger: "CLIENT",
      origin: "FIRM",
      requiresApproval: false,
      reversal: "NONE",
      clientVisible: true,
      takeOnOnly: false,
      clearedAtCutover: false,
    },
  ]),
}));

vi.mock("@/lib/api/settings", () => ({
  getOrgSettings: vi.fn().mockResolvedValue({
    enabledModules: ["trust_accounting"],
    defaultCurrency: "ZAR",
  }),
}));
vi.mock("@/lib/api/capabilities", () => ({
  fetchMyCapabilities: vi.fn().mockResolvedValue({
    capabilities: ["VIEW_TRUST"],
    isAdmin: false,
    isOwner: false,
  }),
}));

const nav = vi.hoisted(() => ({
  push: vi.fn(),
  replace: vi.fn(),
  pathname: "",
  params: new URLSearchParams(),
}));
vi.mock("next/navigation", () => ({
  notFound: () => {
    throw new Error("NEXT_NOT_FOUND");
  },
  useRouter: () => ({ push: nav.push, refresh: vi.fn(), replace: nav.replace, prefetch: vi.fn() }),
  usePathname: () => nav.pathname,
  useSearchParams: () => nav.params,
}));

// The client components the server pages feed (RSC boundary): captured, still rendered
const clientProps = vi.hoisted(() => ({
  switcher: [] as Record<string, unknown>[],
  ledgers: [] as Record<string, unknown>[],
  history: [] as Record<string, unknown>[],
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
vi.mock("@/components/trust/client-ledgers-data-table", async (importOriginal) => {
  const actual =
    await importOriginal<typeof import("@/components/trust/client-ledgers-data-table")>();
  return {
    ...actual,
    ClientLedgersDataTable: (props: React.ComponentProps<typeof actual.ClientLedgersDataTable>) => {
      clientProps.ledgers.push(props as unknown as Record<string, unknown>);
      return <actual.ClientLedgersDataTable {...props} />;
    },
  };
});
vi.mock("@/components/trust/client-history-data-table", async (importOriginal) => {
  const actual =
    await importOriginal<typeof import("@/components/trust/client-history-data-table")>();
  return {
    ...actual,
    ClientHistoryDataTable: (props: React.ComponentProps<typeof actual.ClientHistoryDataTable>) => {
      clientProps.history.push(props as unknown as Record<string, unknown>);
      return <actual.ClientHistoryDataTable {...props} />;
    },
  };
});

import ClientLedgersPage from "@/app/(app)/org/[slug]/trust-accounting/client-ledgers/page";
import ClientDetailPage from "@/app/(app)/org/[slug]/trust-accounting/client-ledgers/[clientId]/page";
import { unserializableProps } from "../helpers/rsc-props";
import { A, B, I, X } from "../helpers/trust-accounts";

const LIST = "/org/acme/trust-accounting/client-ledgers";
const CARD = `${LIST}/cust-1`;

function ledger(trustAccountId: string, overrides: Record<string, unknown> = {}) {
  return {
    id: `ledger-${trustAccountId}`,
    trustAccountId,
    clientId: "cust-1",
    clientName: "Moroka Holdings",
    balance: 7850,
    totalDeposits: 10000,
    totalPayments: 0,
    totalFeeTransfers: 1150,
    totalRefunds: 1000,
    totalTransfersIn: 0,
    totalTransfersOut: 0,
    totalInvestmentPlacements: 0,
    totalInvestmentReturns: 0,
    investedBalance: 0,
    lastTransactionDate: "2026-11-02",
    createdAt: "2026-01-01T00:00:00Z",
    updatedAt: "2026-11-02T00:00:00Z",
    ...overrides,
  };
}

type Search = Record<string, string | string[]>;

function at(pathname: string, search: Search) {
  nav.pathname = pathname;
  nav.params = new URLSearchParams(
    Object.entries(search).flatMap(([key, value]) => [value].flat().map((v) => [key, v]))
  );
  return Promise.resolve(search as Record<string, string>);
}

const listElement = (search: Search = {}) =>
  ClientLedgersPage({
    params: Promise.resolve({ slug: "acme" }),
    searchParams: at(LIST, search),
  });
const cardElement = (search: Search = {}) =>
  ClientDetailPage({
    params: Promise.resolve({ slug: "acme", clientId: "cust-1" }),
    searchParams: at(CARD, search),
  });
const renderList = async (search: Search = {}) => render(await listElement(search));
const renderCard = async (search: Search = {}) => render(await cardElement(search));

const chip = () => screen.getByTestId("trust-account-chip");
const hrefs = () => screen.getAllByRole("link").map((a) => a.getAttribute("href"));
const FALLBACK = /^That trust account isn't available here\. Showing Main Trust · ••••7890\.$/;
const CLOSED = /^Old Trust · ••••5555 is closed\. Its history is read-only\.$/;

async function switchTo(name: RegExp) {
  const user = userEvent.setup();
  await user.click(screen.getByRole("combobox", { name: "Trust account" }));
  await user.click(await screen.findByRole("option", { name }));
}

function expectNoFullNumber(props: Record<string, unknown>) {
  const payload = JSON.stringify({ ...props, toolbar: undefined, empty: undefined });
  expect(payload).not.toContain('accountNumber"');
  for (const { accountNumber } of [A, B, I, X]) expect(payload).not.toContain(accountNumber);
}

beforeEach(() => {
  mockFetchTrustAccounts.mockResolvedValue([A, B, I, X]);
  actions.fetchClientLedgers.mockResolvedValue({
    content: [ledger("acc-a")],
    totalElements: 45,
    totalPages: 3,
    pageSize: 20,
    pageNumber: 0,
  });
  actions.fetchClientLedger.mockImplementation(async (id: string) => ledger(id));
  actions.fetchClientHistory.mockResolvedValue({
    content: [],
    totalElements: 45,
    totalPages: 3,
    pageSize: 20,
    pageNumber: 0,
  });
});

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
  for (const props of Object.values(clientProps)) props.length = 0;
  nav.params = new URLSearchParams();
});

describe("Client Ledgers list — the account in view (679B)", () => {
  const readAccounts = () => actions.fetchClientLedgers.mock.calls.map((call) => call[0]);

  it("opens on the default account, named", async () => {
    await renderList();
    expect(mockFetchTrustAccounts.mock.calls).toEqual([[{ includeClosed: true }]]);
    expect(readAccounts()).toEqual(["acc-a"]);
    expect(chip()).toHaveTextContent(/^Main Trust · ••••7890$/);
  });

  it("?account= reads that account's; the row opens the card on it", async () => {
    await renderList({ account: "acc-b", nonZeroOnly: "true", search: "Mor" });

    expect(actions.fetchClientLedgers.mock.calls).toEqual([
      ["acc-b", { page: 0, size: 20, nonZeroOnly: true, search: "Mor" }],
    ]);
    expect(chip()).toHaveTextContent(/^Second Trust · ••••2222$/);
    expect(screen.getByRole("link", { name: "Moroka Holdings" })).toHaveAttribute(
      "href",
      `${CARD}?account=acc-b`
    );
  });

  it.each([["foreign"], ["acc-i"], ["all"]])(
    "account=%s opens the default with a notice",
    async (account) => {
      await renderList({ account });
      expect(screen.getByTestId("trust-account-notice")).toHaveTextContent(FALLBACK);
      expect(readAccounts()).toEqual(["acc-a"]);
    }
  );

  it("a closed account: its ledgers, chip and notice", async () => {
    await renderList({ account: "acc-x" });
    expect(readAccounts()).toEqual(["acc-x"]);
    expect(screen.getByTestId("trust-account-notice")).toHaveTextContent(CLOSED);
    expect(within(chip()).getByText("Closed")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Moroka Holdings" })).toHaveAttribute(
      "href",
      `${CARD}?account=acc-x`
    );
  });

  it("the toggle, the pager and the search form keep the account and the closed toggle", async () => {
    await renderList({ account: "acc-b", closed: "1", search: "Mor" });

    expect(hrefs()).toEqual(
      expect.arrayContaining([
        `${LIST}?account=acc-b&closed=1&search=Mor&nonZeroOnly=true`,
        `${LIST}?account=acc-b&closed=1&search=Mor&page=1`,
      ])
    );
    const form = screen.getByTestId("client-search").closest("form")!;
    expect([...new FormData(form).entries()]).toEqual([
      ["account", "acc-b"],
      ["closed", "1"],
      ["search", "Mor"],
    ]);
  });

  it("the search form names the account in view when the URL has none", async () => {
    await renderList({ nonZeroOnly: "true" });
    const form = screen.getByTestId("client-search").closest("form")!;
    expect([...new FormData(form).entries()]).toEqual([
      ["account", "acc-a"],
      ["nonZeroOnly", "true"],
      ["search", ""],
    ]);
  });

  it("switching drops the page and keeps the search", async () => {
    await renderList({ search: "Mor", nonZeroOnly: "true", closed: "1", page: "2" });
    await switchTo(/Second Trust/);
    expect(nav.replace.mock.calls).toEqual([
      [`${LIST}?search=Mor&nonZeroOnly=true&closed=1&account=acc-b`, { scroll: false }],
    ]);
  });

  it("another account in view drops what was typed in the search box", async () => {
    const { rerender } = await renderList({ account: "acc-a" });
    fireEvent.change(screen.getByTestId("client-search"), { target: { value: "typed" } });
    rerender(await listElement({ account: "acc-b" }));
    expect(screen.getByTestId("client-search")).toHaveValue("");
  });

  it("no open banking account: the empty state, nothing read", async () => {
    mockFetchTrustAccounts.mockResolvedValue([I, X]);
    await renderList();
    expect(
      screen.getByRole("heading", { name: "No open trust banking account" })
    ).toBeInTheDocument();
    expect(screen.queryByTestId("trust-account-chip")).not.toBeInTheDocument();
    expect(actions.fetchClientLedgers).not.toHaveBeenCalled();
  });

  it("the accounts cannot be read: the error card, no empty state", async () => {
    mockFetchTrustAccounts.mockRejectedValue(new Error("boom"));
    await renderList();
    expect(screen.getByTestId("error-state")).toBeInTheDocument();
    expect(screen.queryByText("No open trust banking account")).not.toBeInTheDocument();
  });

  it.each([["acc-b"], [["acc-b", "acc-a"]]])(
    "the accounts cannot be read: the controls keep the requested account (%s)",
    async (account) => {
      mockFetchTrustAccounts.mockRejectedValue(new Error("boom"));
      await renderList({ account, closed: "1" });
      const [path, qs] = screen.getByTestId("non-zero-filter").getAttribute("href")!.split("?");
      expect(path).toBe(LIST);
      expect(Object.fromEntries(new URLSearchParams(qs))).toEqual({
        account: "acc-b",
        closed: "1",
        nonZeroOnly: "true",
      });
      const form = screen.getByTestId("client-search").closest("form")!;
      expect([...new FormData(form).entries()]).toEqual([
        ["account", "acc-b"],
        ["closed", "1"],
        ["search", ""],
      ]);
    }
  );

  it("an id that is not one of the firm's is kept in no link", async () => {
    await renderList({ account: "foreign" });
    expect(hrefs().filter((href) => href?.includes("foreign"))).toEqual([]);
    const form = screen.getByTestId("client-search").closest("form")!;
    expect(new FormData(form).get("account")).toBe("acc-a");
  });

  it("a repeated closed param stays on in every link", async () => {
    await renderList({ account: "acc-b", closed: ["1", "0"] });
    expect(hrefs()).toEqual(
      expect.arrayContaining([
        `${LIST}?account=acc-b&closed=1&nonZeroOnly=true`,
        `${LIST}?account=acc-b&closed=1&page=1`,
      ])
    );
  });

  it("hands the client components plain data and no full account number (HB-10)", async () => {
    await renderList({ closed: "1" });
    expect(unserializableProps(clientProps.switcher[0], new Set())).toEqual([]);
    expect(unserializableProps(clientProps.ledgers[0], new Set(["toolbar", "empty"]))).toEqual([]);
    expectNoFullNumber(clientProps.switcher[0]);
    expectNoFullNumber(clientProps.ledgers[0]);
  });
});

describe("Client ledger card — the account in view (679B)", () => {
  it("opens on the default account, named", async () => {
    await renderCard();
    expect(mockFetchTrustAccounts.mock.calls).toEqual([[{ includeClosed: true }]]);
    expect(actions.fetchClientLedger.mock.calls).toEqual([["acc-a", "cust-1"]]);
    expect(chip()).toHaveTextContent(/^Main Trust · ••••7890$/);
  });

  it("?account= reads that account's card and history, and prints its statement", async () => {
    actions.generateStatementPdf.mockRejectedValue(new Error("not under test"));
    await renderCard({ account: "acc-b", status: "RECORDED" });

    expect(actions.fetchClientLedger.mock.calls).toEqual([["acc-b", "cust-1"]]);
    expect(actions.fetchClientHistory.mock.calls).toEqual([
      ["acc-b", "cust-1", expect.objectContaining({ status: "RECORDED", page: 0 })],
    ]);
    expect(chip()).toHaveTextContent(/^Second Trust · ••••2222$/);

    fireEvent.change(screen.getByTestId("statement-date-from"), {
      target: { value: "2026-10-01" },
    });
    fireEvent.change(screen.getByTestId("statement-date-to"), { target: { value: "2026-10-31" } });
    fireEvent.click(screen.getByRole("button", { name: /print statement/i }));
    await waitFor(() =>
      expect(actions.generateStatementPdf.mock.calls).toEqual([
        ["acc-b", "cust-1", "2026-10-01", "2026-10-31"],
      ])
    );
  });

  it("the back link, the pills, the date filter and the pager keep the account", async () => {
    await renderCard({ account: "acc-b", closed: "1", status: "RECORDED" });

    expect(screen.getByTestId("back-link")).toHaveAttribute("href", `${LIST}?account=acc-b`);
    expect(hrefs()).toEqual(
      expect.arrayContaining([
        `${CARD}?account=acc-b&closed=1&status=APPROVED`,
        `${CARD}?account=acc-b&closed=1&status=RECORDED&type=DEPOSIT`,
        `${CARD}?account=acc-b&closed=1&status=RECORDED&page=1`,
      ])
    );
    const filters = within(screen.getByTestId("date-filters"));
    fireEvent.change(filters.getByLabelText("From"), { target: { value: "2026-11-01" } });
    expect(nav.push).toHaveBeenCalledWith(
      `${CARD}?account=acc-b&closed=1&status=RECORDED&dateFrom=2026-11-01`
    );
  });

  it("a repeated closed param stays on in every link", async () => {
    await renderCard({ account: "acc-b", closed: ["1", "0"] });
    expect(hrefs()).toEqual(
      expect.arrayContaining([
        `${CARD}?account=acc-b&closed=1&status=APPROVED`,
        `${CARD}?account=acc-b&closed=1&page=1`,
      ])
    );
    const filters = within(screen.getByTestId("date-filters"));
    fireEvent.change(filters.getByLabelText("From"), { target: { value: "2026-11-01" } });
    expect(nav.push).toHaveBeenCalledWith(`${CARD}?account=acc-b&closed=1&dateFrom=2026-11-01`);
  });

  it.each([["foreign"], ["acc-i"]])(
    "account=%s opens the default with a notice",
    async (account) => {
      await renderCard({ account });
      expect(screen.getByTestId("trust-account-notice")).toHaveTextContent(FALLBACK);
      expect(actions.fetchClientLedger.mock.calls).toEqual([["acc-a", "cust-1"]]);
    }
  );

  it("a closed account: its card and notice; Print Statement is a read and stays", async () => {
    await renderCard({ account: "acc-x" });
    expect(actions.fetchClientLedger.mock.calls).toEqual([["acc-x", "cust-1"]]);
    expect(screen.getByTestId("trust-account-notice")).toHaveTextContent(CLOSED);
    expect(screen.getByRole("button", { name: /print statement/i })).toBeInTheDocument();
  });

  it("a client with nothing on the account: the zero card, no notice", async () => {
    actions.fetchClientLedger.mockResolvedValue(ledger("acc-b", { balance: 0, totalDeposits: 0 }));
    await renderCard({ account: "acc-b" });
    expect(screen.getByRole("heading", { name: "Moroka Holdings" })).toBeInTheDocument();
    expect(screen.queryByTestId("trust-account-notice")).not.toBeInTheDocument();
  });

  it("an unknown client is not found", async () => {
    actions.fetchClientLedger.mockRejectedValue(new Error("404"));
    await expect(cardElement({ account: "acc-b" })).rejects.toThrow("NEXT_NOT_FOUND");
  });

  it("the accounts cannot be read: not found, as before", async () => {
    mockFetchTrustAccounts.mockRejectedValue(new Error("boom"));
    await expect(cardElement()).rejects.toThrow("NEXT_NOT_FOUND");
  });

  it("no open banking account: the header, the back link and the empty state, not a 404", async () => {
    mockFetchTrustAccounts.mockResolvedValue([I, X]);
    await renderCard();
    expect(screen.getByRole("heading", { name: "Client ledger" })).toBeInTheDocument();
    expect(screen.getByTestId("back-link")).toHaveAttribute("href", LIST);
    expect(
      screen.getByRole("heading", { name: "No open trust banking account" })
    ).toBeInTheDocument();
    expect(screen.getByRole("switch", { name: "Show closed accounts" })).toBeInTheDocument();
    expect(actions.fetchClientLedger).not.toHaveBeenCalled();
  });

  it("switching drops the page and keeps the filters", async () => {
    await renderCard({ status: "RECORDED", type: "DEPOSIT", dateFrom: "2026-11-01", page: "2" });
    await switchTo(/Second Trust/);
    expect(nav.replace.mock.calls).toEqual([
      [`${CARD}?status=RECORDED&type=DEPOSIT&dateFrom=2026-11-01&account=acc-b`, { scroll: false }],
    ]);
  });

  it("another account in view clears the statement dates typed on the one before", async () => {
    const { rerender } = await renderCard({ account: "acc-a" });
    fireEvent.change(screen.getByTestId("statement-date-from"), {
      target: { value: "2026-10-01" },
    });
    rerender(await cardElement({ account: "acc-a" }));
    expect(screen.getByTestId("statement-date-from")).toHaveValue("2026-10-01");
    rerender(await cardElement({ account: "acc-b" }));
    expect(screen.getByTestId("statement-date-from")).toHaveValue("");
  });

  it("hands the client components plain data and no full account number (HB-10)", async () => {
    await renderCard({ closed: "1" });
    expect(unserializableProps(clientProps.switcher[0], new Set())).toEqual([]);
    expect(unserializableProps(clientProps.history[0], new Set(["toolbar", "empty"]))).toEqual([]);
    expectNoFullNumber(clientProps.switcher[0]);
    expectNoFullNumber(clientProps.history[0]);
  });
});
