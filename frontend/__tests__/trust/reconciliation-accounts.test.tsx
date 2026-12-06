import type React from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { act, cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { SWRConfig } from "swr";

// Phase 95 679B: Trust › Reconciliation (history, wizard, monthly list) on the account in view
// (kind `any`, FD-15); a closed account's screens are read-only (D-45).

vi.mock("server-only", () => ({}));

const actions = vi.hoisted(() => ({
  fetchReconciliations: vi.fn(),
  fetchBankStatements: vi.fn(),
  fetchBankStatement: vi.fn(),
  fetchMonthlyList: vi.fn(),
  uploadBankStatement: vi.fn(),
  autoMatch: vi.fn(),
  createReconciliation: vi.fn(),
  calculateReconciliation: vi.fn(),
  completeReconciliation: vi.fn(),
  discardReconciliation: vi.fn(),
  fetchFinalReconciliation: vi.fn(),
}));
vi.mock("@/app/(app)/org/[slug]/trust-accounting/reconciliation/actions", () => ({
  ...actions,
  manualMatch: vi.fn(),
  unmatch: vi.fn(),
  excludeLine: vi.fn(),
  recordFromStatement: vi.fn(),
  discardBankStatement: vi.fn(),
}));

const mockFetchTrustAccounts = vi.hoisted(() => vi.fn());
vi.mock("@/app/(app)/org/[slug]/trust-accounting/actions", () => ({
  fetchTrustAccounts: (...args: unknown[]) => mockFetchTrustAccounts(...args),
  fetchTrustTransactionTypes: vi.fn().mockResolvedValue([]),
}));
const mockFetchTransactions = vi.hoisted(() => vi.fn());
vi.mock("@/app/(app)/org/[slug]/trust-accounting/transactions/actions", () => ({
  fetchTransactions: (...args: unknown[]) => mockFetchTransactions(...args),
}));
const mockFetchInvestments = vi.hoisted(() => vi.fn());
vi.mock("@/app/(app)/org/[slug]/trust-accounting/investments/actions", () => ({
  fetchInterestEligibleInvestments: (...args: unknown[]) => mockFetchInvestments(...args),
}));

vi.mock("@/lib/api/settings", () => ({
  getOrgSettings: vi.fn().mockResolvedValue({
    enabledModules: ["trust_accounting"],
    defaultCurrency: "ZAR",
  }),
}));
vi.mock("@/lib/api/capabilities", () => ({
  fetchMyCapabilities: vi.fn().mockResolvedValue({
    capabilities: [],
    isAdmin: false,
    isOwner: true,
  }),
}));
const mockRethrow = vi.hoisted(() => vi.fn());
vi.mock("@/lib/auth/expiry-server", () => ({
  rethrowOnExpiredSession: (...args: unknown[]) => mockRethrow(...args),
}));

const nav = vi.hoisted(() => ({
  push: vi.fn(),
  refresh: vi.fn(),
  replace: vi.fn(),
  pathname: "",
  params: new URLSearchParams(),
}));
vi.mock("next/navigation", () => ({
  notFound: () => {
    throw new Error("NEXT_NOT_FOUND");
  },
  useRouter: () => ({
    push: nav.push,
    refresh: nav.refresh,
    replace: nav.replace,
    prefetch: vi.fn(),
  }),
  usePathname: () => nav.pathname,
  useSearchParams: () => nav.params,
}));

// The client components the server pages feed (RSC boundary): captured, still rendered
const clientProps = vi.hoisted(() => ({
  switcher: [] as Record<string, unknown>[],
  history: [] as Record<string, unknown>[],
  statements: [] as Record<string, unknown>[],
  wizard: [] as Record<string, unknown>[],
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
vi.mock("@/components/trust/reconciliations-data-table", async (importOriginal) => {
  const actual =
    await importOriginal<typeof import("@/components/trust/reconciliations-data-table")>();
  return {
    ...actual,
    ReconciliationsDataTable: (
      props: React.ComponentProps<typeof actual.ReconciliationsDataTable>
    ) => {
      clientProps.history.push(props as unknown as Record<string, unknown>);
      return <actual.ReconciliationsDataTable {...props} />;
    },
    OpenStatementsDataTable: (
      props: React.ComponentProps<typeof actual.OpenStatementsDataTable>
    ) => {
      clientProps.statements.push(props as unknown as Record<string, unknown>);
      return <actual.OpenStatementsDataTable {...props} />;
    },
  };
});
vi.mock(
  "@/app/(app)/org/[slug]/trust-accounting/reconciliation/new/ReconciliationWizard",
  async (importOriginal) => {
    const actual =
      await importOriginal<
        typeof import("@/app/(app)/org/[slug]/trust-accounting/reconciliation/new/ReconciliationWizard")
      >();
    return {
      ...actual,
      ReconciliationWizard: (props: React.ComponentProps<typeof actual.ReconciliationWizard>) => {
        clientProps.wizard.push(props as unknown as Record<string, unknown>);
        return <actual.ReconciliationWizard {...props} />;
      },
    };
  }
);

import ReconciliationListPage from "@/app/(app)/org/[slug]/trust-accounting/reconciliation/page";
import NewReconciliationPage from "@/app/(app)/org/[slug]/trust-accounting/reconciliation/new/page";
import MonthlyListPage from "@/app/(app)/org/[slug]/trust-accounting/reconciliation/lists/[listId]/page";
import { fetchMyCapabilities } from "@/lib/api/capabilities";
import { formatLocalDate } from "@/lib/format";
import { unserializableProps } from "../helpers/rsc-props";
import { A, B, I, X } from "../helpers/trust-accounts";

const LIST = "/org/acme/trust-accounting/reconciliation";
const NEW = `${LIST}/new`;
const FALLBACK = /^That trust account isn't available here\. Showing Main Trust · ••••7890\.$/;
const CLOSED = /^Old Trust · ••••5555 is closed\. Its history is read-only\.$/;
const SWITCH_CONFIRMATION =
  "Switch to another trust account? You leave this reconciliation before it is complete. Anything already imported, matched or recorded stays on its own account.";

const recon = (overrides: Record<string, unknown> = {}) => ({
  id: "recon-1",
  trustAccountId: "acc-b",
  periodEnd: "2026-10-31",
  bankStatementId: "stmt-1",
  bankBalance: 100,
  outstandingDeposits: 0,
  outstandingPayments: 0,
  adjustedBankBalance: 100,
  cashbookBalance: 100,
  clientLedgerTotal: 100,
  creditorBreakdown: {
    clientLedgers: 100,
    investmentCreditors: 0,
    fundInterestAndCharges: 0,
    unidentifiedDeposits: 0,
    otherNonClient: 0,
    interAccount: 0,
    total: 100,
  },
  bankToCashbookDifference: 0,
  cashbookToCreditorsDifference: 0,
  difference: 0,
  excludedLinesTotal: 0,
  unresolvedLineCount: 0,
  isBalanced: true,
  integrityFlags: [],
  status: "COMPLETED",
  completedBy: "member-1",
  completedAt: "2026-11-02T14:00:00Z",
  monthlyListId: "list-1",
  notes: null,
  createdAt: "2026-11-01T00:00:00Z",
  updatedAt: "2026-11-02T14:00:00Z",
  ...overrides,
});

const line = (overrides: Record<string, unknown> = {}) => ({
  id: "line-1",
  lineNumber: 1,
  transactionDate: "2026-10-20",
  description: "BANK CREDIT",
  reference: "R-1",
  amount: 100,
  runningBalance: 100,
  matchStatus: "UNMATCHED",
  trustTransactionId: null,
  matchConfidence: null,
  classification: null,
  classificationLabel: null,
  suggestedClassification: null,
  createdTransactionIds: [],
  ...overrides,
});

const statement = (id: string, overrides: Record<string, unknown> = {}) => ({
  id,
  trustAccountId: "acc-a",
  periodStart: "2026-10-01",
  periodEnd: "2026-10-31",
  openingBalance: 0,
  closingBalance: 100,
  fileName: `${id}.csv`,
  format: "CSV",
  lineCount: 1,
  matchedCount: 0,
  status: "IMPORTED",
  importedBy: "member-1",
  createdAt: "2026-11-01T00:00:00Z",
  updatedAt: "2026-11-01T00:00:00Z",
  lines: [line()],
  ...overrides,
});

type Search = Record<string, string | string[]>;

function at(pathname: string, search: Search) {
  nav.pathname = pathname;
  nav.params = new URLSearchParams(
    Object.entries(search).flatMap(([key, value]) => [value].flat().map((v) => [key, v]))
  );
  return Promise.resolve(search as Record<string, string>);
}
const params = Promise.resolve({ slug: "acme" });
const listElement = (search: Search = {}) =>
  ReconciliationListPage({ params, searchParams: at(LIST, search) });
const newElement = (search: Search = {}) =>
  NewReconciliationPage({ params, searchParams: at(NEW, search) });
const renderList = async (search: Search = {}) => render(await listElement(search));
// Its own SWR cache: another test's answer must not stand in for a read
const FreshSWR = ({ children }: { children: React.ReactNode }) => (
  <SWRConfig value={{ provider: () => new Map() }}>{children}</SWRConfig>
);
const renderNew = async (search: Search = {}) =>
  render(await newElement(search), { wrapper: FreshSWR });

const chip = () => screen.getByTestId("trust-account-chip");

async function switchTo(name: RegExp) {
  const user = userEvent.setup();
  await user.click(screen.getByRole("combobox", { name: "Trust account" }));
  await user.click(await screen.findByRole("option", { name }));
}

function expectNoFullNumber(props: unknown) {
  const payload = JSON.stringify(props);
  expect(payload).not.toContain('accountNumber"');
  for (const { accountNumber } of [A, B, I, X]) expect(payload).not.toContain(accountNumber);
}

beforeEach(() => {
  mockFetchTrustAccounts.mockResolvedValue([A, B, I, X]);
  mockFetchTransactions.mockResolvedValue({
    content: [],
    totalElements: 0,
    totalPages: 0,
    pageSize: 1000,
    pageNumber: 0,
  });
  mockFetchInvestments.mockResolvedValue([]);
  // Each account has its own reconciliation and locked list
  actions.fetchReconciliations.mockImplementation(async (id: string) => ({
    content: [recon({ id: `recon-${id}`, trustAccountId: id, monthlyListId: `list-${id}` })],
    totalElements: 41,
    totalPages: 3,
    pageSize: 20,
    pageNumber: 0,
  }));
  actions.fetchBankStatements.mockImplementation(async (id: string) => [statement(`stmt-${id}`)]);
  actions.fetchBankStatement.mockResolvedValue(statement("stmt-1"));
  actions.uploadBankStatement.mockResolvedValue({ success: true, data: statement("stmt-1") });
  actions.autoMatch.mockResolvedValue({
    success: true,
    data: { totalLines: 1, autoMatched: 0, alreadyMatched: 0, unmatched: 1 },
  });
  // RG-a: by default the closed account has nothing left to reconcile (read-only, as before)
  actions.fetchFinalReconciliation.mockImplementation(async (id: string) => ({
    trustAccountId: id,
    closedDate: id === "acc-x" ? "2026-11-01" : null,
    closingMonthEnd: id === "acc-x" ? "2026-11-30" : null,
    months: [],
  }));
  const draft = recon({ status: "DRAFT", isBalanced: false, unresolvedLineCount: 1 });
  actions.createReconciliation.mockResolvedValue({ success: true, data: draft });
  actions.calculateReconciliation.mockResolvedValue({ success: true, data: draft });
});

afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
  vi.clearAllMocks();
  mockRethrow.mockReset();
  for (const props of Object.values(clientProps)) props.length = 0;
  nav.params = new URLSearchParams();
});

describe("Reconciliation history — the account in view (679B)", () => {
  const readAccounts = () => actions.fetchReconciliations.mock.calls.map((call) => call[0]);

  it("opens on the default account, named", async () => {
    await renderList();
    expect(mockFetchTrustAccounts.mock.calls).toEqual([[{ includeClosed: true }]]);
    expect(readAccounts()).toEqual(["acc-a"]);
    expect(chip()).toHaveTextContent(/^Main Trust · ••••7890$/);
    expect(screen.getByTestId("new-reconciliation-btn")).toHaveAttribute(
      "href",
      `${NEW}?account=acc-a`
    );
  });

  it.each([
    ["acc-b", "Second Trust · ••••2222"],
    ["acc-i", "Fixed Deposit · ••••4444"],
  ])("?account=%s reads that account's; every link carries it", async (account, label) => {
    await renderList({ account, closed: "1" });

    expect(readAccounts()).toEqual([account]);
    expect(chip().textContent).toBe(label);
    expect(screen.queryByTestId("trust-account-notice")).not.toBeInTheDocument();
    expect(screen.getByTestId("new-reconciliation-btn")).toHaveAttribute(
      "href",
      `${NEW}?account=${account}`
    );
    expect(screen.getByTestId(`list-locked-recon-${account}`)).toHaveAttribute(
      "href",
      `${LIST}/lists/list-${account}?account=${account}`
    );
    expect(screen.getByRole("link", { name: "Next" })).toHaveAttribute(
      "href",
      `${LIST}?account=${account}&closed=1&page=1`
    );
  });

  it.each([["foreign"], ["all"]])("account=%s opens the default with a notice", async (account) => {
    await renderList({ account });
    expect(screen.getByTestId("trust-account-notice")).toHaveTextContent(FALLBACK);
    expect(readAccounts()).toEqual(["acc-a"]);
  });

  it("a closed account: its history and notice, nothing to start (D-45)", async () => {
    actions.fetchReconciliations.mockResolvedValue({
      content: [],
      totalElements: 0,
      totalPages: 0,
      pageSize: 20,
      pageNumber: 0,
    });
    await renderList({ account: "acc-x" });

    expect(readAccounts()).toEqual(["acc-x"]);
    expect(screen.getByTestId("trust-account-notice")).toHaveTextContent(CLOSED);
    expect(screen.queryByTestId("new-reconciliation-btn")).not.toBeInTheDocument();
    expect(screen.getByText("No reconciliations yet.")).toBeInTheDocument();
  });

  it("the open statements of every open account, labelled, and of no closed one", async () => {
    await renderList({ account: "acc-b" });

    expect(actions.fetchBankStatements.mock.calls).toEqual([["acc-a"], ["acc-b"], ["acc-i"]]);
    for (const [id, label] of [
      ["acc-a", "Main Trust · ••••7890"],
      ["acc-b", "Second Trust · ••••2222"],
      ["acc-i", "Fixed Deposit · ••••4444"],
    ]) {
      const row = screen.getByTestId(`open-statement-row-stmt-${id}`);
      expect(within(row).getByText(label)).toBeInTheDocument();
    }
    expect(screen.queryByTestId("open-statement-row-stmt-acc-x")).not.toBeInTheDocument();
  });

  it("switching drops the page", async () => {
    await renderList({ page: "2", closed: "1" });
    await switchTo(/Fixed Deposit/);
    expect(nav.replace.mock.calls).toEqual([[`${LIST}?closed=1&account=acc-i`, { scroll: false }]]);
  });

  it("no open account at all: the empty state, nothing read", async () => {
    mockFetchTrustAccounts.mockResolvedValue([X]);
    await renderList();
    expect(
      screen.getByRole("heading", { name: "No open trust banking account" })
    ).toBeInTheDocument();
    expect(screen.queryByTestId("new-reconciliation-btn")).not.toBeInTheDocument();
    expect(actions.fetchReconciliations).not.toHaveBeenCalled();
    expect(actions.fetchBankStatements).not.toHaveBeenCalled();
  });

  it.each([
    ["an account in view", [A, B, I, X]],
    ["no open account at all", [X]],
  ])(
    "links to Trust creditors, all accounts for a VIEW_TRUST-only member (683A): %s",
    async (_case, accounts) => {
      vi.mocked(fetchMyCapabilities).mockResolvedValueOnce({
        capabilities: ["VIEW_TRUST"],
        isAdmin: false,
        isOwner: false,
      } as unknown as Awaited<ReturnType<typeof fetchMyCapabilities>>);
      mockFetchTrustAccounts.mockResolvedValue(accounts);
      await renderList();

      const link = screen.getByTestId("firm-creditor-list-link");
      expect(link).toHaveTextContent(/^Trust creditors, all accounts$/);
      expect(link).toHaveAttribute("href", `${LIST}/all-accounts`);
      expect(screen.queryByTestId("new-reconciliation-btn")).not.toBeInTheDocument();
    }
  );

  it("hands the client components plain data and no full account number (HB-10)", async () => {
    await renderList({ account: "acc-b", closed: "1" });
    for (const props of [
      clientProps.switcher[0],
      clientProps.history[0],
      clientProps.statements[0],
    ]) {
      expect(unserializableProps(props, new Set(["empty"]))).toEqual([]);
      expectNoFullNumber({ ...props, empty: undefined });
    }
  });
});

describe("New Reconciliation — the account in view (679B)", () => {
  const csv = () => new File(["csv"], "october.csv", { type: "text/csv" });

  async function toUpload() {
    fireEvent.change(screen.getByTestId("period-end-input"), { target: { value: "2026-10-31" } });
    fireEvent.click(screen.getByTestId("step-next-btn"));
    return screen.findByTestId("file-input");
  }

  async function toAutoMatch() {
    fireEvent.change(await toUpload(), { target: { files: [csv()] } });
    await waitFor(() => expect(screen.getByTestId("step-next-btn")).toBeEnabled());
    fireEvent.click(screen.getByTestId("step-next-btn"));
    return screen.findByTestId("auto-match-btn");
  }

  async function toReview() {
    fireEvent.click(await toAutoMatch());
    expect(await screen.findByText("Auto-matched 0 lines")).toBeInTheDocument();
    fireEvent.click(screen.getByTestId("step-next-btn"));
    return screen.findByTestId("reconciliation-split-pane");
  }

  function stubConfirm(answer: boolean) {
    const confirm = vi.fn(() => answer);
    vi.stubGlobal("confirm", confirm);
    return confirm;
  }

  it("opens on the default account; the switcher replaces the account select", async () => {
    await renderNew();
    expect(mockFetchTrustAccounts.mock.calls).toEqual([[{ includeClosed: true }]]);
    expect(chip()).toHaveTextContent(/^Main Trust · ••••7890$/);
    expect(screen.queryByTestId("account-select")).not.toBeInTheDocument();
    expect(screen.getByTestId("trust-account-switcher")).toBeInTheDocument();
    expect(screen.getByTestId("step-select")).toBeInTheDocument();
    expect(screen.getByTestId("step-next-btn")).toBeDisabled();
  });

  it.each([
    ["acc-b", "Second Trust · ••••2222"],
    ["acc-i", "Fixed Deposit · ••••4444"],
  ])("?account=%s reconciles that account, from upload to review", async (account, label) => {
    await renderNew({ account });
    expect(chip().textContent).toBe(label);
    await toReview();

    expect(actions.uploadBankStatement.mock.calls[0][0]).toBe(account);
    expect(new Set(mockFetchTransactions.mock.calls.map((call) => call[0]))).toEqual(
      new Set([account])
    );
    expect(actions.createReconciliation.mock.calls[0][0]).toBe(account);
  });

  it("names the account in the record-from-statement dialog", async () => {
    await renderNew({ account: "acc-b" });
    await toReview();
    fireEvent.click(screen.getByTestId("bank-line-line-1"));
    fireEvent.click(await screen.findByTestId("record-btn-line-1"));
    const dialog = await screen.findByTestId("record-from-statement-dialog");
    expect(within(dialog).getByTestId("dialog-account-line").textContent).toBe(
      "On: Second Trust · ••••2222"
    );
  });

  it("the section of the account in view decides whether investments are read", async () => {
    await renderNew({ account: "acc-i" });
    await waitFor(() => expect(mockFetchInvestments).toHaveBeenCalledWith("acc-i"));
    cleanup();
    mockFetchInvestments.mockClear();
    await renderNew({ account: "acc-b" });
    expect(mockFetchInvestments).not.toHaveBeenCalled();
  });

  it("Back, Done and the locked list carry the account", async () => {
    const balanced = recon({ status: "DRAFT", isBalanced: true });
    const matched = statement("stmt-1", {
      lines: [line({ matchStatus: "AUTO_MATCHED", trustTransactionId: "tx-1" })],
    });
    actions.fetchBankStatement.mockResolvedValue(matched);
    actions.calculateReconciliation.mockResolvedValue({ success: true, data: balanced });
    actions.completeReconciliation.mockResolvedValue({ success: true, data: recon() });
    await renderNew({ account: "acc-b" });
    fireEvent.click(screen.getByRole("button", { name: "Back to Reconciliation" }));
    expect(nav.push).toHaveBeenLastCalledWith(`${LIST}?account=acc-b`);

    await toReview();
    fireEvent.click(screen.getByTestId("complete-reconciliation-btn"));
    expect(await screen.findByTestId("view-locked-list")).toHaveAttribute(
      "href",
      `${LIST}/lists/list-1?account=acc-b`
    );
    nav.push.mockClear();
    fireEvent.click(screen.getByRole("button", { name: "Done" }));
    expect(nav.push.mock.calls).toEqual([[`${LIST}?account=acc-b`]]);

    // Complete: nothing to lose, so nothing to ask
    const confirm = stubConfirm(false);
    await switchTo(/Main Trust/);
    expect(confirm).not.toHaveBeenCalled();
    expect(nav.replace).toHaveBeenCalledTimes(1);
  });

  describe("while Complete runs (F-679B-22)", () => {
    // The completion's answer, held until the test gives it
    let answer: (result: Record<string, unknown>) => void = () => {};

    async function startCompleting() {
      const balanced = recon({ status: "DRAFT", isBalanced: true });
      actions.fetchBankStatement.mockResolvedValue(
        statement("stmt-1", {
          lines: [line({ matchStatus: "AUTO_MATCHED", trustTransactionId: "tx-1" })],
        })
      );
      actions.calculateReconciliation.mockResolvedValue({ success: true, data: balanced });
      actions.completeReconciliation.mockReturnValue(
        new Promise((resolve) => {
          answer = resolve;
        })
      );
      await renderNew({ account: "acc-b" });
      await toReview();
      fireEvent.click(screen.getByTestId("complete-reconciliation-btn"));
      await waitFor(() => expect(actions.completeReconciliation).toHaveBeenCalledTimes(1));
      expect(screen.getByTestId("complete-reconciliation-btn")).toHaveTextContent("Completing...");
    }

    it("nothing leaves the review step, and the completion screen is shown when it succeeds", async () => {
      await startCompleting();

      const back = screen.getByRole("button", { name: "Back" });
      expect(back).toBeDisabled();
      expect(screen.getByRole("button", { name: "Back to Reconciliation" })).toBeDisabled();
      expect(screen.queryByTestId("discard-draft-btn")).not.toBeInTheDocument();

      // Back pressed anyway: still on the review step, no period end to change
      fireEvent.click(back);
      fireEvent.click(screen.getByRole("button", { name: "Back to Reconciliation" }));
      expect(screen.getByTestId("reconciliation-split-pane")).toBeInTheDocument();
      expect(screen.queryByTestId("period-end-input")).not.toBeInTheDocument();
      expect(nav.push).not.toHaveBeenCalled();

      // Another account is refused without asking: the answer would land on no wizard
      const confirm = stubConfirm(true);
      await switchTo(/Main Trust/);
      expect(confirm).not.toHaveBeenCalled();
      expect(nav.replace).not.toHaveBeenCalled();

      await act(async () => answer({ success: true, data: recon() }));
      expect(await screen.findByTestId("step-complete")).toBeInTheDocument();
      expect(screen.getByTestId("view-locked-list")).toHaveAttribute(
        "href",
        `${LIST}/lists/list-1?account=acc-b`
      );
    });

    it("a refusal is shown on the review step, and Back works again", async () => {
      await startCompleting();
      await act(async () =>
        answer({
          success: false,
          errorTitle: "Reconciliation cannot be completed",
          error: "The reconciliation does not balance.",
        })
      );
      expect(await screen.findByTestId("reconciliation-error-title")).toHaveTextContent(
        "Reconciliation cannot be completed"
      );
      expect(screen.getByTestId("reconciliation-split-pane")).toBeInTheDocument();
      expect(screen.getByRole("button", { name: "Back" })).toBeEnabled();
      expect(screen.getByRole("button", { name: "Back to Reconciliation" })).toBeEnabled();
    });
  });

  it("step 1 with no statement switches without asking", async () => {
    const confirm = stubConfirm(false);
    await renderNew({ account: "acc-a" });
    fireEvent.change(screen.getByTestId("period-end-input"), { target: { value: "2026-10-31" } });
    await switchTo(/Second Trust/);
    expect(confirm).not.toHaveBeenCalled();
    expect(nav.replace).toHaveBeenCalledWith(`${NEW}?account=acc-b`, { scroll: false });
  });

  it.each([
    ["2", toUpload],
    ["3", toAutoMatch],
    ["4", toReview],
  ])("step %s asks before a switch: no keeps it, yes switches", async (_step, advance) => {
    await renderNew({ account: "acc-a" });
    await advance();

    const confirm = stubConfirm(false);
    await switchTo(/Second Trust/);
    expect(confirm.mock.calls).toEqual([[SWITCH_CONFIRMATION]]);
    expect(nav.replace).not.toHaveBeenCalled();
    expect(screen.getByRole("combobox", { name: "Trust account" })).toHaveTextContent("Main Trust");

    stubConfirm(true);
    await switchTo(/Second Trust/);
    expect(nav.replace.mock.calls).toEqual([[`${NEW}?account=acc-b`, { scroll: false }]]);
  });

  it("back on step 1 with an uploaded statement still asks", async () => {
    await renderNew({ account: "acc-a" });
    fireEvent.change(await toUpload(), { target: { files: [csv()] } });
    await waitFor(() => expect(screen.getByTestId("step-next-btn")).toBeEnabled());
    fireEvent.click(screen.getByRole("button", { name: "Back" }));
    expect(screen.getByTestId("step-select")).toBeInTheDocument();
    const confirm = stubConfirm(false);
    await switchTo(/Second Trust/);
    expect(confirm).toHaveBeenCalledTimes(1);
  });

  it("an upload still running asks too, also from step 1, and no longer once it has failed", async () => {
    let answer: (result: { success: boolean; error: string }) => void = () => {};
    actions.uploadBankStatement.mockReturnValue(
      new Promise((resolve) => {
        answer = resolve;
      })
    );
    await renderNew({ account: "acc-a" });
    fireEvent.change(await toUpload(), { target: { files: [csv()] } });
    await waitFor(() => expect(actions.uploadBankStatement).toHaveBeenCalledTimes(1));
    fireEvent.click(screen.getByRole("button", { name: "Back" }));
    expect(screen.getByTestId("step-select")).toBeInTheDocument();

    const confirm = stubConfirm(false);
    await switchTo(/Second Trust/);
    expect(confirm.mock.calls).toEqual([[SWITCH_CONFIRMATION]]);
    expect(nav.replace).not.toHaveBeenCalled();

    await act(async () => answer({ success: false, error: "refused" }));
    await switchTo(/Second Trust/);
    expect(confirm).toHaveBeenCalledTimes(1);
    expect(nav.replace).toHaveBeenCalledTimes(1);
  });

  it("another account in view starts a fresh wizard: nothing of the one before", async () => {
    const { rerender } = await renderNew({ account: "acc-a" });
    await toAutoMatch();

    rerender(await newElement({ account: "acc-b" }));
    expect(chip()).toHaveTextContent("Second Trust");
    expect(screen.getByTestId("step-select")).toBeInTheDocument();
    expect(screen.getByTestId("period-end-input")).toHaveValue("");

    fireEvent.change(await toUpload(), { target: { files: [csv()] } });
    await waitFor(() => expect(actions.uploadBankStatement).toHaveBeenCalledTimes(2));
    // B's upload names no statement of A as the one it replaces
    expect(actions.uploadBankStatement.mock.calls[1].slice(0, 1)).toEqual(["acc-b"]);
    expect(actions.uploadBankStatement.mock.calls[1][2]).toBeUndefined();
  });

  it("a refresh, and the closed toggle, keep the wizard on its step", async () => {
    const { rerender } = await renderNew({ account: "acc-a" });
    await toAutoMatch();
    rerender(await newElement({ account: "acc-a" }));
    expect(screen.getByTestId("auto-match-btn")).toBeInTheDocument();
    rerender(await newElement({ account: "acc-a", closed: "1" }));
    expect(screen.getByTestId("auto-match-btn")).toBeInTheDocument();
  });

  it.each([["foreign"], ["all"]])("account=%s opens the default with a notice", async (account) => {
    await renderNew({ account });
    expect(screen.getByTestId("trust-account-notice")).toHaveTextContent(FALLBACK);
    expect(chip()).toHaveTextContent("Main Trust");
  });

  it("a closed account: the notice and the way back, no wizard (D-45)", async () => {
    await renderNew({ account: "acc-x" });
    expect(screen.getByTestId("trust-account-notice")).toHaveTextContent(CLOSED);
    expect(within(chip()).getByText("Closed")).toBeInTheDocument();
    expect(screen.queryByTestId("step-select")).not.toBeInTheDocument();
    expect(screen.queryByTestId("step-indicator")).not.toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Back to Reconciliation" })).toHaveAttribute(
      "href",
      `${LIST}?account=acc-x`
    );
  });

  it("no open account at all: the empty state", async () => {
    mockFetchTrustAccounts.mockResolvedValue([X]);
    await renderNew();
    expect(
      screen.getByRole("heading", { name: "No open trust banking account" })
    ).toBeInTheDocument();
    expect(screen.queryByTestId("step-select")).not.toBeInTheDocument();
  });

  it("the accounts cannot be read: the error card", async () => {
    mockFetchTrustAccounts.mockRejectedValue(new Error("boom"));
    await renderNew();
    expect(
      screen.getByText("Failed to load trust accounts. Please try again.")
    ).toBeInTheDocument();
    expect(screen.queryByText("No open trust banking account")).not.toBeInTheDocument();
    expect(screen.queryByTestId("step-select")).not.toBeInTheDocument();
  });

  it.each([["acc-b"], [["acc-b", "acc-a"]]])(
    "the accounts cannot be read: the way back keeps the requested account (%s)",
    async (account) => {
      mockFetchTrustAccounts.mockRejectedValue(new Error("boom"));
      await renderNew({ account });
      expect(screen.getByRole("link", { name: "Back to Reconciliation" })).toHaveAttribute(
        "href",
        `${LIST}?account=acc-b`
      );
    }
  );

  it("an expired session while reading the accounts goes to the re-login flow", async () => {
    mockFetchTrustAccounts.mockRejectedValue(new Error("401"));
    mockRethrow.mockRejectedValue(new Error("NEXT_REDIRECT relogin"));
    await expect(renderNew({ account: "acc-b" })).rejects.toThrow("NEXT_REDIRECT relogin");
  });

  it("with one account there is nothing to switch to, and the chip still names it", async () => {
    mockFetchTrustAccounts.mockResolvedValue([A]);
    await renderNew();
    expect(chip()).toHaveTextContent("Main Trust · ••••7890");
    expect(screen.queryByTestId("trust-account-switcher")).not.toBeInTheDocument();
  });

  it("hands the wizard plain data and no full account number (HB-10)", async () => {
    await renderNew({ account: "acc-i", closed: "1" });
    expect(unserializableProps(clientProps.wizard[0], new Set())).toEqual([]);
    expectNoFullNumber(clientProps.wizard[0]);
    expect(clientProps.wizard[0]).toMatchObject({
      account: { id: "acc-i" },
      accountSection: "S86_4",
    });
  });
});

describe("New Reconciliation — a draft to continue or discard (D-97, FU-95-1)", () => {
  // A draft with a matched line and a line recorded from the statement (OBS F-4)
  const draft = recon({
    id: "draft-1",
    trustAccountId: "acc-b",
    periodEnd: "2026-10-31",
    bankStatementId: "stmt-d",
    status: "DRAFT",
    isBalanced: false,
    completedAt: null,
    completedBy: null,
    monthlyListId: null,
  });
  const draftStatement = statement("stmt-d", {
    trustAccountId: "acc-b",
    fileName: "october-b.csv",
    lineCount: 3,
    matchedCount: 2,
    lines: [
      line({ id: "line-m", matchStatus: "AUTO_MATCHED", trustTransactionId: "tx-1" }),
      line({
        id: "line-r",
        matchStatus: "RECORDED",
        classification: "FUND_INTEREST",
        classificationLabel: "Interest earned",
        trustTransactionId: "tx-2",
        createdTransactionIds: ["tx-2"],
      }),
      line({ id: "line-u" }),
    ],
  });

  beforeEach(() => {
    actions.fetchReconciliations.mockImplementation(async (id: string) => ({
      content:
        id === "acc-b"
          ? [draft, recon({ id: "done-b", trustAccountId: "acc-b", periodEnd: "2026-09-30" })]
          : [],
      totalElements: id === "acc-b" ? 2 : 0,
      totalPages: 1,
      pageSize: 1000,
      pageNumber: 0,
    }));
    actions.fetchBankStatement.mockImplementation(async (id: string) =>
      id === "stmt-d" ? draftStatement : statement(id)
    );
    actions.calculateReconciliation.mockResolvedValue({ success: true, data: draft });
    actions.discardReconciliation.mockResolvedValue({ success: true });
  });

  it("an account with no draft opens on step 1 as before", async () => {
    await renderNew({ account: "acc-a" });
    expect(screen.queryByTestId("draft-resume")).not.toBeInTheDocument();
    expect(screen.getByTestId("step-select")).toBeInTheDocument();
  });

  it("opens on the draft: its period end, statement and what was matched so far; no step 1", async () => {
    await renderNew({ account: "acc-b" });
    const card = screen.getByTestId("draft-resume");
    expect(within(card).getByText("Reconciliation in progress")).toBeInTheDocument();
    expect(screen.getByTestId("draft-period-end")).toHaveTextContent(/^31 Oct 2026$/);
    expect(screen.getByTestId("draft-statement")).toHaveTextContent(
      /^october-b\.csv \(01 Oct 2026 – 31 Oct 2026\)$/
    );
    expect(screen.getByTestId("draft-lines")).toHaveTextContent(
      "1 matched · 1 recorded from the statement · 0 excluded · 1 unmatched"
    );
    expect(screen.queryByTestId("step-select")).not.toBeInTheDocument();
    expect(actions.fetchBankStatement).toHaveBeenCalledWith("stmt-d");
  });

  it("Continue takes it up at the matching step — no new draft, no upload — with Unmatch on the recorded line", async () => {
    await renderNew({ account: "acc-b" });
    fireEvent.click(screen.getByTestId("resume-draft-btn"));
    expect(await screen.findByTestId("reconciliation-split-pane")).toBeInTheDocument();

    expect(actions.createReconciliation).not.toHaveBeenCalled();
    expect(actions.uploadBankStatement).not.toHaveBeenCalled();
    expect(actions.calculateReconciliation.mock.calls[0].slice(0, 2)).toEqual([
      "draft-1",
      "stmt-d",
    ]);
    expect(screen.getByTestId("recorded-badge-line-r")).toBeInTheDocument();
    expect(screen.getByTestId("unmatch-btn-line-r")).toBeEnabled();
    expect(screen.getByTestId("unmatch-btn-line-m")).toBeEnabled();
    expect(screen.getByTestId("discard-draft-btn")).toBeInTheDocument();
  });

  it("a continued draft keeps its period end: step 1 is read-only and says how to change it", async () => {
    await renderNew({ account: "acc-b" });
    fireEvent.click(screen.getByTestId("resume-draft-btn"));
    await screen.findByTestId("reconciliation-split-pane");
    fireEvent.click(screen.getByRole("button", { name: "Back" }));
    fireEvent.click(screen.getByTestId("auto-match-back-btn"));
    fireEvent.click(screen.getByRole("button", { name: "Back" }));

    expect(screen.getByTestId("period-end-input")).toBeDisabled();
    expect(screen.getByTestId("period-end-input")).toHaveValue("2026-10-31");
    expect(screen.getByTestId("period-end-draft")).toHaveTextContent(
      "The draft is to this period end. To reconcile another period end, discard the draft first."
    );
  });

  it("Discard asks first, discards the draft, and starts again from an empty step 1", async () => {
    await renderNew({ account: "acc-b" });
    fireEvent.click(screen.getByTestId("discard-draft-btn"));
    const dialog = await screen.findByTestId("discard-draft-dialog");
    expect(dialog).toHaveTextContent(
      "The draft to 31 Oct 2026 is deleted and its matches are released, so the matched statement lines are unmatched again. Nothing is reversed. A line recorded from the statement must be unmatched first."
    );
    expect(actions.discardReconciliation).not.toHaveBeenCalled();

    fireEvent.click(within(dialog).getByTestId("discard-draft-confirm"));
    await waitFor(() => expect(screen.getByTestId("step-select")).toBeInTheDocument());
    expect(actions.discardReconciliation.mock.calls[0][0]).toBe("draft-1");
    expect(screen.queryByTestId("draft-resume")).not.toBeInTheDocument();
    expect(screen.getByTestId("period-end-input")).toHaveValue("");
    expect(screen.getByTestId("period-end-input")).toBeEnabled();
    expect(nav.refresh).toHaveBeenCalled();
  });

  it("a refused discard keeps the draft and shows the reason in the dialog", async () => {
    const refusal =
      "A line of this draft's statement was recorded from the statement. Unmatch it first (this reverses its entry), then discard the draft.";
    actions.discardReconciliation.mockResolvedValue({ success: false, error: refusal });
    await renderNew({ account: "acc-b" });
    fireEvent.click(screen.getByTestId("discard-draft-btn"));
    fireEvent.click(await screen.findByTestId("discard-draft-confirm"));
    expect(await screen.findByTestId("discard-draft-error")).toHaveTextContent(refusal);
    expect(screen.getByTestId("draft-resume")).toBeInTheDocument();
  });

  it("without MANAGE_TRUST the draft is shown, with no Continue and no Discard", async () => {
    vi.mocked(fetchMyCapabilities).mockResolvedValueOnce({
      capabilities: ["VIEW_TRUST"],
      isAdmin: false,
      isOwner: false,
    } as Awaited<ReturnType<typeof fetchMyCapabilities>>);
    await renderNew({ account: "acc-b" });
    expect(screen.getByTestId("draft-resume")).toBeInTheDocument();
    expect(screen.queryByTestId("resume-draft-btn")).not.toBeInTheDocument();
    expect(screen.queryByTestId("discard-draft-btn")).not.toBeInTheDocument();
    expect(screen.getByTestId("draft-no-manage")).toHaveTextContent(
      "Only a member who manages trust accounts can continue or discard it."
    );
  });

  it("a draft whose statement cannot be read is not continued into an upload: an error with Retry; Retry then continues it", async () => {
    // Round 4 (CodeRabbit Major): continuing into a plain upload would re-point the draft to a new
    // statement and leave the old one's recorded line out of reach (rule 3: no silent takeover)
    actions.fetchBankStatement.mockRejectedValue(new Error("boom"));
    await renderNew({ account: "acc-b" });
    expect(screen.getByTestId("draft-statement")).toHaveTextContent("Could not be loaded");
    expect(screen.queryByTestId("resume-draft-btn")).not.toBeInTheDocument();
    expect(screen.getByTestId("draft-statement-error")).toHaveTextContent(
      "The draft's bank statement could not be loaded, so the draft cannot be continued yet. Try again."
    );
    expect(screen.getByTestId("discard-draft-btn")).toBeInTheDocument();
    expect(screen.queryByTestId("file-input")).not.toBeInTheDocument();

    actions.fetchBankStatement.mockResolvedValue(draftStatement);
    fireEvent.click(screen.getByTestId("draft-statement-retry"));
    await waitFor(() => expect(screen.getByTestId("resume-draft-btn")).toBeInTheDocument());
    expect(screen.queryByTestId("draft-statement-error")).not.toBeInTheDocument();
    fireEvent.click(screen.getByTestId("resume-draft-btn"));
    expect(await screen.findByTestId("reconciliation-split-pane")).toBeInTheDocument();
    expect(actions.uploadBankStatement).not.toHaveBeenCalled();
    expect(actions.createReconciliation).not.toHaveBeenCalled();
  });

  it("a Retry that fails again keeps the error and still offers no Continue", async () => {
    actions.fetchBankStatement.mockRejectedValue(new Error("boom"));
    await renderNew({ account: "acc-b" });
    fireEvent.click(screen.getByTestId("draft-statement-retry"));
    await waitFor(() => expect(actions.fetchBankStatement).toHaveBeenCalledTimes(2));
    expect(screen.getByTestId("draft-statement-error")).toBeInTheDocument();
    expect(screen.queryByTestId("resume-draft-btn")).not.toBeInTheDocument();
  });

  it("a draft with no statement at all continues at the upload, its period end kept", async () => {
    const noStatement = { ...draft, bankStatementId: null };
    actions.fetchReconciliations.mockImplementation(async () => ({
      content: [noStatement],
      totalElements: 1,
      totalPages: 1,
      pageSize: 1000,
      pageNumber: 0,
    }));
    await renderNew({ account: "acc-b" });
    expect(screen.getByTestId("draft-statement")).toHaveTextContent("No statement");
    expect(screen.queryByTestId("draft-statement-error")).not.toBeInTheDocument();
    fireEvent.click(screen.getByTestId("resume-draft-btn"));
    expect(await screen.findByTestId("file-input")).toBeInTheDocument();
    fireEvent.click(screen.getByRole("button", { name: "Back" }));
    expect(screen.getByTestId("period-end-input")).toHaveValue("2026-10-31");
  });

  it("the reconciliations cannot be read: an error card, never a fresh wizard over a draft", async () => {
    actions.fetchReconciliations.mockRejectedValue(new Error("boom"));
    await renderNew({ account: "acc-b" });
    expect(
      screen.getByText("Failed to load reconciliations. Please try again.")
    ).toBeInTheDocument();
    expect(screen.queryByTestId("step-select")).not.toBeInTheDocument();
    expect(screen.queryByTestId("draft-resume")).not.toBeInTheDocument();
  });

  it("an expired session while reading the draft goes to the re-login flow", async () => {
    actions.fetchReconciliations.mockRejectedValue(new Error("401"));
    mockRethrow.mockRejectedValue(new Error("NEXT_REDIRECT relogin"));
    await expect(renderNew({ account: "acc-b" })).rejects.toThrow("NEXT_REDIRECT relogin");
  });

  it("Discard at the matching step of a continued draft starts again from an empty step 1", async () => {
    await renderNew({ account: "acc-b" });
    fireEvent.click(screen.getByTestId("resume-draft-btn"));
    await screen.findByTestId("reconciliation-split-pane");
    fireEvent.click(screen.getByTestId("discard-draft-btn"));
    fireEvent.click(await screen.findByTestId("discard-draft-confirm"));

    await waitFor(() => expect(screen.getByTestId("step-select")).toBeInTheDocument());
    expect(actions.discardReconciliation.mock.calls[0][0]).toBe("draft-1");
    expect(screen.getByTestId("period-end-input")).toHaveValue("");
    expect(screen.getByTestId("period-end-input")).toBeEnabled();
    expect(screen.queryByTestId("reconciliation-split-pane")).not.toBeInTheDocument();
  });

  it("after a discard, the account's next draft is offered", async () => {
    const september = recon({
      id: "draft-2",
      trustAccountId: "acc-b",
      periodEnd: "2026-09-30",
      bankStatementId: "stmt-d",
      status: "DRAFT",
      isBalanced: false,
    });
    actions.fetchReconciliations.mockImplementation(async () => ({
      content: [draft, september],
      totalElements: 2,
      totalPages: 1,
      pageSize: 1000,
      pageNumber: 0,
    }));
    await renderNew({ account: "acc-b" });
    fireEvent.click(screen.getByTestId("discard-draft-btn"));
    fireEvent.click(await screen.findByTestId("discard-draft-confirm"));

    await waitFor(() =>
      expect(screen.getByTestId("draft-period-end")).toHaveTextContent(/^30 Sept? 2026$/)
    );
    expect(screen.queryByTestId("step-select")).not.toBeInTheDocument();
  });

  it("a draft continued at the upload can still be discarded there", async () => {
    actions.fetchReconciliations.mockImplementation(async () => ({
      content: [{ ...draft, bankStatementId: null }],
      totalElements: 1,
      totalPages: 1,
      pageSize: 1000,
      pageNumber: 0,
    }));
    await renderNew({ account: "acc-b" });
    fireEvent.click(screen.getByTestId("resume-draft-btn"));
    await screen.findByTestId("file-input");
    fireEvent.click(screen.getByTestId("discard-draft-btn"));
    fireEvent.click(await screen.findByTestId("discard-draft-confirm"));
    await waitFor(() => expect(screen.getByTestId("step-select")).toBeInTheDocument());
    expect(actions.discardReconciliation.mock.calls[0][0]).toBe("draft-1");
  });

  it("the capabilities cannot be read: the draft is shown, nothing offered", async () => {
    vi.mocked(fetchMyCapabilities).mockRejectedValueOnce(new Error("boom"));
    await renderNew({ account: "acc-b" });
    expect(screen.getByTestId("draft-resume")).toBeInTheDocument();
    expect(screen.queryByTestId("resume-draft-btn")).not.toBeInTheDocument();
    expect(screen.queryByText("Failed to load reconciliations. Please try again.")).toBeNull();
  });

  it("hands the wizard the draft as plain data", async () => {
    await renderNew({ account: "acc-b" });
    const props = clientProps.wizard[0];
    expect(unserializableProps(props, new Set())).toEqual([]);
    expect(props).toMatchObject({
      draft: { id: "draft-1" },
      draftStatement: { id: "stmt-d" },
      canManageTrust: true,
    });
  });
});

// RG-a (founder 2026-12-05, Option 1; supersedes D-45 for reconciliation only): a closed account
// offers its final reconciliation while a month up to the one it closed in is not locked yet.
describe("Final reconciliation of a closed account (RG-a)", () => {
  // Today is fixed (only Date is faked): November has ended, December has not
  const TODAY = new Date("2026-12-10T10:00:00Z");
  const NOV = "2026-11-30";
  const DEC = "2026-12-31";
  const finalMonths = (months: string[]) =>
    actions.fetchFinalReconciliation.mockResolvedValue({
      trustAccountId: "acc-x",
      closedDate: "2026-12-05",
      closingMonthEnd: DEC,
      months,
    });

  beforeEach(() => {
    vi.useFakeTimers({ toFake: ["Date"] });
    vi.setSystemTime(TODAY);
    actions.fetchReconciliations.mockResolvedValue({
      content: [],
      totalElements: 0,
      totalPages: 0,
      pageSize: 20,
      pageNumber: 0,
    });
  });
  afterEach(() => {
    vi.useRealTimers();
  });

  it("history: the Final reconciliation entry and its notice while months are unlocked", async () => {
    finalMonths([NOV, DEC]);
    await renderList({ account: "acc-x" });

    expect(actions.fetchFinalReconciliation.mock.calls).toEqual([["acc-x"]]);
    expect(screen.getByTestId("final-reconciliation-btn")).toHaveAttribute(
      "href",
      `${NEW}?account=acc-x`
    );
    expect(screen.getByTestId("final-reconciliation-btn")).toHaveTextContent(
      "Final reconciliation"
    );
    expect(screen.queryByTestId("new-reconciliation-btn")).not.toBeInTheDocument();
    expect(screen.queryByTestId("trust-account-notice")).not.toBeInTheDocument();
    expect(screen.getByTestId("final-reconciliation-notice")).toHaveTextContent(
      `Old Trust · ••••5555 is closed. Its history is read-only, apart from its final reconciliation: November 2026 and December 2026 are not locked yet. December 2026 can be reconciled from ${formatLocalDate(DEC)}. Record the refund of any bank charge, and any payment to the Fund, before you lock December 2026. Once it is locked they cannot be recorded on this account; explain any balance left on it to your auditor.`
    );
  });

  it("history: a month that has ended only — no 'from' sentence", async () => {
    finalMonths([NOV]);
    await renderList({ account: "acc-x" });
    expect(screen.getByTestId("final-reconciliation-notice").textContent).toBe(
      // RG-d (founder 2026-12-05, #1948): a refund or Fund payment after the lock cannot be recorded
      "Old Trust · ••••5555 is closed. Its history is read-only, apart from its final reconciliation: November 2026 is not locked yet. Record the refund of any bank charge, and any payment to the Fund, before you lock November 2026. Once it is locked they cannot be recorded on this account; explain any balance left on it to your auditor."
    );
  });

  it("history: every month locked, or the months unreadable — the read-only notice, no entry", async () => {
    finalMonths([]);
    await renderList({ account: "acc-x" });
    expect(screen.getByTestId("trust-account-notice")).toHaveTextContent(CLOSED);
    expect(screen.queryByTestId("final-reconciliation-btn")).not.toBeInTheDocument();
    cleanup();

    actions.fetchFinalReconciliation.mockRejectedValue(new Error("boom"));
    await renderList({ account: "acc-x" });
    expect(screen.getByTestId("trust-account-notice")).toHaveTextContent(CLOSED);
    expect(screen.queryByTestId("final-reconciliation-btn")).not.toBeInTheDocument();
  });

  it("history: without MANAGE_TRUST the notice says so, but there is no entry", async () => {
    vi.mocked(fetchMyCapabilities).mockResolvedValueOnce({
      capabilities: ["VIEW_TRUST"],
      isAdmin: false,
      isOwner: false,
    } as Awaited<ReturnType<typeof fetchMyCapabilities>>);
    finalMonths([NOV]);
    await renderList({ account: "acc-x" });
    expect(screen.getByTestId("final-reconciliation-notice")).toBeInTheDocument();
    expect(screen.queryByTestId("final-reconciliation-btn")).not.toBeInTheDocument();
  });

  it("an open account reads no final months", async () => {
    await renderList({ account: "acc-b" });
    await renderNew({ account: "acc-b" });
    expect(actions.fetchFinalReconciliation).not.toHaveBeenCalled();
  });

  it("wizard: offers only those months, one not ended disabled, and reconciles the chosen one", async () => {
    finalMonths([NOV, DEC]);
    await renderNew({ account: "acc-x" });

    expect(screen.getByRole("heading", { level: 1, name: "Final Reconciliation" })).toBeVisible();
    expect(screen.getByTestId("final-reconciliation-notice")).toBeInTheDocument();
    expect(screen.queryByTestId("period-end-input")).not.toBeInTheDocument();
    const select = screen.getByTestId("final-month-select") as HTMLSelectElement;
    expect(Array.from(select.options).map((o) => [o.value, o.textContent, o.disabled])).toEqual([
      ["", "Choose a month", false],
      [NOV, "November 2026", false],
      [DEC, `December 2026 — from ${formatLocalDate(DEC)}`, true],
    ]);
    expect(screen.getByTestId("step-next-btn")).toBeDisabled();

    fireEvent.change(select, { target: { value: NOV } });
    fireEvent.click(screen.getByTestId("step-next-btn"));
    const file = await screen.findByTestId("file-input");
    fireEvent.change(file, {
      target: { files: [new File(["csv"], "november.csv", { type: "text/csv" })] },
    });
    await waitFor(() => expect(screen.getByTestId("step-next-btn")).toBeEnabled());
    fireEvent.click(screen.getByTestId("step-next-btn"));
    fireEvent.click(await screen.findByTestId("auto-match-btn"));
    expect(await screen.findByText("Auto-matched 0 lines")).toBeInTheDocument();
    fireEvent.click(screen.getByTestId("step-next-btn"));
    await screen.findByTestId("reconciliation-split-pane");

    expect(actions.uploadBankStatement.mock.calls[0][0]).toBe("acc-x");
    expect(actions.createReconciliation.mock.calls[0][0]).toBe("acc-x");
    expect(actions.createReconciliation.mock.calls[0][1]).toMatchObject({ periodEnd: NOV });
  });

  it("wizard: nothing left to reconcile — the read-only notice and the way back, no wizard", async () => {
    finalMonths([]);
    await renderNew({ account: "acc-x" });
    expect(screen.getByTestId("trust-account-notice")).toHaveTextContent(CLOSED);
    expect(screen.queryByTestId("step-select")).not.toBeInTheDocument();
    expect(clientProps.wizard).toHaveLength(0);
  });

  it("wizard: hands it the months as plain data, no full account number", async () => {
    finalMonths([NOV]);
    await renderNew({ account: "acc-x" });
    const props = clientProps.wizard.at(-1)!;
    expect(props.finalMonths).toEqual([NOV]);
    expect(unserializableProps(props, new Set())).toEqual([]);
    expectNoFullNumber(props);
  });
});

describe("Monthly list — the list's account (679B)", () => {
  const LISTED = {
    id: "list-1",
    trustAccountId: "acc-b",
    trustAccountName: "Second Trust",
    periodEnd: "2026-10-31",
    reconciliationId: "recon-1",
    bankBalance: 100,
    outstandingDeposits: 0,
    outstandingPayments: 0,
    adjustedBankBalance: 100,
    cashbookBalance: 100,
    clientLedgerTotal: 100,
    investmentCreditorTotal: 0,
    fundLedgerBalance: 0,
    unidentifiedDepositTotal: 0,
    interAccountBalance: 0,
    creditorTotal: 100,
    difference: 0,
    lines: [],
    integrityFlags: [],
    lockedBy: "member-1",
    lockedByName: "Alice Owner",
    lockedAt: "2026-11-02T14:00:00Z",
    adjustmentsSinceLock: {
      entries: [],
      cashbook: 0,
      clientLedgers: 0,
      investmentCreditors: 0,
      fundLedger: 0,
      unidentifiedDeposits: 0,
      interAccount: 0,
      liveCreditorTotal: 100,
      changeInCreditorTotal: 0,
    },
  };

  // `?account=` names another account: the list's wins (A-11)
  async function renderMonthlyList(list: Record<string, unknown> = LISTED) {
    actions.fetchMonthlyList.mockResolvedValue(list);
    const props = {
      params: Promise.resolve({ slug: "acme", listId: "list-1" }),
      searchParams: at(`${LIST}/lists/list-1`, { account: "acc-a" }),
    };
    return render(await MonthlyListPage(props));
  }
  const back = () => screen.getByRole("link", { name: "Reconciliation" }).getAttribute("href");

  it("names its account and goes back to it, whatever ?account= says; no switcher", async () => {
    await renderMonthlyList();
    expect(mockFetchTrustAccounts.mock.calls).toEqual([[{ includeClosed: true }]]);
    expect(chip()).toHaveTextContent(/^Second Trust · ••••2222$/);
    expect(back()).toBe(`${LIST}?account=acc-b`);
    expect(screen.queryByTestId("trust-account-switcher")).not.toBeInTheDocument();
  });

  it("marks a closed account's list", async () => {
    await renderMonthlyList({ ...LISTED, trustAccountId: "acc-x", trustAccountName: "Old Trust" });
    expect(chip()).toHaveTextContent("Old Trust · ••••5555");
    expect(within(chip()).getByText("Closed")).toBeInTheDocument();
  });

  it("the accounts cannot be read: the list's own name, the list still shown", async () => {
    mockFetchTrustAccounts.mockRejectedValue(new Error("boom"));
    await renderMonthlyList();
    expect(chip()).toHaveTextContent(/^Second Trust$/);
    expect(screen.getByTestId("monthly-list-page")).toBeInTheDocument();
    expect(back()).toBe(`${LIST}?account=acc-b`);
  });

  it("an expired session while reading the accounts goes to the re-login flow", async () => {
    mockFetchTrustAccounts.mockRejectedValue(new Error("401"));
    mockRethrow.mockRejectedValue(new Error("NEXT_REDIRECT relogin"));
    await expect(renderMonthlyList()).rejects.toThrow("NEXT_REDIRECT relogin");
  });
});
