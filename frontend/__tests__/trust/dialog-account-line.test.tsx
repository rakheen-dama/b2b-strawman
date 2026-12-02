import React from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { act, cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";

// Phase 95 679B (HB-2, §20.6.4): each of the ten posting dialogs names the account it posts to, as
// text, and a dialog never changes the account it was opened for.

vi.mock("server-only", () => ({}));

const transactions = vi.hoisted(() => ({
  recordDeposit: vi.fn(),
  recordPayment: vi.fn(),
  recordTransfer: vi.fn(),
  recordFeeTransfer: vi.fn(),
  recordRefund: vi.fn(),
}));
vi.mock("@/app/(app)/org/[slug]/trust-accounting/transactions/actions", () => transactions);

const investments = vi.hoisted(() => ({ placeInvestment: vi.fn(), withdrawInvestment: vi.fn() }));
vi.mock("@/app/(app)/org/[slug]/trust-accounting/investments/actions", () => ({
  ...investments,
  recordInvestmentInterest: vi.fn(),
  fetchUnmatchedCreditLines: vi.fn(),
}));

vi.mock("@/app/(app)/org/[slug]/trust-accounting/other-creditors/actions", () => ({
  allocateUnidentifiedDeposit: vi.fn(),
  payUnidentifiedDepositToFund: vi.fn(),
}));

vi.mock("@/app/(app)/org/[slug]/trust-accounting/actions", () => ({
  fetchTrustAccounts: vi.fn(),
  fetchMatterTrustBalance: vi.fn(),
  createTrustAccount: vi.fn(),
}));

vi.mock("@/app/(app)/org/[slug]/trust-accounting/client-ledgers/actions", () => ({
  fetchClientLedger: vi.fn(),
  fetchClientTrustBalances: vi.fn(),
  fetchClientsTrustBalances: vi.fn(),
}));

vi.mock("@/app/(app)/org/[slug]/clients/[id]/actions", () => ({
  fetchCustomerProjects: vi.fn().mockResolvedValue([]),
}));

vi.mock("@/lib/capabilities", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/lib/capabilities")>()),
  useCapabilities: () => ({ hasCapability: () => true }),
}));

vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: vi.fn(), refresh: vi.fn(), replace: vi.fn() }),
  usePathname: () => "/org/acme/trust-accounting/transactions",
  useSearchParams: () => new URLSearchParams(),
}));

// The card's reads: one answer per key prefix, changed between renders
const swr = vi.hoisted(() => ({ accounts: undefined as unknown, balances: undefined as unknown }));
vi.mock("swr", () => ({
  default: (key: string | null) => ({
    data: key?.startsWith("trust-accounts-")
      ? swr.accounts
      : key?.startsWith("client-trust-balances-")
        ? swr.balances
        : undefined,
    error: undefined,
    isLoading: false,
  }),
  useSWRConfig: () => ({ mutate: vi.fn() }),
}));

import { AllocateUnidentifiedDialog } from "@/components/trust/AllocateUnidentifiedDialog";
import { PayToFundDialog } from "@/components/trust/PayToFundDialog";
import { PlaceInvestmentDialog } from "@/components/trust/PlaceInvestmentDialog";
import { RecordDepositDialog } from "@/components/trust/RecordDepositDialog";
import { RecordFeeTransferDialog } from "@/components/trust/RecordFeeTransferDialog";
import { RecordFromStatementDialog } from "@/components/trust/RecordFromStatementDialog";
import { RecordPaymentDialog } from "@/components/trust/RecordPaymentDialog";
import { RecordRefundDialog } from "@/components/trust/RecordRefundDialog";
import { RecordTransferDialog } from "@/components/trust/RecordTransferDialog";
import { TransactionActions } from "@/components/trust/transaction-actions";
import { TrustBalanceCard } from "@/components/trust/TrustBalanceCard";
import { UnidentifiedDepositsTable } from "@/components/trust/UnidentifiedDepositsTable";
import { WithdrawInvestmentDialog } from "@/components/trust/WithdrawInvestmentDialog";
import { OrgProfileProvider } from "@/lib/org-profile";
import type { PostingAccount } from "@/lib/trust/resolve-trust-account";
import type { BankStatementLineResponse, UnidentifiedDeposit } from "@/lib/types";
import { readSourceTree } from "../helpers/source-scan";
import { A, B, I, trustAccount } from "../helpers/trust-accounts";
import { balancesOf, clientBalances, clientRow } from "../helpers/trust-balances";

