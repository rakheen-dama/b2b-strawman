import type React from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { cleanup, fireEvent, render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { todayInSA } from "@b2mash/shared/date";

// Phase 95 679B: Trust › Other trust creditors on the account in view (kind `any`, FD-15).

vi.mock("server-only", () => ({}));

const actions = vi.hoisted(() => ({
  fetchCreditorAccounts: vi.fn(),
  fetchCreditorLedgerRows: vi.fn(),
  fetchUnidentifiedDeposits: vi.fn(),
  fetchInterestMemos: vi.fn(),
  fetchLockedMonths: vi.fn(),
  allocateUnidentifiedDeposit: vi.fn(),
  payUnidentifiedDepositToFund: vi.fn(),
  saveInterestMemo: vi.fn(),
}));
vi.mock("@/app/(app)/org/[slug]/trust-accounting/other-creditors/actions", () => actions);

const mockFetchTrustAccounts = vi.hoisted(() => vi.fn());
vi.mock("@/app/(app)/org/[slug]/trust-accounting/actions", () => ({
  fetchTrustAccounts: (...args: unknown[]) => mockFetchTrustAccounts(...args),
}));

const mockListClients = vi.hoisted(() => vi.fn());
vi.mock("@/lib/api/clients", () => ({
  listClients: (...args: unknown[]) => mockListClients(...args),
}));
vi.mock("@/app/(app)/org/[slug]/clients/[id]/actions", () => ({
  fetchCustomerProjects: vi.fn().mockResolvedValue([]),
}));

vi.mock("@/lib/api/settings", () => ({
  getOrgSettings: vi.fn().mockResolvedValue({
    enabledModules: ["trust_accounting"],
    defaultCurrency: "ZAR",
  }),
}));
vi.mock("@/lib/api/capabilities", () => ({
  fetchMyCapabilities: vi.fn().mockResolvedValue({
    capabilities: ["VIEW_TRUST", "MANAGE_TRUST"],
    isAdmin: false,
    isOwner: false,
  }),
}));

const nav = vi.hoisted(() => ({ replace: vi.fn(), params: new URLSearchParams() }));
vi.mock("next/navigation", () => ({
  notFound: () => {
    throw new Error("NEXT_NOT_FOUND");
  },
  useRouter: () => ({ push: vi.fn(), refresh: vi.fn(), replace: nav.replace, prefetch: vi.fn() }),
  usePathname: () => "/org/acme/trust-accounting/other-creditors",
  useSearchParams: () => nav.params,
}));

// The client components the server page feeds (RSC boundary): captured, still rendered
const clientProps = vi.hoisted(() => ({
  switcher: [] as Record<string, unknown>[],
  items: [] as Record<string, unknown>[],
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
vi.mock("@/components/trust/UnidentifiedDepositsTable", async (importOriginal) => {
  const actual =
    await importOriginal<typeof import("@/components/trust/UnidentifiedDepositsTable")>();
  return {
    ...actual,
    UnidentifiedDepositsTable: (
      props: React.ComponentProps<typeof actual.UnidentifiedDepositsTable>
    ) => {
      clientProps.items.push(props as unknown as Record<string, unknown>);
      return <actual.UnidentifiedDepositsTable {...props} />;
    },
  };
});

import OtherTrustCreditorsPage from "@/app/(app)/org/[slug]/trust-accounting/other-creditors/page";
import { unserializableProps } from "../helpers/rsc-props";
import { A, B, I, X } from "../helpers/trust-accounts";

const PAGE = "/org/acme/trust-accounting/other-creditors";
const YEAR = Number(todayInSA().slice(0, 4));

const creditorAccounts = (trustAccountId: string) => [
  {
    id: `fund-${trustAccountId}`,
    trustAccountId,
    accountType: "FUND_INTEREST_AND_CHARGES",
    name: "Fund — interest and charges",
    balance: 300.25,
    inDebit: false,
    asAt: "2026-11-16",
  },
  {
    id: `unidentified-${trustAccountId}`,
    trustAccountId,
    accountType: "UNIDENTIFIED_DEPOSITS",
    name: "Unidentified deposits",
    balance: 300,
    inDebit: false,
    asAt: "2026-11-16",
  },
];

const ITEM = {
  id: "ud-1",
  trustAccountId: "acc-a",
  receivedDate: "2026-11-03",
  bankDescription: "CREDIT TRANSFER J SMITH",
  bankReference: "REF-9921",
  amount: 300,
  status: "HELD",
  ageDays: 14,
  olderThanOneYear: false,
  allocatedClientId: null,
  allocatedClientName: null,
  allocatedMatterId: null,
  allocatedMatterName: null,
  resolutionTransactionId: null,
  resolutionStatus: null,
  resolvedDate: null,
  bankStatementLineId: "line-9",
  notes: null,
};

const MEMO = {
  id: "m-1",
  trustAccountId: "acc-a",
  periodMonth: `${YEAR}-01-01`,
  grossInterest: 1234.56,
  grossCharges: 115,
  chargesVat: 15,
  sourceNote: "FNB advice",
  recordedBy: "member-1",
  recordedByName: "Alice Owner",
  createdAt: "2026-11-02T08:00:00Z",
  updatedAt: "2026-11-02T08:00:00Z",
};

const pageOf = (content: unknown[], number = 0, totalPages = content.length > 0 ? 1 : 0) => ({
  content,
  page: { totalElements: content.length, totalPages, size: 25, number },
});

type Search = Record<string, string | string[]>;

function pageElement(search: Search = {}) {
  nav.params = new URLSearchParams(
    Object.entries(search).flatMap(([key, value]) => [value].flat().map((v) => [key, v]))
  );
  return OtherTrustCreditorsPage({
    params: Promise.resolve({ slug: "acme" }),
    searchParams: Promise.resolve(search as Record<string, string>),
  });
}

async function renderPage(search: Search = {}) {
  return render(await pageElement(search));
}

const chip = () => screen.getByTestId("trust-account-chip");
const pagerLink = (section: string, name: string) =>
  within(screen.getByTestId(section)).getByRole("link", { name }).getAttribute("href");

async function switchTo(name: RegExp) {
  const user = userEvent.setup();
  await user.click(screen.getByRole("combobox", { name: "Trust account" }));
  await user.click(await screen.findByRole("option", { name }));
}

/** Every read of the page went to this account. */
function expectRead(accountId: string) {
  expect(actions.fetchCreditorAccounts.mock.calls).toEqual([[accountId]]);
  expect(actions.fetchCreditorLedgerRows.mock.calls[0][0]).toBe(`fund-${accountId}`);
  expect(actions.fetchUnidentifiedDeposits.mock.calls[0][0]).toBe(accountId);
  expect(actions.fetchInterestMemos.mock.calls[0][0]).toBe(accountId);
  expect(actions.fetchLockedMonths.mock.calls[0][0]).toBe(accountId);
}

describe("Other trust creditors — the account in view (679B)", () => {
  beforeEach(() => {
    mockFetchTrustAccounts.mockResolvedValue([A, B, I, X]);
    mockListClients.mockResolvedValue([]);
    actions.fetchCreditorAccounts.mockImplementation(async (id: string) => creditorAccounts(id));
    actions.fetchCreditorLedgerRows.mockResolvedValue(pageOf([]));
    actions.fetchUnidentifiedDeposits.mockResolvedValue(pageOf([ITEM]));
    actions.fetchInterestMemos.mockResolvedValue([MEMO]);
    actions.fetchLockedMonths.mockResolvedValue([]);
  });

  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
    for (const props of Object.values(clientProps)) props.length = 0;
    nav.params = new URLSearchParams();
  });

  it("opens on the default account, named", async () => {
    await renderPage();
    expect(mockFetchTrustAccounts.mock.calls).toEqual([[{ includeClosed: true }]]);
    expectRead("acc-a");
    expect(chip()).toHaveTextContent(/^Main Trust · ••••7890$/);
  });

  it.each([
    ["acc-b", "Second Trust · ••••2222"],
    ["acc-i", "Fixed Deposit · ••••4444"],
  ])("?account=%s reads that account's, an investment account's too", async (account, label) => {
    await renderPage({ account });
    expectRead(account);
    expect(chip().textContent).toBe(label);
    expect(screen.queryByTestId("trust-account-notice")).not.toBeInTheDocument();
  });

  it.each([["foreign"], ["all"]])("account=%s opens the default with a notice", async (account) => {
    await renderPage({ account });
    expect(screen.getByTestId("trust-account-notice")).toHaveTextContent(
      /^That trust account isn't available here\. Showing Main Trust · ••••7890\.$/
    );
    expectRead("acc-a");
  });

  it("with no banking account open, the first open account", async () => {
    mockFetchTrustAccounts.mockResolvedValue([X, I]);
    await renderPage();
    expectRead("acc-i");
    expect(chip()).toHaveTextContent("Fixed Deposit · ••••4444");
  });

  it("a closed account is read-only: no memo, no correction, no allocation, no payment", async () => {
    await renderPage({ account: "acc-x" });
    expectRead("acc-x");
    expect(screen.getByTestId("trust-account-notice")).toHaveTextContent(
      /^Old Trust · ••••5555 is closed\. Its history is read-only\.$/
    );
    expect(screen.getByText("CREDIT TRANSFER J SMITH")).toBeInTheDocument();
    expect(screen.getByText("FNB advice")).toBeInTheDocument();
    for (const testId of [
      "record-interest-memo-btn",
      "correct-interest-memo-btn-m-1",
      "allocate-btn-ud-1",
      "pay-to-fund-btn-ud-1",
    ]) {
      expect(screen.queryByTestId(testId)).not.toBeInTheDocument();
    }
    expect(mockListClients).not.toHaveBeenCalled();
    cleanup();

    await renderPage({ account: "acc-b" });
    for (const testId of [
      "record-interest-memo-btn",
      "correct-interest-memo-btn-m-1",
      "allocate-btn-ud-1",
      "pay-to-fund-btn-ud-1",
    ]) {
      expect(screen.getByTestId(testId)).toBeInTheDocument();
    }
  });

  it("empty lists invite a record only where one can be made", async () => {
    actions.fetchUnidentifiedDeposits.mockResolvedValue(pageOf([]));
    actions.fetchInterestMemos.mockResolvedValue([]);
    const texts = () =>
      ["fund-ledger-empty", "interest-memos-empty", "unidentified-deposits-empty"].map(
        (id) => screen.getByTestId(id).textContent
      );

    await renderPage({ account: "acc-x" });
    expect(texts()).toEqual([
      "No entries on the Fund ledger yet.",
      `No memos for ${YEAR}.`,
      "No unidentified deposits.",
    ]);
    cleanup();

    const inviting = [
      "No entries on the Fund ledger yet. Record interest, transfers and bank charges from the bank statement when you reconcile.",
      `No memos for ${YEAR}. Record one when the bank swept interest or charges at source.`,
      "No unidentified deposits. Record an unknown credit from the bank statement when you reconcile.",
    ];
    await renderPage({ account: "acc-b" });
    expect(texts()).toEqual(inviting);
    cleanup();

    // An unidentified deposit cannot be recorded on an investment account
    await renderPage({ account: "acc-i" });
    expect(texts()).toEqual([...inviting.slice(0, 2), "No unidentified deposits."]);
  });

  it("both pagers and the year links carry the account and the closed toggle", async () => {
    actions.fetchCreditorLedgerRows.mockResolvedValue(pageOf([], 1, 3));
    actions.fetchUnidentifiedDeposits.mockResolvedValue(pageOf([ITEM], 1, 3));
    const scope = "account=acc-b&closed=1";
    await renderPage({ account: "acc-b", closed: "1", page: "1", itemsPage: "1" });

    expect(pagerLink("fund-ledger-section", "Next")).toBe(
      `${PAGE}?account=acc-b&page=2&itemsPage=1&closed=1`
    );
    expect(pagerLink("unidentified-deposits-section", "Next")).toBe(
      `${PAGE}?account=acc-b&page=1&itemsPage=2&closed=1`
    );
    expect(pagerLink("unidentified-deposits-section", "Previous")).toBe(
      `${PAGE}?account=acc-b&page=1&closed=1`
    );
    const year = new URL(
      screen.getByTestId("interest-memos-previous-year").getAttribute("href")!,
      "http://x"
    ).searchParams;
    expect(Object.fromEntries(year)).toEqual({
      ...Object.fromEntries(new URLSearchParams(scope)),
      page: "1",
      itemsPage: "1",
      memoYear: String(YEAR - 1),
    });
  });

  it("they name the account in view when the URL has none, never a repeated one", async () => {
    actions.fetchUnidentifiedDeposits.mockResolvedValue(pageOf([ITEM], 0, 3));
    await renderPage();
    expect(pagerLink("unidentified-deposits-section", "Next")).toBe(
      `${PAGE}?account=acc-a&page=0&itemsPage=1`
    );
    cleanup();
    await renderPage({ account: ["acc-b", "acc-a"] });
    expect(pagerLink("unidentified-deposits-section", "Next")).toBe(
      `${PAGE}?account=acc-b&page=0&itemsPage=1`
    );
  });

  it("switching drops both pages and keeps the year", async () => {
    await renderPage({
      page: "2",
      itemsPage: "3",
      memoYear: String(YEAR - 1),
      closed: "1",
    });
    await switchTo(/Fixed Deposit/);
    expect(nav.replace.mock.calls).toEqual([
      [`${PAGE}?memoYear=${YEAR - 1}&closed=1&account=acc-i`, { scroll: false }],
    ]);
  });

  it.each([
    ["allocate-btn-ud-1", "On: Second Trust · ••••2222"],
    ["pay-to-fund-btn-ud-1", "From: Second Trust · ••••2222"],
  ])("%s's dialog names the account", async (button, line) => {
    await renderPage({ account: "acc-b" });
    fireEvent.click(screen.getByTestId(button));
    const dialog = await screen.findByRole("dialog");
    expect(within(dialog).getByTestId("dialog-account-line").textContent).toBe(line);
  });

  it.each([["allocate-btn-ud-1"], ["pay-to-fund-btn-ud-1"], ["record-interest-memo-btn"]])(
    "another account in view closes the dialog %s opened",
    async (button) => {
      const { rerender } = await renderPage({ account: "acc-a" });
      fireEvent.click(screen.getByTestId(button));
      expect(await screen.findByRole("dialog")).toBeInTheDocument();

      rerender(await pageElement({ account: "acc-b" }));
      expect(chip()).toHaveTextContent("Second Trust");
      expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
    }
  );

  it("a refresh of the same account keeps the memo dialog open", async () => {
    const { rerender } = await renderPage({ account: "acc-b" });
    fireEvent.click(screen.getByTestId("record-interest-memo-btn"));
    expect(await screen.findByRole("dialog")).toBeInTheDocument();
    rerender(await pageElement({ account: "acc-b" }));
    expect(screen.getByRole("dialog")).toBeInTheDocument();
  });

  it("no open account at all: the empty state, nothing read", async () => {
    mockFetchTrustAccounts.mockResolvedValue([X]);
    await renderPage();
    expect(
      screen.getByRole("heading", { name: "No open trust banking account" })
    ).toBeInTheDocument();
    expect(screen.queryByTestId("trust-account-chip")).not.toBeInTheDocument();
    expect(actions.fetchCreditorAccounts).not.toHaveBeenCalled();
  });

  it("the accounts cannot be read: the error card, no empty state", async () => {
    mockFetchTrustAccounts.mockRejectedValue(new Error("boom"));
    await renderPage();
    expect(screen.getByTestId("error-state")).toBeInTheDocument();
    expect(screen.queryByText("No open trust banking account")).not.toBeInTheDocument();
  });

  it("hands the client components plain data and no full account number (HB-10)", async () => {
    await renderPage({ account: "acc-b", closed: "1" });
    expect(unserializableProps(clientProps.switcher[0], new Set())).toEqual([]);
    expect(unserializableProps(clientProps.items[0], new Set(["empty"]))).toEqual([]);
    const items: Record<string, unknown> = { ...clientProps.items[0], empty: undefined };
    for (const props of [clientProps.switcher[0], items]) {
      const payload = JSON.stringify(props);
      expect(payload).not.toContain('accountNumber"');
      for (const { accountNumber } of [A, B, I, X]) expect(payload).not.toContain(accountNumber);
    }
    expect(items.account).toMatchObject({ id: "acc-b", accountNumberLast4: "2222" });
  });
});