const CLIENT = "550e8400-e29b-41d4-a716-446655440000";
const CLIENT_2 = "550e8400-e29b-41d4-a716-446655440001";
const MATTER = "770e8400-e29b-41d4-a716-446655440002";
const MATTER_2 = "770e8400-e29b-41d4-a716-446655440003";
const CALL_ACCOUNT = "f1f1f1f1-0000-4000-8000-000000000001";
const CUSTOMERS = [{ id: CLIENT, name: "Sipho Dlamini", email: "s@example.com" }];

const CALL = trustAccount(CALL_ACCOUNT, {
  accountName: "Call Account",
  accountType: "INVESTMENT",
  investmentBasis: "FIRM_DISCRETION",
  section: "S86_3",
});

const ITEM: UnidentifiedDeposit = {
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

const LINE: BankStatementLineResponse = {
  id: "line-1",
  lineNumber: 1,
  transactionDate: "2026-03-01",
  description: "CREDIT TRANSFER",
  reference: "R-1",
  amount: 15000,
  runningBalance: 140000,
  matchStatus: "UNMATCHED",
  trustTransactionId: null,
  matchConfidence: null,
  classification: null,
  classificationLabel: null,
  suggestedClassification: null,
  createdTransactionIds: [],
};

const openProps = { open: true, onOpenChange: () => {} };
const posting = { ...openProps, lockedThrough: null };
const picked = { customers: CUSTOMERS, defaultCustomerId: CLIENT, defaultProjectId: MATTER };

type Type = (placeholder: string, value: string) => void;
/** The fields a picker does not fill, by placeholder; the amount is the dialog's number field. */
const REFERENCE: Record<string, string> = {
  RecordDepositDialog: "e.g. DEP/2026/001",
  RecordPaymentDialog: "e.g. PAY/2026/001",
  RecordTransferDialog: "e.g. TRF/2026/001",
  RecordFeeTransferDialog: "e.g. FEE/2026/001",
  RecordRefundDialog: "e.g. REF/2026/001",
};

interface DialogCase {
  name: string;
  word: "Into" | "From" | "On";
  element: (account: PostingAccount) => React.ReactElement;
  /** The button that opens it, for a dialog that owns its trigger. */
  trigger?: string;
  /** Posts on submit: the server action whose first argument is the account's id. */
  action?: ReturnType<typeof vi.fn>;
  fill?: (type: Type) => void;
}

const DIALOGS: DialogCase[] = [
  {
    name: "RecordDepositDialog",
    word: "Into",
    element: (account) => (
      <RecordDepositDialog account={account} slug="acme" {...posting} {...picked} />
    ),
    action: transactions.recordDeposit,
  },
  {
    name: "RecordPaymentDialog",
    word: "From",
    element: (account) => <RecordPaymentDialog account={account} {...posting} {...picked} />,
    action: transactions.recordPayment,
  },
  {
    name: "RecordTransferDialog",
    word: "On",
    element: (account) => <RecordTransferDialog account={account} {...posting} />,
    action: transactions.recordTransfer,
    fill: (type) => {
      type("Source client UUID", CLIENT);
      type("Target client UUID", CLIENT_2);
      type("Source client's matter UUID", MATTER);
      type("Target client's matter UUID", MATTER_2);
    },
  },
  {
    name: "RecordFeeTransferDialog",
    word: "From",
    element: (account) => <RecordFeeTransferDialog account={account} {...posting} />,
    action: transactions.recordFeeTransfer,
    fill: (type) => {
      type("Client UUID", CLIENT);
      type("Fee note UUID", MATTER);
    },
  },
  {
    name: "RecordRefundDialog",
    word: "From",
    element: (account) => <RecordRefundDialog account={account} {...posting} {...picked} />,
    action: transactions.recordRefund,
  },
  {
    name: "PlaceInvestmentDialog",
    word: "From",
    element: (account) => (
      <PlaceInvestmentDialog
        account={account}
        investmentAccounts={[CALL]}
        {...openProps}
        onSuccess={() => {}}
      />
    ),
  },
  {
    name: "RecordFromStatementDialog",
    word: "On",
    element: (account) => (
      <RecordFromStatementDialog
        account={account}
        line={LINE}
        currency="ZAR"
        onRecord={async () => ({ success: true })}
      />
    ),
    trigger: "Record from statement",
  },
  {
    name: "AllocateUnidentifiedDialog",
    word: "On",
    element: (account) => (
      <AllocateUnidentifiedDialog
        account={account}
        item={ITEM}
        customers={CUSTOMERS}
        currency="ZAR"
      />
    ),
    trigger: "Allocate",
  },
  {
    name: "PayToFundDialog",
    word: "From",
    element: (account) => <PayToFundDialog account={account} item={ITEM} currency="ZAR" />,
    trigger: "Pay to the Fund",
  },
  {
    name: "WithdrawInvestmentDialog",
    word: "On",
    element: (account) => (
      <WithdrawInvestmentDialog
        account={account}
        investmentId="inv-1"
        balance={100}
        depositDate="2026-03-01"
        currency="ZAR"
        {...openProps}
        onSuccess={() => {}}
      />
    ),
  },
];

const THE_TEN = DIALOGS.map((d) => `components/trust/${d.name}.tsx`).sort();
const SOURCES = readSourceTree(["components", "app"]);

/** A file with a dialog, on the trust screens or calling a trust-accounting server action. */
function isTrustDialog({ rel, text }: { rel: string; text: string }): boolean {
  return (
    /<(Alert)?DialogContent\b/.test(text) &&
    (rel.startsWith("components/trust/") ||
      rel.includes("/trust-accounting/") ||
      /from "@\/app\/\(app\)\/org\/\[slug\]\/trust-accounting\//.test(text))
  );
}

/** Trust dialogs that are not among the ten of §20.6.4, and why. */
const EXEMPT: Record<string, string> = {
  "components/trust/BankStatementUpload.tsx":
    "replaces an imported statement of the reconciliation's account; posts nothing",
  "components/trust/CloseTrustAccountDialog.tsx": "settings: names the account it closes",
  "components/trust/CreateTrustAccountDialog.tsx": "settings: opens an account, posts nothing",
  "components/trust/DiscardDraftReconciliationDialog.tsx":
    "discards a draft reconciliation of the wizard's account (named by its chip); posts nothing",
  "components/trust/DiscardStatementDialog.tsx":
    "discards an imported statement, whose row names the account; posts nothing",
  "components/trust/EditTrustAccountDialog.tsx": "settings: the account it edits",
  "components/trust/InterestMemoDialog.tsx": "a memo of the page's account; moves no money",
  "components/trust/InvestmentInterestEntriesDialog.tsx":
    "the entries of one investment, on its investment account; not one of the ten",
  "components/trust/MakePrimaryDialog.tsx": "settings: names the account it makes primary",
  "components/trust/ReconciliationSplitPane.tsx":
    "asks before an unmatch that reverses a line of the reconciliation's account",
  "components/trust/RecordInvestmentInterestDialog.tsx":
    "interest of one investment, on its investment account; not one of the ten",
  "components/trust/approval-badge.tsx": "acts on an existing transaction, on its own account",
  "components/trust/reversal-button.tsx": "acts on an existing transaction, on its own account",
};

/** The open dialog. The account is a whole row here: what a careless caller might pass. */
async function openDialog({ element, trigger }: DialogCase, account: PostingAccount = A) {
  render(element(account));
  if (trigger) fireEvent.click(screen.getByRole("button", { name: trigger }));
  return screen.findByRole("dialog");
}

beforeEach(() => {
  window.sessionStorage.clear();
  swr.accounts = undefined;
  swr.balances = undefined;
});

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
});

describe("every posting dialog names its account (679B, HB-2)", () => {
  it.each(DIALOGS)("$name says $word and the label, as text", async (dialogCase) => {
    const dialog = await openDialog(dialogCase);
    const line = within(dialog).getByTestId("dialog-account-line");

    expect(line.textContent).toBe(`${dialogCase.word}: Main Trust · ••••7890`);
    // Directly under the title; text, never an input
    expect(line.previousElementSibling).toBe(within(dialog).getAllByRole("heading")[0]);
    expect(line.children).toHaveLength(0);
    expect(line.closest("button, label, [role=combobox]")).toBeNull();
    expect(dialog).not.toHaveTextContent(A.accountNumber);
  });

  it.each(DIALOGS)("$name names the account alone when its number is too short", async (c) => {
    const dialog = await openDialog(c, { ...A, accountNumberLast4: null });
    expect(within(dialog).getByTestId("dialog-account-line").textContent).toBe(
      `${c.word}: Main Trust`
    );
  });

  it.each(DIALOGS.filter((c) => c.action))("$name posts to the account it names", async (c) => {
    c.action!.mockResolvedValue({ success: true });
    const dialog = within(await openDialog(c, B));
    const type: Type = (placeholder, value) =>
      fireEvent.change(dialog.getByPlaceholderText(placeholder), { target: { value } });
    c.fill?.(type);
    type(REFERENCE[c.name], "REF-1");
    type("0.00", "100");
    fireEvent.submit(dialog.getByLabelText("Amount").closest("form")!);

    await waitFor(() => expect(c.action).toHaveBeenCalledTimes(1));
    expect(dialog.getByTestId("dialog-account-line")).toHaveTextContent("Second Trust · ••••2222");
    expect(c.action!.mock.calls[0][0]).toBe("acc-b");
  });

  it("PlaceInvestmentDialog places from the account it names", async () => {
    const user = userEvent.setup();
    investments.placeInvestment.mockResolvedValue({ success: true });
    const dialog = within(await openDialog(DIALOGS[5], B));
    await user.click(dialog.getByTestId("investment-account-select"));
    await user.click(screen.getByRole("option", { name: /Call Account/ }));
    const type: Type = (placeholder, value) =>
      fireEvent.change(dialog.getByPlaceholderText(placeholder), { target: { value } });
    type("e.g. FNB Money Market", "FNB");
    type("Investment account number", "INV-9");
    fireEvent.change(dialog.getByLabelText("Principal"), { target: { value: "100" } });
    fireEvent.change(dialog.getByLabelText("Interest Rate %"), { target: { value: "7" } });
    fireEvent.submit(dialog.getByLabelText("Principal").closest("form")!);

    await waitFor(() => expect(investments.placeInvestment).toHaveBeenCalledTimes(1));
    expect(investments.placeInvestment.mock.calls[0][0]).toBe("acc-b");
  });

  it("the ten are all of them: exactly these files render the line", () => {
    const importers = SOURCES.filter((f) => /import \{ DialogAccountLine \}/.test(f.text)).map(
      (f) => f.rel
    );
    expect(importers.sort()).toEqual(THE_TEN);
  });

  it("every other trust dialog is exempt for a stated reason; a stale exemption fails", () => {
    const trustDialogs = SOURCES.filter(isTrustDialog).map((f) => f.rel);
    expect(trustDialogs.sort()).toEqual([...THE_TEN, ...Object.keys(EXEMPT)].sort());
  });

  it.each([
    ["components/trust/sub/New.tsx", "<DialogContent>", true],
    ["components/trust/New.tsx", "<AlertDialogContent className=''>", true],
    ["app/(app)/org/[slug]/trust-accounting/x/New.tsx", "<DialogContent\n  data-testid='x'>", true],
    [
      "components/legal/new.tsx",
      'import { recordDeposit } from "@/app/(app)/org/[slug]/trust-accounting/x/actions";\n<DialogContent>',
      true,
    ],
    ["components/legal/new.tsx", "<DialogContent>", false],
    ["components/trust/New.tsx", "<Card>", false],
  ])("counts as a trust dialog: %s %s → %s", (rel, text, expected) => {
    expect(isTrustDialog({ rel, text })).toBe(expected);
  });
});

describe("TransactionActions: an open dialog stays on its account (D-69)", () => {
  const actions = (account: PostingAccount) => (
    <TransactionActions
      key={account.id}
      account={account}
      slug="acme"
      customers={CUSTOMERS}
      lockedThrough={null}
    />
  );

  async function openDeposit() {
    const user = userEvent.setup();
    await user.click(screen.getByTestId("record-transaction-button"));
    await user.click(await screen.findByRole("menuitem", { name: "Record Deposit" }));
    return screen.findByRole("dialog");
  }

  it("another account closes it", async () => {
    const { rerender } = render(actions(A));
    expect(await openDeposit()).toHaveTextContent("Into: Main Trust · ••••7890");
    rerender(actions(B));
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
    expect(await openDeposit()).toHaveTextContent("Into: Second Trust · ••••2222");
  });

  it("a refresh of the same account keeps it open", async () => {
    const { rerender } = render(actions(A));
    await openDeposit();
    rerender(actions({ ...A }));
    expect(screen.getByRole("dialog")).toHaveTextContent("Into: Main Trust · ••••7890");
  });

  it.each([
    ["Record Payment", "From"],
    ["Record Transfer", "On"],
    ["Record Fee Transfer", "From"],
    ["Record Refund", "From"],
  ])("%s names the page's account", async (item, word) => {
    const user = userEvent.setup();
    render(actions(B));
    await user.click(screen.getByTestId("record-transaction-button"));
    await user.click(await screen.findByRole("menuitem", { name: item }));
    expect(await screen.findByRole("dialog")).toHaveTextContent(`${word}: Second Trust · ••••2222`);
  });
});

describe("TrustBalanceCard: quick actions are the named account's (A-14)", () => {
  const card = () => (
    <OrgProfileProvider
      verticalProfile="legal-za"
      enabledModules={["trust_accounting"]}
      terminologyNamespace={null}
    >
      <TrustBalanceCard clients={CUSTOMERS} slug="acme" showQuickActions />
    </OrgProfileProvider>
  );
  const BALANCES = balancesOf(clientBalances(CLIENT, [clientRow(A, 100)]));

  it.each([
    ["Record Deposit", "Into"],
    ["Record Payment", "From"],
    ["Fee Transfer", "From"],
  ])("%s names it", async (button, word) => {
    swr.accounts = [B, A, I];
    swr.balances = BALANCES;
    render(card());
    fireEvent.click(screen.getByRole("button", { name: button }));
    const dialog = await screen.findByRole("dialog");
    expect(dialog).toHaveTextContent(`${word}: Main Trust · ••••7890`);
    expect(dialog).not.toHaveTextContent(A.accountNumber);
  });

  it("another account after a revalidation closes an open dialog", async () => {
    swr.accounts = [A, B];
    swr.balances = BALANCES;
    const { rerender } = render(card());
    fireEvent.click(screen.getByRole("button", { name: "Record Deposit" }));
    expect(await screen.findByRole("dialog")).toHaveTextContent("Into: Main Trust");

    swr.accounts = [
      { ...A, isPrimary: false, isDefault: false },
      { ...B, isPrimary: true, isDefault: true },
    ];
    swr.balances = balancesOf(clientBalances(CLIENT));
    await act(async () => rerender(card()));
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  });

  it("the same account after a revalidation keeps it open", async () => {
    swr.accounts = [A, B];
    swr.balances = BALANCES;
    const { rerender } = render(card());
    fireEvent.click(screen.getByRole("button", { name: "Record Deposit" }));
    swr.accounts = [{ ...A }, { ...B }];
    await act(async () => rerender(card()));
    expect(screen.getByRole("dialog")).toHaveTextContent("Into: Main Trust");
  });

  it("with no accounts list there is no account to name, so nothing is offered", () => {
    swr.balances = BALANCES;
    render(
      <OrgProfileProvider
        verticalProfile="legal-za"
        enabledModules={["trust_accounting"]}
        terminologyNamespace={null}
      >
        <TrustBalanceCard clients={CUSTOMERS} slug="acme" showQuickActions />
      </OrgProfileProvider>
    );
    expect(screen.getByTestId("trust-balance-primary")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Record Deposit" })).not.toBeInTheDocument();
  });
});

describe("UnidentifiedDepositsTable: an open dialog survives a refresh", () => {
  it("a refresh of the same account, read as a new object, keeps an item's dialog open", async () => {
    const table = (account: PostingAccount) => (
      <UnidentifiedDepositsTable
        account={account}
        items={[ITEM]}
        currency="ZAR"
        canManage
        pagination={{ pageIndex: 0, pageCount: 1 }}
        basePath="/org/acme/trust-accounting/other-creditors"
        query={{}}
        empty={null}
      />
    );
    const { rerender } = render(table(B));
    fireEvent.click(screen.getByTestId("pay-to-fund-btn-ud-1"));
    expect(await screen.findByRole("dialog")).toBeInTheDocument();
    rerender(table({ ...B }));
    expect(screen.getByRole("dialog")).toHaveTextContent("From: Second Trust · ••••2222");
  });
});
