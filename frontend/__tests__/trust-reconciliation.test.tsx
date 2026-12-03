import type React from "react";
import { describe, it, expect, vi, beforeEach, afterEach } from "vitest";
import { act, cleanup, render, screen, fireEvent, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";

// ── Mock server-only ─────────────────────────────────────────────
vi.mock("server-only", () => ({}));

// ── Mock reconciliation actions ──────────────────────────────────
const mockFetchReconciliations = vi.fn();
const mockUploadBankStatement = vi.fn();
const mockAutoMatch = vi.fn();
const mockManualMatch = vi.fn();
const mockUnmatch = vi.fn();
const mockExcludeLine = vi.fn();
const mockCreateReconciliation = vi.fn();
const mockCalculateReconciliation = vi.fn();
const mockCompleteReconciliation = vi.fn();
const mockFetchBankStatement = vi.fn();
const mockFetchBankStatements = vi.fn();
const mockFetchReconciliation = vi.fn();
const mockRecordFromStatement = vi.fn();
const mockFetchMonthlyList = vi.fn();

vi.mock("@/app/(app)/org/[slug]/trust-accounting/reconciliation/actions", () => ({
  fetchReconciliations: (...args: unknown[]) => mockFetchReconciliations(...args),
  uploadBankStatement: (...args: unknown[]) => mockUploadBankStatement(...args),
  autoMatch: (...args: unknown[]) => mockAutoMatch(...args),
  manualMatch: (...args: unknown[]) => mockManualMatch(...args),
  unmatch: (...args: unknown[]) => mockUnmatch(...args),
  excludeLine: (...args: unknown[]) => mockExcludeLine(...args),
  createReconciliation: (...args: unknown[]) => mockCreateReconciliation(...args),
  calculateReconciliation: (...args: unknown[]) => mockCalculateReconciliation(...args),
  completeReconciliation: (...args: unknown[]) => mockCompleteReconciliation(...args),
  fetchBankStatement: (...args: unknown[]) => mockFetchBankStatement(...args),
  fetchBankStatements: (...args: unknown[]) => mockFetchBankStatements(...args),
  fetchReconciliation: (...args: unknown[]) => mockFetchReconciliation(...args),
  recordFromStatement: (...args: unknown[]) => mockRecordFromStatement(...args),
  fetchMonthlyList: (...args: unknown[]) => mockFetchMonthlyList(...args),
}));

// ── Mock parent trust actions ────────────────────────────────────
vi.mock("@/app/(app)/org/[slug]/trust-accounting/actions", () => ({
  // 657A: the registry tells the manual-match pane which types were cleared at the cutover date
  fetchTrustTransactionTypes: vi.fn().mockResolvedValue([
    {
      code: "DEPOSIT",
      label: "Deposit",
      direction: "IN",
      ledger: "CLIENT",
      origin: "FIRM",
      requiresApproval: false,
      reversal: "NEEDS_APPROVAL",
      clientVisible: true,
      takeOnOnly: false,
      clearedAtCutover: false,
    },
    {
      code: "TAKEON_CLIENT",
      label: "Balance brought forward — take-on",
      direction: "IN",
      ledger: "CLIENT",
      origin: "TAKE_ON",
      requiresApproval: false,
      reversal: "NONE",
      clientVisible: true,
      takeOnOnly: true,
      clearedAtCutover: true,
    },
    {
      code: "TAKEON_PAY_UNPRES",
      label: "Payment not yet presented at take-on",
      direction: "OUT",
      ledger: "CLIENT",
      origin: "TAKE_ON",
      requiresApproval: false,
      reversal: "IMMEDIATE",
      clientVisible: false,
      takeOnOnly: true,
      clearedAtCutover: false,
    },
  ]),
  fetchTrustAccounts: vi.fn().mockResolvedValue([
    {
      id: "acc-1",
      accountName: "Main Trust",
      bankName: "FNB",
      branchCode: "250655",
      accountNumber: "1234567890",
      accountType: "GENERAL",
      isPrimary: true,
      requireDualApproval: false,
      paymentApprovalThreshold: null,
      status: "ACTIVE",
      openedDate: "2025-01-01",
      closedDate: null,
      notes: null,
      createdAt: "2025-01-01T00:00:00Z",
      updatedAt: "2025-01-01T00:00:00Z",
      investmentBasis: null,
      section: "S86_2",
      accountNumberLast4: "7890",
      isDefault: true,
    },
  ]),
}));

// ── Mock investment actions (648B: the wizard lists a section 86(4) account's investments) ──
const mockFetchInterestEligibleInvestments = vi.fn();
vi.mock("@/app/(app)/org/[slug]/trust-accounting/investments/actions", () => ({
  fetchInterestEligibleInvestments: (...args: unknown[]) =>
    mockFetchInterestEligibleInvestments(...args),
}));

// ── Mock transaction actions ─────────────────────────────────────
vi.mock("@/app/(app)/org/[slug]/trust-accounting/transactions/actions", () => ({
  fetchTransactions: vi.fn().mockResolvedValue({
    content: [],
    totalElements: 0,
    totalPages: 0,
    pageSize: 20,
    pageNumber: 0,
  }),
}));

// ── Mock org settings & capabilities ─────────────────────────��───
vi.mock("@/lib/api/settings", () => ({
  getOrgSettings: vi.fn().mockResolvedValue({
    enabledModules: ["trust_accounting"],
    defaultCurrency: "ZAR",
  }),
}));

vi.mock("@/lib/api/capabilities", () => ({
  fetchMyCapabilities: vi.fn().mockResolvedValue({
    capabilities: ["VIEW_TRUST", "MANAGE_TRUST"],
    role: "OWNER",
    isAdmin: false,
    isOwner: true,
  }),
}));

// ── Mock the expired-session funnel (its own behaviour: lib/auth/__tests__/expiry-server.test.ts)
const mockRethrowOnExpiredSession = vi.fn();
vi.mock("@/lib/auth/expiry-server", () => ({
  rethrowOnExpiredSession: (...args: unknown[]) => mockRethrowOnExpiredSession(...args),
}));

// ── Mock next/navigation ─────────────────────────────────────────
const mockPush = vi.fn();
vi.mock("next/navigation", () => ({
  notFound: () => {
    throw new Error("NEXT_NOT_FOUND");
  },
  useRouter: () => ({
    push: mockPush,
    refresh: vi.fn(),
    replace: vi.fn(),
    back: vi.fn(),
    forward: vi.fn(),
    prefetch: vi.fn(),
  }),
  usePathname: () => "/org/acme/trust-accounting/reconciliation",
  useSearchParams: () => new URLSearchParams(),
}));

// ── Mock next/link ───────────────────────────────────────────────
vi.mock("next/link", () => ({
  default: ({
    children,
    href,
    ...props
  }: {
    children: React.ReactNode;
    href: string;
    [key: string]: unknown;
  }) => (
    <a href={href} {...props}>
      {children}
    </a>
  ),
}));

// ── Imports after mocks ──────────────────────────────────────────
import ReconciliationListPage from "@/app/(app)/org/[slug]/trust-accounting/reconciliation/page";
import NewReconciliationPage from "@/app/(app)/org/[slug]/trust-accounting/reconciliation/new/page";
import MonthlyListPage from "@/app/(app)/org/[slug]/trust-accounting/reconciliation/lists/[listId]/page";
import { BankStatementUpload } from "@/components/trust/BankStatementUpload";
import { ReconciliationSplitPane } from "@/components/trust/ReconciliationSplitPane";
import { fetchTransactions } from "@/app/(app)/org/[slug]/trust-accounting/transactions/actions";
import {
  fetchTrustAccounts,
  fetchTrustTransactionTypes,
} from "@/app/(app)/org/[slug]/trust-accounting/actions";
import { ApiError } from "@/lib/api";
import { formatCurrency, formatLocalDate } from "@/lib/format";
import { recordFromStatementSchemaFor } from "@/lib/schemas/trust";
import { STATEMENT_LINE_CLASSIFICATIONS } from "@/lib/types";
import type {
  BankStatementLineResponse,
  MonthlyList,
  TrustAccountSection,
  TrustInvestment,
  TrustReconciliationResponse,
  TrustTransaction,
} from "@/lib/types";

// ── Helpers ──────────────────────────────────────────────────────

const MAIN_TRUST = { id: "acc-1", accountName: "Main Trust", accountNumberLast4: "7890" };

function makeRecon(overrides: Record<string, unknown> = {}) {
  return {
    id: "recon-1",
    trustAccountId: "acc-1",
    periodEnd: "2026-03-31",
    bankStatementId: "stmt-1",
    bankBalance: 142500,
    outstandingDeposits: 2500,
    outstandingPayments: 0,
    adjustedBankBalance: 145000,
    cashbookBalance: 145000,
    clientLedgerTotal: 145000,
    creditorBreakdown: {
      clientLedgers: 145000,
      investmentCreditors: 0,
      fundInterestAndCharges: 0,
      unidentifiedDeposits: 0,
      otherNonClient: 0,
      interAccount: 0,
      total: 145000,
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
    completedAt: "2026-04-02T14:00:00Z",
    monthlyListId: null,
    notes: null,
    createdAt: "2026-04-01T00:00:00Z",
    updatedAt: "2026-04-02T14:00:00Z",
    ...overrides,
  };
}

function makeMonthlyList(overrides: Partial<MonthlyList> = {}): MonthlyList {
  return {
    id: "list-1",
    trustAccountId: "acc-1",
    trustAccountName: "Main Trust",
    periodEnd: "2026-03-31",
    reconciliationId: "recon-1",
    bankBalance: 142500,
    outstandingDeposits: 2500,
    outstandingPayments: 0,
    adjustedBankBalance: 145000,
    cashbookBalance: 145000,
    clientLedgerTotal: 143750,
    investmentCreditorTotal: 0,
    fundLedgerBalance: 0,
    unidentifiedDepositTotal: 1250,
    interAccountBalance: 0,
    creditorTotal: 145000,
    difference: 0,
    lines: [
      {
        kind: "CLIENT",
        clientId: "cust-1",
        name: "Ndlovu Family Trust",
        matters: [
          { matterId: "matter-1", name: "Estate late M Ndlovu", balance: 100000 },
          { matterId: null, name: null, balance: 3750 },
        ],
        balance: 103750,
        unidentifiedDepositId: null,
        receivedDate: null,
        bankDescription: null,
        totalDeposits: 103750,
        totalPayments: 0,
        totalFeeTransfers: 0,
        lastTransactionDate: "2026-03-20",
        broughtForward: null,
      },
      {
        kind: "CLIENT_INVESTMENT",
        clientId: "cust-2",
        name: "Khumalo Holdings",
        matters: [],
        balance: 40000,
        unidentifiedDepositId: null,
        receivedDate: null,
        bankDescription: null,
        totalDeposits: 0,
        totalPayments: 0,
        totalFeeTransfers: 0,
        lastTransactionDate: null,
        broughtForward: null,
      },
      {
        kind: "FUND",
        clientId: null,
        name: "Legal Practitioners' Fidelity Fund — interest and charges",
        matters: [],
        balance: 0,
        unidentifiedDepositId: null,
        receivedDate: null,
        bankDescription: null,
        totalDeposits: null,
        totalPayments: null,
        totalFeeTransfers: null,
        lastTransactionDate: null,
        broughtForward: null,
      },
      {
        kind: "UNIDENTIFIED",
        clientId: null,
        name: "ACB CREDIT UNKNOWN",
        matters: [],
        balance: 1250,
        unidentifiedDepositId: "item-1",
        receivedDate: "2026-03-22",
        bankDescription: "ACB CREDIT UNKNOWN",
        totalDeposits: null,
        totalPayments: null,
        totalFeeTransfers: null,
        lastTransactionDate: null,
        broughtForward: null,
      },
    ],
    integrityFlags: [],
    lockedBy: "member-1",
    lockedByName: "Alice Owner",
    lockedAt: "2026-04-02T14:00:00Z",
    adjustmentsSinceLock: {
      entries: [
        {
          transactionId: "tx-late",
          transactionDate: "2026-03-15",
          postedAt: "2026-04-10T09:00:00Z",
          transactionType: "DEPOSIT",
          typeLabel: "Deposit",
          ledger: "CLIENT",
          clientId: "cust-1",
          clientName: "Ndlovu Family Trust",
          reference: "DEP-LATE",
          description: "Late deposit",
          cashbookEffect: 250,
          ledgerEffect: 250,
        },
      ],
      cashbook: 250,
      clientLedgers: 250,
      investmentCreditors: 0,
      fundLedger: 0,
      unidentifiedDeposits: 0,
      interAccount: 0,
      liveCreditorTotal: 145250,
      changeInCreditorTotal: 250,
    },
    ...overrides,
  };
}

function makeBankLine(
  overrides: Partial<BankStatementLineResponse> = {}
): BankStatementLineResponse {
  return {
    id: "line-1",
    lineNumber: 1,
    transactionDate: "2026-03-01",
    description: "DEPOSIT Smith & Co Ref DEP/2026/001",
    reference: "DEP/2026/001",
    amount: 15000,
    runningBalance: 140000,
    matchStatus: "UNMATCHED",
    trustTransactionId: null,
    matchConfidence: null,
    classification: null,
    classificationLabel: null,
    suggestedClassification: null,
    createdTransactionIds: [],
    ...overrides,
  };
}

function makeTx(overrides: Partial<TrustTransaction> = {}): TrustTransaction {
  return {
    id: "tx-1",
    trustAccountId: "acc-1",
    transactionType: "DEPOSIT",
    typeLabel: "Deposit",
    direction: "IN",
    ledger: "CLIENT",
    amount: 15000,
    clientId: "cust-1",
    matterId: null,
    creditorAccountId: null,
    investmentId: null,
    counterpartyClientId: null,
    invoiceId: null,
    reference: "DEP/2026/001",
    description: "Deposit from Smith & Co",
    transactionDate: "2026-03-01",
    status: "APPROVED",
    postedAt: null,
    approvedBy: "member-1",
    approvedAt: "2026-03-01T10:00:00Z",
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
    createdAt: "2026-03-01T09:00:00Z",
    runningBalance: null,
    chargeRecoverable: null,
    chargeVatAmount: null,
    ...overrides,
  };
}

async function renderReconciliationList() {
  const result = await ReconciliationListPage({
    params: Promise.resolve({ slug: "acme" }),
    searchParams: Promise.resolve({}),
  });
  render(result);
}

/** The wizard as the server page opens it (679B). */
async function renderWizard(search: Record<string, string> = {}) {
  return render(
    await NewReconciliationPage({
      params: Promise.resolve({ slug: "acme" }),
      searchParams: Promise.resolve(search),
    })
  );
}

// ── Tests ────────────────────────────────────────────────────────

describe("Trust Reconciliation", () => {
  beforeEach(() => {
    vi.clearAllMocks();
    // FU-6b: the list page also lists the statements not yet reconciled
    mockFetchBankStatements.mockResolvedValue([]);
    // D-97: the wizard page reads the account's reconciliations for a draft; none unless a test
    // says so (a DRAFT left by an earlier test's list would open the wizard on its card)
    mockFetchReconciliations.mockResolvedValue({
      content: [],
      totalElements: 0,
      totalPages: 0,
      pageSize: 20,
      pageNumber: 0,
    });
  });

  afterEach(() => {
    cleanup();
  });

  // FU-6b (F-652C-1): a statement left behind by a refused wizard is listed with Discard; a
  // reconciled one is not listed (retired ones never come back from the list endpoint).
  // FU-6b (CodeRabbit round 1): the wizard's switcher offers every open trust account, so the
  // list covers every one too: a statement imported into another account is listed (with its
  // account's label) and can be discarded.
  it("lists unreconciled statements of every open trust account, not only the one in view (FU-6b)", async () => {
    const account = (id: string, accountName: string, isPrimary: boolean) => ({
      id,
      accountName,
      bankName: "FNB",
      branchCode: "250655",
      accountNumber: id === "acc-1" ? "1234567890" : "9876543210",
      accountType: "GENERAL",
      isPrimary,
      requireDualApproval: false,
      paymentApprovalThreshold: null,
      status: "ACTIVE",
      openedDate: "2025-01-01",
      closedDate: null,
      notes: null,
      createdAt: "2025-01-01T00:00:00Z",
      updatedAt: "2025-01-01T00:00:00Z",
      investmentBasis: null,
      section: "S86_2",
      accountNumberLast4: id === "acc-1" ? "7890" : "3210",
      isDefault: isPrimary,
    });
    vi.mocked(fetchTrustAccounts).mockResolvedValueOnce([
      account("acc-1", "Main Trust", true),
      account("acc-2", "Second Trust", false),
    ] as unknown as Awaited<ReturnType<typeof fetchTrustAccounts>>);
    mockFetchReconciliations.mockResolvedValue({
      content: [],
      totalElements: 0,
      totalPages: 0,
      pageSize: 20,
      pageNumber: 0,
    });
    mockFetchBankStatements.mockImplementation(async (accountId: string) =>
      accountId === "acc-2"
        ? [
            {
              id: "stmt-other",
              fileName: "second-account.csv",
              periodStart: "2026-11-01",
              periodEnd: "2026-11-15",
              lineCount: 2,
              matchedCount: 0,
              status: "IMPORTED",
            },
          ]
        : []
    );

    await renderReconciliationList();

    expect(mockFetchBankStatements).toHaveBeenCalledWith("acc-1");
    expect(mockFetchBankStatements).toHaveBeenCalledWith("acc-2");
    const row = screen.getByTestId("open-statement-row-stmt-other");
    expect(row).toHaveTextContent("Second Trust · ••••3210");
    expect(row).toHaveTextContent("second-account.csv");
    expect(screen.getByTestId("discard-statement-stmt-other")).toBeInTheDocument();
  });

  it("lists the statements not yet reconciled, each with Discard (FU-6b)", async () => {
    mockFetchReconciliations.mockResolvedValue({
      content: [],
      totalElements: 0,
      totalPages: 0,
      pageSize: 20,
      pageNumber: 0,
    });
    mockFetchBankStatements.mockResolvedValue([
      {
        id: "stmt-left",
        fileName: "leftover.csv",
        periodStart: "2026-11-16",
        periodEnd: "2026-11-16",
        lineCount: 1,
        matchedCount: 0,
        status: "IMPORTED",
      },
      {
        id: "stmt-done",
        fileName: "october.csv",
        periodStart: "2026-10-01",
        periodEnd: "2026-10-31",
        lineCount: 9,
        matchedCount: 9,
        status: "RECONCILED",
      },
    ]);

    await renderReconciliationList();

    expect(mockFetchBankStatements).toHaveBeenCalledWith("acc-1");
    expect(screen.getByTestId("open-statement-row-stmt-left")).toHaveTextContent("leftover.csv");
    expect(screen.getByTestId("discard-statement-stmt-left")).toBeInTheDocument();
    expect(screen.queryByTestId("open-statement-row-stmt-done")).not.toBeInTheDocument();
  });

  // Test 1: Reconciliation list renders
  it("renders reconciliation list with period data", async () => {
    mockFetchReconciliations.mockResolvedValue({
      content: [
        makeRecon({
          id: "recon-1",
          periodEnd: "2026-03-31",
          isBalanced: true,
          status: "COMPLETED",
        }),
        makeRecon({
          id: "recon-2",
          periodEnd: "2026-02-28",
          isBalanced: false,
          status: "DRAFT",
          completedAt: null,
        }),
      ],
      totalElements: 2,
      totalPages: 1,
      pageSize: 20,
      pageNumber: 0,
    });

    await renderReconciliationList();

    expect(screen.getByTestId("reconciliations-table")).toBeInTheDocument();
    expect(screen.getByText("2 reconciliations found")).toBeInTheDocument();
    expect(screen.getByText("Balanced")).toBeInTheDocument();
    expect(screen.getByText("Unbalanced")).toBeInTheDocument();
    expect(screen.getByTestId("new-reconciliation-btn")).toBeInTheDocument();
  });

  // 667B: PageHeader frame and the server pager, which names the account in view (679B)
  it("frames the list in one h1 and pages on the account in view (667B, 679B)", async () => {
    mockFetchReconciliations.mockResolvedValue({
      content: [makeRecon({ id: "recon-p2", periodEnd: "2026-02-28" })],
      totalElements: 41,
      totalPages: 3,
      pageSize: 20,
      pageNumber: 1,
    });

    render(
      await ReconciliationListPage({
        params: Promise.resolve({ slug: "acme" }),
        searchParams: Promise.resolve({ page: "1" }),
      })
    );

    expect(mockFetchReconciliations).toHaveBeenCalledWith("acc-1", { page: 1, size: 20 });
    const headings = screen.getAllByRole("heading", { level: 1 });
    expect(headings).toHaveLength(1);
    expect(headings[0]).toHaveTextContent("Reconciliation");
    expect(screen.getByText("Page 2 of 3")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Previous" })).toHaveAttribute(
      "href",
      "/org/acme/trust-accounting/reconciliation?account=acc-1&page=0"
    );
    expect(screen.getByRole("link", { name: "Next" })).toHaveAttribute(
      "href",
      "/org/acme/trust-accounting/reconciliation?account=acc-1&page=2"
    );
    expect(screen.getByTestId("reconciliation-row-recon-p2")).toBeInTheDocument();
    expect(screen.getByTestId("new-reconciliation-btn")).toHaveAttribute(
      "href",
      "/org/acme/trust-accounting/reconciliation/new?account=acc-1"
    );
  });

  it("hides New Reconciliation and Discard without MANAGE_TRUST (667B)", async () => {
    const { fetchMyCapabilities } = await import("@/lib/api/capabilities");
    vi.mocked(fetchMyCapabilities).mockResolvedValueOnce({
      capabilities: ["VIEW_TRUST"],
      role: "MEMBER",
      isAdmin: false,
      isOwner: false,
    } as unknown as Awaited<ReturnType<typeof fetchMyCapabilities>>);
    mockFetchReconciliations.mockResolvedValue({
      content: [],
      totalElements: 0,
      totalPages: 0,
      pageSize: 20,
      pageNumber: 0,
    });
    mockFetchBankStatements.mockResolvedValue([
      {
        id: "stmt-member",
        fileName: "member.csv",
        periodStart: "2026-11-01",
        periodEnd: "2026-11-02",
        lineCount: 1,
        matchedCount: 0,
        status: "IMPORTED",
      },
    ]);

    await renderReconciliationList();

    expect(screen.getByTestId("open-statement-row-stmt-member")).toHaveTextContent("member.csv");
    expect(screen.queryByTestId("discard-statement-stmt-member")).not.toBeInTheDocument();
    expect(screen.queryByTestId("new-reconciliation-btn")).not.toBeInTheDocument();
    // The empty history is the shared inline EmptyState, copy unchanged
    expect(
      screen.getByText("No reconciliations yet. Start a new reconciliation to begin.")
    ).toBeInTheDocument();
  });

  it("frames the wizard in one h1; the active step badge uses the accent token (667B, K-76)", async () => {
    await renderWizard();

    const headings = screen.getAllByRole("heading", { level: 1 });
    expect(headings).toHaveLength(1);
    expect(headings[0]).toHaveTextContent("New Reconciliation");
    const badges = Array.from(
      screen.getByTestId("step-indicator").querySelectorAll("li > div:first-child")
    );
    expect(badges[0]).toHaveTextContent("1");
    expect(badges[0].className).toContain("bg-(--button-accent)");
    expect(badges[0].className).toContain("text-(--button-accent-foreground)");
    expect(badges[0].className).not.toContain("bg-teal-600");
    expect(badges[1].className).toContain("text-slate-600");
    expect(badges[1].className).not.toContain("text-slate-500");
  });

  // Test 2: Upload triggers import
  it("shows upload result after successful import", async () => {
    const mockUpload = vi.fn().mockResolvedValue({
      success: true,
      data: {
        id: "stmt-1",
        trustAccountId: "acc-1",
        periodStart: "2026-03-01",
        periodEnd: "2026-03-31",
        openingBalance: 125000,
        closingBalance: 142500,
        fileName: "march-2026.csv",
        format: "CSV",
        lineCount: 47,
        matchedCount: 0,
        status: "IMPORTED",
        importedBy: "member-1",
        createdAt: "2026-04-01T00:00:00Z",
        updatedAt: "2026-04-01T00:00:00Z",
        lines: [],
      },
    });
    const mockOnComplete = vi.fn();

    render(
      <BankStatementUpload
        accountId="acc-1"
        onUploadComplete={mockOnComplete}
        uploadAction={mockUpload}
      />
    );

    // Simulate file selection
    const fileInput = screen.getByTestId("file-input");
    const testFile = new File(["csv content"], "march-2026.csv", {
      type: "text/csv",
    });

    fireEvent.change(fileInput, { target: { files: [testFile] } });

    await waitFor(() => {
      expect(screen.getByTestId("upload-result")).toBeInTheDocument();
    });

    expect(screen.getByText("Lines imported: 47")).toBeInTheDocument();
    expect(mockOnComplete).toHaveBeenCalled();
  });

  // Test 3: Split pane renders bank lines and transactions
  it("renders split pane with bank lines and transactions", () => {
    const lines = [
      makeBankLine({
        id: "line-1",
        matchStatus: "UNMATCHED",
        amount: 15000,
      }),
      makeBankLine({
        id: "line-2",
        matchStatus: "AUTO_MATCHED",
        amount: 8000,
        lineNumber: 2,
      }),
    ];

    const transactions = [makeTx({ id: "tx-1", amount: 15000, reference: "DEP-001" })];

    render(
      <ReconciliationSplitPane
        account={MAIN_TRUST}
        lines={lines}
        unmatchedTransactions={transactions}
        reconciliation={makeRecon({ isBalanced: false }) as unknown as TrustReconciliationResponse}
        currency="ZAR"
        onMatch={vi.fn()}
        onExclude={vi.fn()}
        onUnmatch={vi.fn()}
        onRecord={vi.fn()}
        onComplete={vi.fn()}
        isCompleting={false}
      />
    );

    expect(screen.getByTestId("reconciliation-split-pane")).toBeInTheDocument();
    expect(screen.getByTestId("bank-line-line-1")).toBeInTheDocument();
    expect(screen.getByTestId("bank-line-line-2")).toBeInTheDocument();
    expect(screen.getByTestId("transaction-tx-1")).toBeInTheDocument();
    expect(screen.getByText("1 / 2 lines resolved")).toBeInTheDocument();
  });

  // 652H D-4: a reversed original and its live re-entry must not look identical in the pane.
  it("marks a reversed original 'Reversed' and leaves an approved row unmarked (652H)", () => {
    const lines = [makeBankLine({ id: "line-1", matchStatus: "UNMATCHED", amount: 1000 })];
    const transactions = [
      makeTx({ id: "tx-reversed", amount: 1000, reference: "DEP-77", status: "REVERSED" }),
      makeTx({ id: "tx-live", amount: 1000, reference: "DEP-77", status: "APPROVED" }),
    ];

    render(
      <ReconciliationSplitPane
        account={MAIN_TRUST}
        lines={lines}
        unmatchedTransactions={transactions}
        reconciliation={makeRecon({ isBalanced: false }) as unknown as TrustReconciliationResponse}
        currency="ZAR"
        onMatch={vi.fn()}
        onExclude={vi.fn()}
        onUnmatch={vi.fn()}
        onRecord={vi.fn()}
        onComplete={vi.fn()}
        isCompleting={false}
      />
    );

    const reversedRow = screen.getByTestId("transaction-tx-reversed");
    expect(within(reversedRow).getByTestId("reversed-badge-tx-reversed")).toHaveTextContent(
      "Reversed"
    );
    const liveRow = screen.getByTestId("transaction-tx-live");
    expect(within(liveRow).queryByText("Reversed", { exact: true })).not.toBeInTheDocument();
    expect(screen.queryByTestId("reversed-badge-tx-live")).not.toBeInTheDocument();
  });

  // Test 4: Manual match links items
  it("shows match button for candidate transactions when bank line selected", async () => {
    const mockOnMatch = vi.fn();
    const lines = [
      makeBankLine({
        id: "line-1",
        matchStatus: "UNMATCHED",
        amount: 15000,
      }),
    ];

    const transactions = [makeTx({ id: "tx-1", amount: 15000, reference: "DEP-001" })];

    render(
      <ReconciliationSplitPane
        account={MAIN_TRUST}
        lines={lines}
        unmatchedTransactions={transactions}
        reconciliation={makeRecon({ isBalanced: false }) as unknown as TrustReconciliationResponse}
        currency="ZAR"
        onMatch={mockOnMatch}
        onExclude={vi.fn()}
        onUnmatch={vi.fn()}
        onRecord={vi.fn()}
        onComplete={vi.fn()}
        isCompleting={false}
      />
    );

    // Click bank line to select it
    fireEvent.click(screen.getByTestId("bank-line-line-1"));

    // Should show match button on candidate transaction
    await waitFor(() => {
      expect(screen.getByTestId("match-btn-tx-1")).toBeInTheDocument();
    });
  });

  // Test 5: Complete button disabled when not balanced
  it("disables complete button when reconciliation is not balanced", () => {
    render(
      <ReconciliationSplitPane
        account={MAIN_TRUST}
        lines={[]}
        unmatchedTransactions={[]}
        reconciliation={
          makeRecon({
            isBalanced: false,
            adjustedBankBalance: 142500,
            cashbookBalance: 145000,
          }) as unknown as TrustReconciliationResponse
        }
        currency="ZAR"
        onMatch={vi.fn()}
        onExclude={vi.fn()}
        onUnmatch={vi.fn()}
        onRecord={vi.fn()}
        onComplete={vi.fn()}
        isCompleting={false}
      />
    );

    const completeBtn = screen.getByTestId("complete-reconciliation-btn");
    expect(completeBtn).toBeDisabled();
    expect(screen.getByText("Reconciliation is not balanced")).toBeInTheDocument();
  });

  // 646C R8: the summary is two comparisons with their own differences, the
  // creditor breakdown, the unresolved-line count and the excluded-lines total.
  it("shows both comparisons, the creditor breakdown and the line totals as at the period end", () => {
    render(
      <ReconciliationSplitPane
        account={MAIN_TRUST}
        lines={[]}
        unmatchedTransactions={[]}
        reconciliation={
          makeRecon({
            status: "DRAFT",
            isBalanced: false,
            bankBalance: 101000,
            outstandingDeposits: 0,
            outstandingPayments: 500,
            adjustedBankBalance: 100500,
            cashbookBalance: 101630,
            clientLedgerTotal: 100380,
            creditorBreakdown: {
              clientLedgers: 100380,
              investmentCreditors: 0,
              fundInterestAndCharges: 0,
              unidentifiedDeposits: 1250,
              otherNonClient: 0,
              interAccount: -2000,
              total: 99630,
            },
            bankToCashbookDifference: -1130,
            cashbookToCreditorsDifference: 2000,
            difference: 870,
            excludedLinesTotal: -75,
            unresolvedLineCount: 2,
          }) as unknown as TrustReconciliationResponse
        }
        currency="ZAR"
        onMatch={vi.fn()}
        onExclude={vi.fn()}
        onUnmatch={vi.fn()}
        onRecord={vi.fn()}
        onComplete={vi.fn()}
        isCompleting={false}
      />
    );

    const summary = screen.getByTestId("balance-summary");
    expect(summary).toHaveTextContent(/As at 31 Mar 2026/);
    expect(summary).not.toHaveTextContent("Three-Way Balance Check");

    const bankCashbook = screen.getByTestId("comparison-bank-cashbook");
    expect(bankCashbook).toHaveTextContent("Bank balance");
    expect(bankCashbook).toHaveTextContent("Adjusted bank balance");
    expect(bankCashbook).toHaveTextContent("Cashbook");
    expect(screen.getByTestId("bank-to-cashbook-difference").textContent).toContain(
      formatCurrency(-1130, "ZAR")
    );

    const cashbookCreditors = screen.getByTestId("comparison-cashbook-creditors");
    expect(cashbookCreditors).toHaveTextContent("Trust creditors");
    expect(cashbookCreditors.textContent).toContain(formatCurrency(99630, "ZAR"));
    expect(screen.getByTestId("cashbook-to-creditors-difference").textContent).toContain(
      formatCurrency(2000, "ZAR")
    );

    const breakdown = screen.getByTestId("creditor-breakdown");
    expect(breakdown).toHaveTextContent("Client ledgers");
    expect(breakdown).toHaveTextContent(
      "Legal Practitioners' Fidelity Fund — interest and charges"
    );
    expect(breakdown).toHaveTextContent("Unidentified deposits");
    expect(breakdown).toHaveTextContent("Placed in section 86(3) investment accounts");
    // zero terms shown only where non-zero
    expect(breakdown).not.toHaveTextContent("Investment creditors");
    expect(breakdown).not.toHaveTextContent("Other non-client trust creditors");

    expect(screen.getByTestId("unresolved-line-count")).toHaveTextContent(
      "2 statement lines are neither matched, recorded nor excluded"
    );
    expect(screen.getByTestId("excluded-lines-total").textContent).toContain(
      formatCurrency(-75, "ZAR")
    );
  });

  // 649C (ruling D-10; flips the 646C "keeps Complete enabled…" case): an unresolved line fails
  // gate G4, so Complete stays disabled even when the figures balance.
  it("disables Complete while a statement line is unresolved", () => {
    render(
      <ReconciliationSplitPane
        account={MAIN_TRUST}
        lines={[]}
        unmatchedTransactions={[]}
        reconciliation={
          makeRecon({
            status: "DRAFT",
            isBalanced: true,
            unresolvedLineCount: 1,
          }) as unknown as TrustReconciliationResponse
        }
        currency="ZAR"
        onMatch={vi.fn()}
        onExclude={vi.fn()}
        onUnmatch={vi.fn()}
        onRecord={vi.fn()}
        onComplete={vi.fn()}
        isCompleting={false}
      />
    );

    expect(screen.getByTestId("unresolved-line-count")).toHaveTextContent(
      "1 statement line is neither matched, recorded nor excluded"
    );
    expect(screen.getByTestId("complete-reconciliation-btn")).toBeDisabled();
  });

  // 649C (ruling D-10): a stored blocking flag disables Complete; a warning never does. Each flag
  // reads by its label and sentence, never the raw code.
  it("disables Complete when a blocking integrity flag is stored", () => {
    const blocking = {
      code: "UNIDENTIFIED_ITEMS_MISMATCH",
      severity: "BLOCKING",
      message: "2 unidentified-deposit ledger rows name no deposit.",
      amount: null,
      subjects: [],
    };
    const warning = {
      code: "FUND_LEDGER_IN_DEBIT",
      severity: "WARNING",
      message: "The Fund interest and charges ledger is R57,50 in debit.",
      amount: 57.5,
      subjects: [],
    };
    const props = {
      lines: [],
      unmatchedTransactions: [],
      currency: "ZAR",
      onMatch: vi.fn(),
      onExclude: vi.fn(),
      onUnmatch: vi.fn(),
      onRecord: vi.fn(),
      onComplete: vi.fn(),
      isCompleting: false,
    };
    const { rerender } = render(
      <ReconciliationSplitPane
        account={MAIN_TRUST}
        {...props}
        reconciliation={
          makeRecon({
            status: "DRAFT",
            isBalanced: true,
            integrityFlags: [blocking, warning],
          }) as unknown as TrustReconciliationResponse
        }
      />
    );

    expect(screen.getByTestId("complete-reconciliation-btn")).toBeDisabled();
    const flag = within(screen.getByTestId("reconciliation-flag-UNIDENTIFIED_ITEMS_MISMATCH"));
    expect(flag.getByText("Blocking")).toBeInTheDocument();
    expect(
      flag.getByText("Unidentified deposits do not agree with their ledger")
    ).toBeInTheDocument();
    expect(flag.getByText(blocking.message)).toBeInTheDocument();
    expect(
      within(screen.getByTestId("reconciliation-flag-FUND_LEDGER_IN_DEBIT")).getByText("Warning")
    ).toBeInTheDocument();
    expect(screen.getByTestId("reconciliation-integrity-flags")).not.toHaveTextContent(
      /UNIDENTIFIED_ITEMS_MISMATCH|FUND_LEDGER_IN_DEBIT|BLOCKING|WARNING/
    );

    // A warning alone never blocks completion (ADR-377; ruling #5).
    rerender(
      <ReconciliationSplitPane
        account={MAIN_TRUST}
        {...props}
        reconciliation={
          makeRecon({
            status: "DRAFT",
            isBalanced: true,
            integrityFlags: [warning],
          }) as unknown as TrustReconciliationResponse
        }
      />
    );
    expect(screen.getByTestId("complete-reconciliation-btn")).toBeEnabled();
  });

  // 657D: the first statement of a taken-on account opening away from the take-on is a labelled
  // warning — never the raw code, and it never disables Complete.
  it("labels OPENING_DIFFERS_FROM_TAKE_ON as a warning that does not block completion", () => {
    const opening = {
      code: "OPENING_DIFFERS_FROM_TAKE_ON",
      severity: "WARNING",
      message:
        "The statement's balance at the take-on date (R0,00) is not the bank balance entered at take-on (R418 500,00). Check this is the statement that follows the cutover.",
      amount: 418500,
      subjects: [],
    };
    render(
      <ReconciliationSplitPane
        account={MAIN_TRUST}
        lines={[]}
        unmatchedTransactions={[]}
        currency="ZAR"
        onMatch={vi.fn()}
        onExclude={vi.fn()}
        onUnmatch={vi.fn()}
        onRecord={vi.fn()}
        onComplete={vi.fn()}
        isCompleting={false}
        reconciliation={
          makeRecon({
            status: "DRAFT",
            isBalanced: true,
            integrityFlags: [opening],
          }) as unknown as TrustReconciliationResponse
        }
      />
    );
    const flag = within(screen.getByTestId("reconciliation-flag-OPENING_DIFFERS_FROM_TAKE_ON"));
    expect(
      flag.getByText("Statement balance at the take-on date differs from the take-on")
    ).toBeInTheDocument();
    expect(flag.getByText("Warning")).toBeInTheDocument();
    expect(flag.getByText(opening.message)).toBeInTheDocument();
    expect(screen.getByTestId("reconciliation-integrity-flags")).not.toHaveTextContent(
      /OPENING_DIFFERS_FROM_TAKE_ON|WARNING/
    );
    expect(screen.getByTestId("complete-reconciliation-btn")).toBeEnabled();
  });

  // 646C R9 (F-646E-1): an unmatched row prints its registry label, never the raw type.
  it("labels an unmatched transaction from its typeLabel, not the raw type", () => {
    render(
      <ReconciliationSplitPane
        account={MAIN_TRUST}
        lines={[]}
        unmatchedTransactions={[
          makeTx({
            id: "tx-ft",
            transactionType: "FEE_TRANSFER",
            typeLabel: "Fee transfer",
            direction: "OUT",
            reference: "FT-001",
          }),
        ]}
        reconciliation={null}
        currency="ZAR"
        onMatch={vi.fn()}
        onExclude={vi.fn()}
        onUnmatch={vi.fn()}
        onRecord={vi.fn()}
        onComplete={vi.fn()}
        isCompleting={false}
      />
    );

    const row = screen.getByTestId("transaction-tx-ft");
    expect(row).toHaveTextContent("Fee transfer");
    expect(row).not.toHaveTextContent("FEE TRANSFER");
  });
  // Test 6: the wizard reaches the review step after auto-match. The backend's
  // auto-match response is counts only (TrustReconciliationService.MatchResult);
  // it has no `lines`, so the review step must take its lines from the statement.
  it("reaches the review step with the statement's lines after auto-match", async () => {
    const statement = {
      id: "stmt-1",
      trustAccountId: "acc-1",
      periodStart: "2026-03-01",
      periodEnd: "2026-03-31",
      openingBalance: 125000,
      closingBalance: 142500,
      fileName: "march-2026.csv",
      format: "CSV",
      lineCount: 2,
      matchedCount: 0,
      status: "IMPORTED",
      importedBy: "member-1",
      createdAt: "2026-04-01T00:00:00Z",
      updatedAt: "2026-04-01T00:00:00Z",
      lines: [
        makeBankLine({ id: "line-1", lineNumber: 1 }),
        makeBankLine({ id: "line-2", lineNumber: 2, reference: "PAY/2026/002", amount: -2500 }),
      ],
    };
    mockUploadBankStatement.mockResolvedValue({ success: true, data: statement });
    // The real backend shape: counts only, no `lines`.
    mockAutoMatch.mockResolvedValue({
      success: true,
      data: { totalLines: 2, autoMatched: 1, alreadyMatched: 0, unmatched: 1 },
    });
    mockFetchBankStatement.mockResolvedValue({
      ...statement,
      matchedCount: 1,
      lines: [
        makeBankLine({
          id: "line-1",
          lineNumber: 1,
          matchStatus: "AUTO_MATCHED",
          trustTransactionId: "tx-1",
          matchConfidence: 0.8,
        }),
        makeBankLine({ id: "line-2", lineNumber: 2, reference: "PAY/2026/002", amount: -2500 }),
      ],
    });
    mockCreateReconciliation.mockResolvedValue({
      success: true,
      data: makeRecon({ status: "DRAFT", isBalanced: false, completedAt: null }),
    });
    mockCalculateReconciliation.mockResolvedValue({
      success: true,
      data: makeRecon({ status: "DRAFT", isBalanced: false, completedAt: null }),
    });

    await renderWizard();

    // Step 1: account (primary preselected) + period end
    expect(screen.getByTestId("trust-account-chip")).toHaveTextContent("Main Trust");
    fireEvent.change(screen.getByTestId("period-end-input"), {
      target: { value: "2026-03-31" },
    });
    fireEvent.click(screen.getByTestId("step-next-btn"));

    // Step 2: upload
    fireEvent.change(await screen.findByTestId("file-input"), {
      target: { files: [new File(["csv"], "march-2026.csv", { type: "text/csv" })] },
    });
    await waitFor(() => expect(screen.getByTestId("step-next-btn")).toBeEnabled());
    fireEvent.click(screen.getByTestId("step-next-btn"));

    // Step 3: auto-match
    fireEvent.click(await screen.findByTestId("auto-match-btn"));
    expect(await screen.findByText("Auto-matched 1 lines")).toBeInTheDocument();
    fireEvent.click(screen.getByTestId("step-next-btn"));

    // Step 4: the split pane shows both lines with their post-match statuses
    expect(await screen.findByTestId("reconciliation-split-pane")).toBeInTheDocument();
    expect(screen.getByTestId("bank-line-line-1")).toBeInTheDocument();
    expect(screen.getByTestId("bank-line-line-2")).toBeInTheDocument();
    expect(screen.getByText("1 / 2 lines resolved")).toBeInTheDocument();
    expect(mockFetchBankStatement).toHaveBeenCalledWith("stmt-1");
  });
  // FU-6b: the wizard's first upload replaces nothing; a corrected re-upload replaces the statement
  // the wizard already uploaded (never a second copy of the same period).
  it("re-uploads in the wizard replace the wizard's statement (FU-6b)", async () => {
    const uploaded = (id: string) => ({
      success: true,
      data: {
        id,
        trustAccountId: "acc-1",
        periodStart: "2026-03-01",
        periodEnd: "2026-03-31",
        openingBalance: 0,
        closingBalance: 15000,
        fileName: `${id}.csv`,
        format: "CSV",
        lineCount: 1,
        matchedCount: 0,
        status: "IMPORTED",
        importedBy: "member-1",
        createdAt: "2026-04-01T00:00:00Z",
        updatedAt: "2026-04-01T00:00:00Z",
        lines: [makeBankLine()],
      },
    });
    mockUploadBankStatement
      .mockResolvedValueOnce(uploaded("stmt-a"))
      .mockResolvedValueOnce(uploaded("stmt-b"));

    await renderWizard();
    expect(screen.getByTestId("trust-account-chip")).toHaveTextContent("Main Trust");
    fireEvent.change(screen.getByTestId("period-end-input"), {
      target: { value: "2026-03-31" },
    });
    fireEvent.click(screen.getByTestId("step-next-btn"));
    const csvFile = () => new File(["csv"], "march-2026.csv", { type: "text/csv" });
    fireEvent.change(await screen.findByTestId("file-input"), { target: { files: [csvFile()] } });
    await waitFor(() => expect(mockUploadBankStatement).toHaveBeenCalledTimes(1));
    expect(mockUploadBankStatement).toHaveBeenNthCalledWith(
      1,
      "acc-1",
      expect.any(File),
      undefined,
      expect.any(String)
    );

    fireEvent.change(screen.getByTestId("file-input"), { target: { files: [csvFile()] } });
    await waitFor(() => expect(mockUploadBankStatement).toHaveBeenCalledTimes(2));
    expect(mockUploadBankStatement).toHaveBeenNthCalledWith(
      2,
      "acc-1",
      expect.any(File),
      "stmt-a",
      expect.any(String)
    );
  });

  // FU-6b (CodeRabbit round 1): an upload that completes after the wizard was reset (the period
  // changed while it uploaded) is dropped — it never becomes the wizard's statement, so the next
  // upload replaces nothing instead of naming the stale statement.
  it("drops an upload that completes after a wizard reset (FU-6b)", async () => {
    let finishUpload: (v: unknown) => void = () => {};
    mockUploadBankStatement
      .mockReturnValueOnce(new Promise((resolve) => (finishUpload = resolve)))
      .mockResolvedValueOnce({
        success: true,
        data: {
          id: "stmt-fresh",
          trustAccountId: "acc-1",
          periodStart: "2026-04-01",
          periodEnd: "2026-04-30",
          openingBalance: 0,
          closingBalance: 0,
          fileName: "april.csv",
          format: "CSV",
          lineCount: 1,
          matchedCount: 0,
          status: "IMPORTED",
          importedBy: "member-1",
          createdAt: "2026-05-01T00:00:00Z",
          updatedAt: "2026-05-01T00:00:00Z",
          lines: [makeBankLine()],
        },
      });

    await renderWizard();
    expect(screen.getByTestId("trust-account-chip")).toHaveTextContent("Main Trust");
    fireEvent.change(screen.getByTestId("period-end-input"), { target: { value: "2026-03-31" } });
    fireEvent.click(screen.getByTestId("step-next-btn"));
    const csvFile = () => new File(["csv"], "march-2026.csv", { type: "text/csv" });
    fireEvent.change(await screen.findByTestId("file-input"), { target: { files: [csvFile()] } });
    await waitFor(() => expect(mockUploadBankStatement).toHaveBeenCalledTimes(1));

    // While it uploads: back to step 1, a different period end (a reset), then step 2 again
    fireEvent.click(screen.getByRole("button", { name: "Back" }));
    fireEvent.change(await screen.findByTestId("period-end-input"), {
      target: { value: "2026-04-30" },
    });
    fireEvent.click(screen.getByTestId("step-next-btn"));
    await screen.findByTestId("file-input");

    await act(async () => {
      finishUpload({
        success: true,
        data: {
          id: "stmt-stale",
          trustAccountId: "acc-1",
          periodStart: "2026-03-01",
          periodEnd: "2026-03-31",
          openingBalance: 0,
          closingBalance: 0,
          fileName: "march-2026.csv",
          format: "CSV",
          lineCount: 1,
          matchedCount: 0,
          status: "IMPORTED",
          importedBy: "member-1",
          createdAt: "2026-04-01T00:00:00Z",
          updatedAt: "2026-04-01T00:00:00Z",
          lines: [makeBankLine()],
        },
      });
    });
    expect(screen.getByTestId("step-next-btn")).toBeDisabled();

    fireEvent.change(screen.getByTestId("file-input"), { target: { files: [csvFile()] } });
    await waitFor(() => expect(mockUploadBankStatement).toHaveBeenCalledTimes(2));
    expect(mockUploadBankStatement).toHaveBeenNthCalledWith(
      2,
      "acc-1",
      expect.any(File),
      undefined,
      expect.any(String)
    );
    await waitFor(() => expect(screen.getByTestId("step-next-btn")).toBeEnabled());
  });

  // Test 7: while auto-match (and the statement re-read) is in flight, the user
  // cannot go back and change the account/period under it.
  it("disables Back on the auto-match step while auto-match is running", async () => {
    mockUploadBankStatement.mockResolvedValue({
      success: true,
      data: {
        id: "stmt-1",
        trustAccountId: "acc-1",
        periodStart: "2026-03-01",
        periodEnd: "2026-03-31",
        openingBalance: 0,
        closingBalance: 15000,
        fileName: "march-2026.csv",
        format: "CSV",
        lineCount: 1,
        matchedCount: 0,
        status: "IMPORTED",
        importedBy: "member-1",
        createdAt: "2026-04-01T00:00:00Z",
        updatedAt: "2026-04-01T00:00:00Z",
        lines: [makeBankLine()],
      },
    });
    let finishAutoMatch: (v: unknown) => void = () => {};
    mockAutoMatch.mockReturnValue(new Promise((resolve) => (finishAutoMatch = resolve)));
    let finishRefresh: (v: unknown) => void = () => {};
    mockFetchBankStatement.mockReturnValue(new Promise((resolve) => (finishRefresh = resolve)));

    await renderWizard();
    expect(screen.getByTestId("trust-account-chip")).toHaveTextContent("Main Trust");
    fireEvent.change(screen.getByTestId("period-end-input"), {
      target: { value: "2026-03-31" },
    });
    fireEvent.click(screen.getByTestId("step-next-btn"));
    fireEvent.change(await screen.findByTestId("file-input"), {
      target: { files: [new File(["csv"], "march-2026.csv", { type: "text/csv" })] },
    });
    await waitFor(() => expect(screen.getByTestId("step-next-btn")).toBeEnabled());
    fireEvent.click(screen.getByTestId("step-next-btn"));

    fireEvent.click(await screen.findByTestId("auto-match-btn"));
    await waitFor(() => expect(screen.getByTestId("auto-match-back-btn")).toBeDisabled());

    await act(async () => {
      finishAutoMatch({
        success: true,
        data: { totalLines: 1, autoMatched: 0, alreadyMatched: 0, unmatched: 1 },
      });
    });
    // Auto-match has resolved but the statement re-read has not: still blocked.
    await waitFor(() => expect(mockFetchBankStatement).toHaveBeenCalledWith("stmt-1"));
    expect(screen.getByTestId("auto-match-back-btn")).toBeDisabled();

    await act(async () => {
      finishRefresh({ id: "stmt-1", lines: [makeBankLine()] });
    });
    await waitFor(() => expect(screen.getByTestId("auto-match-back-btn")).toBeEnabled());
  });
  // Drives the wizard to step 3 with an auto-match that resolves every line.
  async function driveToReviewWithAllLinesAutoMatched() {
    const line = makeBankLine({ id: "line-1" });
    mockUploadBankStatement.mockResolvedValue({
      success: true,
      data: {
        id: "stmt-1",
        trustAccountId: "acc-1",
        periodStart: "2026-03-01",
        periodEnd: "2026-03-31",
        openingBalance: 0,
        closingBalance: 15000,
        fileName: "march-2026.csv",
        format: "CSV",
        lineCount: 1,
        matchedCount: 0,
        status: "IMPORTED",
        importedBy: "member-1",
        createdAt: "2026-04-01T00:00:00Z",
        updatedAt: "2026-04-01T00:00:00Z",
        lines: [line],
      },
    });
    mockAutoMatch.mockResolvedValue({
      success: true,
      data: { totalLines: 1, autoMatched: 1, alreadyMatched: 0, unmatched: 0 },
    });
    mockFetchBankStatement.mockResolvedValue({
      id: "stmt-1",
      lines: [{ ...line, matchStatus: "AUTO_MATCHED", trustTransactionId: "tx-1" }],
    });
    // What POST /api/trust-reconciliations returns: a DRAFT with every balance at zero.
    mockCreateReconciliation.mockResolvedValue({
      success: true,
      data: makeRecon({
        status: "DRAFT",
        isBalanced: false,
        completedAt: null,
        completedBy: null,
        bankBalance: 0,
        cashbookBalance: 0,
        clientLedgerTotal: 0,
        outstandingDeposits: 0,
        outstandingPayments: 0,
        adjustedBankBalance: 0,
      }),
    });

    await renderWizard();
    expect(screen.getByTestId("trust-account-chip")).toHaveTextContent("Main Trust");
    fireEvent.change(screen.getByTestId("period-end-input"), {
      target: { value: "2026-03-31" },
    });
    fireEvent.click(screen.getByTestId("step-next-btn"));
    fireEvent.change(await screen.findByTestId("file-input"), {
      target: { files: [new File(["csv"], "march-2026.csv", { type: "text/csv" })] },
    });
    await waitFor(() => expect(screen.getByTestId("step-next-btn")).toBeEnabled());
    fireEvent.click(screen.getByTestId("step-next-btn"));
    fireEvent.click(await screen.findByTestId("auto-match-btn"));
    expect(await screen.findByText("Auto-matched 1 lines")).toBeInTheDocument();
  }

  // Test 8: the review step opens on calculated balances, so a statement that
  // auto-match fully resolved can be completed without a manual action.
  it("calculates the reconciliation on entering review so it can be completed", async () => {
    await driveToReviewWithAllLinesAutoMatched();
    mockCalculateReconciliation.mockResolvedValue({
      success: true,
      data: makeRecon({
        status: "DRAFT",
        isBalanced: true,
        completedAt: null,
        completedBy: null,
        bankBalance: 15000,
        cashbookBalance: 15000,
        clientLedgerTotal: 15000,
        outstandingDeposits: 0,
        outstandingPayments: 0,
        adjustedBankBalance: 15000,
      }),
    });

    fireEvent.click(screen.getByTestId("step-next-btn"));

    expect(await screen.findByTestId("reconciliation-split-pane")).toBeInTheDocument();
    expect(mockCalculateReconciliation).toHaveBeenCalledWith(
      "recon-1",
      "stmt-1",
      expect.any(String)
    );
    expect(screen.getByText("1 / 1 lines resolved")).toBeInTheDocument();
    expect(screen.getByTestId("complete-reconciliation-btn")).toBeEnabled();
  });

  // Test 9: if that first calculation fails, the user stays on step 3 with the
  // error (retrying recalculates the existing reconciliation; no second draft).
  it("stays on the auto-match step with an error when the first calculation fails", async () => {
    await driveToReviewWithAllLinesAutoMatched();
    mockCalculateReconciliation.mockResolvedValueOnce({
      success: false,
      error: "Calculation failed",
    });

    fireEvent.click(screen.getByTestId("step-next-btn"));

    expect(await screen.findByText("Calculation failed")).toBeInTheDocument();
    expect(screen.getByTestId("step-auto-match")).toBeInTheDocument();
    expect(screen.queryByTestId("reconciliation-split-pane")).not.toBeInTheDocument();

    mockCalculateReconciliation.mockResolvedValueOnce({
      success: true,
      data: makeRecon({ status: "DRAFT", isBalanced: true, completedAt: null }),
    });
    fireEvent.click(screen.getByTestId("step-next-btn"));
    expect(await screen.findByTestId("reconciliation-split-pane")).toBeInTheDocument();
    expect(mockCreateReconciliation).toHaveBeenCalledTimes(1);
    expect(mockCalculateReconciliation).toHaveBeenCalledTimes(2);
  });

  // 648B F-11 review: calculate posts nothing, and a 5xx leaves its key IN_PROGRESS on the server —
  // so every calculate takes a fresh key; one transient 500 never blocks the next recalculation.
  it("sends the calculate after a 500 with a different Idempotency-Key", async () => {
    await driveToReviewWithAllLinesAutoMatched();
    mockCalculateReconciliation.mockResolvedValueOnce({
      success: false,
      error: "Internal Server Error",
      outcomeUnknown: true,
    });

    fireEvent.click(screen.getByTestId("step-next-btn"));
    expect(await screen.findByText("Internal Server Error")).toBeInTheDocument();

    mockCalculateReconciliation.mockResolvedValueOnce({
      success: true,
      data: makeRecon({ status: "DRAFT", isBalanced: true, completedAt: null }),
    });
    fireEvent.click(screen.getByTestId("step-next-btn"));
    expect(await screen.findByTestId("reconciliation-split-pane")).toBeInTheDocument();

    const calls = mockCalculateReconciliation.mock.calls;
    expect(calls).toHaveLength(2);
    expect(calls[0].slice(0, 2)).toEqual(calls[1].slice(0, 2)); // the same request
    expect(calls[0][2]).toEqual(expect.any(String));
    expect(calls[1][2]).toEqual(expect.any(String));
    expect(calls[1][2]).not.toBe(calls[0][2]); // a fresh key, not the stuck one
  });

  // 652C (§16.3.12): a re-upload resets the wizard and drops its handle to the draft; the next
  // Review Matches asks for the reconciliation again with the new statement, and the backend's
  // get-or-create returns the same draft re-pointed to it — no orphan handling in the wizard.
  it("after a re-upload, Review Matches asks for the reconciliation again and continues the same draft (652C)", async () => {
    await driveToReviewWithAllLinesAutoMatched();
    mockCalculateReconciliation.mockResolvedValue({
      success: true,
      data: makeRecon({ status: "DRAFT", isBalanced: true, completedAt: null, completedBy: null }),
    });
    fireEvent.click(screen.getByTestId("step-next-btn"));
    expect(await screen.findByTestId("reconciliation-split-pane")).toBeInTheDocument();

    // Back to step 2 and upload the corrected statement
    fireEvent.click(screen.getByRole("button", { name: "Back", hidden: true }));
    fireEvent.click(await screen.findByTestId("auto-match-back-btn"));
    const line2 = makeBankLine({ id: "line-2" });
    mockUploadBankStatement.mockResolvedValueOnce({
      success: true,
      data: {
        id: "stmt-2",
        trustAccountId: "acc-1",
        periodStart: "2026-03-01",
        periodEnd: "2026-03-31",
        openingBalance: 0,
        closingBalance: 15000,
        fileName: "march-2026-corrected.csv",
        format: "CSV",
        lineCount: 1,
        matchedCount: 0,
        status: "IMPORTED",
        importedBy: "member-1",
        createdAt: "2026-04-02T00:00:00Z",
        updatedAt: "2026-04-02T00:00:00Z",
        lines: [line2],
      },
    });
    mockFetchBankStatement.mockResolvedValue({
      id: "stmt-2",
      lines: [{ ...line2, matchStatus: "AUTO_MATCHED", trustTransactionId: "tx-1" }],
    });
    mockCreateReconciliation.mockResolvedValueOnce({
      success: true,
      data: makeRecon({
        id: "recon-1",
        bankStatementId: "stmt-2",
        status: "DRAFT",
        isBalanced: true,
        completedAt: null,
        completedBy: null,
      }),
    });
    fireEvent.change(await screen.findByTestId("file-input"), {
      target: { files: [new File(["csv"], "march-2026-corrected.csv", { type: "text/csv" })] },
    });
    await waitFor(() => expect(mockUploadBankStatement).toHaveBeenCalledTimes(2));
    await waitFor(() => expect(screen.getByTestId("step-next-btn")).toBeEnabled());
    fireEvent.click(screen.getByTestId("step-next-btn"));
    fireEvent.click(await screen.findByTestId("auto-match-btn"));
    expect(await screen.findByText("Auto-matched 1 lines")).toBeInTheDocument();
    fireEvent.click(screen.getByTestId("step-next-btn"));

    expect(await screen.findByTestId("reconciliation-split-pane")).toBeInTheDocument();
    expect(mockCreateReconciliation).toHaveBeenCalledTimes(2);
    expect(mockCreateReconciliation).toHaveBeenNthCalledWith(
      1,
      "acc-1",
      {
        periodEnd: "2026-03-31",
        bankStatementId: "stmt-1",
      },
      expect.any(String)
    );
    expect(mockCreateReconciliation).toHaveBeenNthCalledWith(
      2,
      "acc-1",
      {
        periodEnd: "2026-03-31",
        bankStatementId: "stmt-2",
      },
      expect.any(String)
    );
    expect(mockCalculateReconciliation).toHaveBeenLastCalledWith(
      "recon-1",
      "stmt-2",
      expect.any(String)
    );
    expect(screen.queryByTestId("reconciliation-error")).not.toBeInTheDocument();
  });

  // 652C: a period already reconciled is refused at create (409); the banner heads the refusal
  // with its title and the wizard stays on the auto-match step without calculating.
  it("shows the refusal when the period is already reconciled and stays on the auto-match step (652C)", async () => {
    await driveToReviewWithAllLinesAutoMatched();
    const detail =
      "This trust account was reconciled to 31 March 2026. A completed reconciliation cannot be changed; choose a later period end.";
    mockCreateReconciliation.mockResolvedValueOnce({
      success: false,
      error: detail,
      errorTitle: "This period is already reconciled",
    });

    fireEvent.click(screen.getByTestId("step-next-btn"));

    const banner = await screen.findByTestId("reconciliation-error");
    expect(within(banner).getByTestId("reconciliation-error-title")).toHaveTextContent(
      /^This period is already reconciled$/
    );
    expect(within(banner).getByText(detail)).toBeInTheDocument();
    expect(screen.getByTestId("step-auto-match")).toBeInTheDocument();
    expect(screen.queryByTestId("reconciliation-split-pane")).not.toBeInTheDocument();
    expect(mockCalculateReconciliation).not.toHaveBeenCalled();
  });
  // 649C (§16.5.3, ruling D-9): the gate refuses once with every failed condition; the refusal
  // rolls back, so the wizard recalculates to show the figures the gate saw, then the sentences.
  it("shows the refusal's sentences and refreshes the figures when completion is refused", async () => {
    await driveToReviewWithAllLinesAutoMatched();
    const refusal =
      "Adjusted bank balance R2 250,00 differs from the cashbook R1 000,00 by R1 250,00 as at 31 March 2026. 1 statement line is neither matched, recorded nor excluded.";
    mockCalculateReconciliation
      .mockResolvedValueOnce({
        success: true,
        data: makeRecon({ status: "DRAFT", isBalanced: true, completedAt: null }),
      })
      .mockResolvedValueOnce({
        success: true,
        data: makeRecon({
          status: "DRAFT",
          completedAt: null,
          isBalanced: false,
          bankBalance: 2250,
          outstandingDeposits: 0,
          outstandingPayments: 0,
          adjustedBankBalance: 2250,
          cashbookBalance: 1000,
          bankToCashbookDifference: 1250,
          unresolvedLineCount: 1,
          integrityFlags: [
            {
              code: "BANK_DIFFERENCE",
              severity: "BLOCKING",
              message:
                "Adjusted bank balance R2 250,00 differs from the cashbook R1 000,00 by R1 250,00 as at 31 March 2026.",
              amount: 1250,
              subjects: [],
            },
            {
              code: "UNRESOLVED_STATEMENT_LINES",
              severity: "BLOCKING",
              message: "1 statement line is neither matched, recorded nor excluded.",
              amount: null,
              subjects: [],
            },
          ],
        }),
      });
    mockCompleteReconciliation.mockResolvedValue({ success: false, error: refusal });

    fireEvent.click(screen.getByTestId("step-next-btn"));
    expect(await screen.findByTestId("reconciliation-split-pane")).toBeInTheDocument();
    expect(screen.getByTestId("complete-reconciliation-btn")).toBeEnabled();

    fireEvent.click(screen.getByTestId("complete-reconciliation-btn"));

    expect(await screen.findByTestId("reconciliation-error")).toHaveTextContent(refusal);
    expect(mockCompleteReconciliation).toHaveBeenCalledWith(
      "recon-1",
      "stmt-1",
      expect.any(String)
    );
    expect(mockCalculateReconciliation).toHaveBeenCalledTimes(2);
    // The summary now shows the recalculated figures and the gate's flags.
    expect(screen.getByTestId("bank-to-cashbook-difference").textContent).toBe(
      formatCurrency(1250, "ZAR")
    );
    expect(screen.getByTestId("unresolved-line-count")).toHaveTextContent(
      "1 statement line is neither matched, recorded nor excluded"
    );
    expect(screen.getByTestId("reconciliation-flag-BANK_DIFFERENCE")).toBeInTheDocument();
    expect(screen.getByTestId("complete-reconciliation-btn")).toBeDisabled();
    expect(screen.queryByTestId("step-complete")).not.toBeInTheDocument();
  });

  // F-OBS-1: a refusal can come from another user's change (here: line-1 unmatched elsewhere), so
  // the wizard also re-reads the statement lines and the candidate transactions — the progress
  // count, the line badge and the line's actions follow the database, not the wizard's old state.
  it("re-reads the statement lines and transactions when completion is refused", async () => {
    await driveToReviewWithAllLinesAutoMatched();
    mockCalculateReconciliation
      .mockResolvedValueOnce({
        success: true,
        data: makeRecon({ status: "DRAFT", isBalanced: true, completedAt: null }),
      })
      .mockResolvedValueOnce({
        success: true,
        data: makeRecon({
          status: "DRAFT",
          completedAt: null,
          isBalanced: false,
          unresolvedLineCount: 1,
        }),
      });
    mockCompleteReconciliation.mockResolvedValue({
      success: false,
      error: "1 statement line is neither matched, recorded nor excluded.",
    });

    fireEvent.click(screen.getByTestId("step-next-btn"));
    expect(await screen.findByTestId("reconciliation-split-pane")).toBeInTheDocument();
    expect(screen.getByText("1 / 1 lines resolved")).toBeInTheDocument();
    expect(screen.getByTestId("unmatch-btn-line-1")).toBeInTheDocument();
    const statementReads = mockFetchBankStatement.mock.calls.length;
    const transactionReads = vi.mocked(fetchTransactions).mock.calls.length;

    // Another user unmatched line-1: the database now has it UNMATCHED and tx-1 free again.
    mockFetchBankStatement.mockResolvedValue({
      id: "stmt-1",
      lines: [makeBankLine({ id: "line-1", matchStatus: "UNMATCHED", trustTransactionId: null })],
    });
    vi.mocked(fetchTransactions).mockResolvedValueOnce({
      content: [makeTx({ id: "tx-1" })],
      totalElements: 1,
      totalPages: 1,
      pageSize: 1000,
      pageNumber: 0,
    });

    fireEvent.click(screen.getByTestId("complete-reconciliation-btn"));

    expect(await screen.findByTestId("reconciliation-error")).toBeInTheDocument();
    expect(mockFetchBankStatement).toHaveBeenCalledTimes(statementReads + 1);
    expect(mockFetchBankStatement).toHaveBeenLastCalledWith("stmt-1");
    // One re-read of the unmatched transactions is three fetches: RECORDED, APPROVED (652B) and
    // REVERSED (652H).
    expect(vi.mocked(fetchTransactions)).toHaveBeenCalledTimes(transactionReads + 3);
    expect(await screen.findByText("0 / 1 lines resolved")).toBeInTheDocument();
    const line = screen.getByTestId("bank-line-line-1");
    expect(within(line).getByText("Unmatched")).toBeInTheDocument();
    expect(screen.queryByTestId("unmatch-btn-line-1")).not.toBeInTheDocument();
    expect(screen.getByTestId("transaction-tx-1")).toBeInTheDocument();
    // The line can be resolved again on screen: selecting it offers its actions.
    fireEvent.click(line);
    expect(screen.getByTestId("exclude-btn-line-1")).toBeInTheDocument();
    expect(screen.getByTestId("match-btn-tx-1")).toBeInTheDocument();
  });

  // F-OBS-1: if the re-read fails the refusal stays on screen and says the lines may be stale.
  it("keeps the refusal and says the lines may be out of date when the re-read fails", async () => {
    await driveToReviewWithAllLinesAutoMatched();
    mockCalculateReconciliation.mockResolvedValue({
      success: true,
      data: makeRecon({ status: "DRAFT", isBalanced: true, completedAt: null }),
    });
    mockCompleteReconciliation.mockResolvedValue({
      success: false,
      error: "1 statement line is neither matched, recorded nor excluded.",
    });

    fireEvent.click(screen.getByTestId("step-next-btn"));
    expect(await screen.findByTestId("reconciliation-split-pane")).toBeInTheDocument();
    mockFetchBankStatement.mockRejectedValueOnce(new Error("Network down"));
    fireEvent.click(screen.getByTestId("complete-reconciliation-btn"));

    expect(await screen.findByTestId("reconciliation-error")).toHaveTextContent(
      "1 statement line is neither matched, recorded nor excluded. The statement lines could not be refreshed and may be out of date."
    );
    expect(screen.getByText("1 / 1 lines resolved")).toBeInTheDocument();
  });

  // O-OBS-2: the refusal's ProblemDetail title is the banner heading, its sentences beneath it.
  it("shows the refusal's title as the banner heading above its sentences", async () => {
    await driveToReviewWithAllLinesAutoMatched();
    const sentences =
      "Adjusted bank balance R2 250,00 differs from the cashbook R1 000,00 by R1 250,00 as at 31 March 2026. 1 statement line is neither matched, recorded nor excluded.";
    mockCalculateReconciliation.mockResolvedValue({
      success: true,
      data: makeRecon({ status: "DRAFT", isBalanced: true, completedAt: null }),
    });
    mockCompleteReconciliation.mockResolvedValue({
      success: false,
      error: sentences,
      errorTitle: "Reconciliation does not balance",
    });

    fireEvent.click(screen.getByTestId("step-next-btn"));
    expect(await screen.findByTestId("reconciliation-split-pane")).toBeInTheDocument();
    fireEvent.click(screen.getByTestId("complete-reconciliation-btn"));

    const banner = await screen.findByTestId("reconciliation-error");
    const title = within(banner).getByTestId("reconciliation-error-title");
    expect(title).toHaveTextContent(/^Reconciliation does not balance$/);
    expect(within(banner).getByText(sentences)).toBeInTheDocument();
    // The heading comes first, the sentences beneath it.
    expect(banner.firstElementChild).toBe(title);
  });

  // 652C CodeRabbit round 1: complete names the statement this wizard reviewed; a draft re-pointed
  // since by a continuation in another tab is refused 409 — the banner heads it and the wizard
  // stays on the review step (no completion step).
  it("sends the reviewed statement with complete and keeps the review step on a stale-statement 409 (652C)", async () => {
    await driveToReviewWithAllLinesAutoMatched();
    const detail =
      "Since you opened it, this reconciliation was continued with another bank statement. Reload the reconciliation and review the statement it now uses before you continue.";
    mockCalculateReconciliation.mockResolvedValueOnce({
      success: true,
      data: makeRecon({ status: "DRAFT", isBalanced: true, completedAt: null }),
    });
    mockCalculateReconciliation.mockResolvedValue({
      success: false,
      error: detail,
      errorTitle: "This reconciliation now uses a different statement",
    });
    mockCompleteReconciliation.mockResolvedValue({
      success: false,
      error: detail,
      errorTitle: "This reconciliation now uses a different statement",
    });

    fireEvent.click(screen.getByTestId("step-next-btn"));
    expect(await screen.findByTestId("reconciliation-split-pane")).toBeInTheDocument();
    expect(mockCalculateReconciliation).toHaveBeenCalledWith(
      "recon-1",
      "stmt-1",
      expect.any(String)
    );
    fireEvent.click(screen.getByTestId("complete-reconciliation-btn"));

    const banner = await screen.findByTestId("reconciliation-error");
    expect(mockCompleteReconciliation).toHaveBeenCalledWith(
      "recon-1",
      "stmt-1",
      expect.any(String)
    );
    expect(within(banner).getByTestId("reconciliation-error-title")).toHaveTextContent(
      /^This reconciliation now uses a different statement$/
    );
    expect(within(banner).getByText(detail)).toBeInTheDocument();
    expect(screen.queryByTestId("step-complete")).not.toBeInTheDocument();
    expect(screen.getByTestId("reconciliation-split-pane")).toBeInTheDocument();
  });

  // A banner error without a title (every other wizard error) stays a plain message.
  it("shows a refusal without a title as a plain message", async () => {
    await driveToReviewWithAllLinesAutoMatched();
    mockCalculateReconciliation.mockResolvedValue({
      success: true,
      data: makeRecon({ status: "DRAFT", isBalanced: true, completedAt: null }),
    });
    mockCompleteReconciliation.mockResolvedValue({ success: false, error: "Network down" });

    fireEvent.click(screen.getByTestId("step-next-btn"));
    expect(await screen.findByTestId("reconciliation-split-pane")).toBeInTheDocument();
    fireEvent.click(screen.getByTestId("complete-reconciliation-btn"));

    const banner = await screen.findByTestId("reconciliation-error");
    expect(banner).toHaveTextContent(/^Network down$/);
    expect(within(banner).queryByTestId("reconciliation-error-title")).not.toBeInTheDocument();
  });

  it("completes when balanced with no unresolved lines and no blocking flag", async () => {
    await driveToReviewWithAllLinesAutoMatched();
    mockCalculateReconciliation.mockResolvedValue({
      success: true,
      data: makeRecon({ status: "DRAFT", isBalanced: true, completedAt: null }),
    });
    mockCompleteReconciliation.mockResolvedValue({
      success: true,
      data: makeRecon({ status: "COMPLETED" }),
    });

    fireEvent.click(screen.getByTestId("step-next-btn"));
    expect(await screen.findByTestId("reconciliation-split-pane")).toBeInTheDocument();
    fireEvent.click(screen.getByTestId("complete-reconciliation-btn"));

    expect(await screen.findByTestId("step-complete")).toBeInTheDocument();
    expect(mockCompleteReconciliation).toHaveBeenCalledWith(
      "recon-1",
      "stmt-1",
      expect.any(String)
    );
    expect(mockCalculateReconciliation).toHaveBeenCalledTimes(1);
    expect(screen.queryByTestId("reconciliation-error")).not.toBeInTheDocument();
  });

  // 650A: the Rule 54.15 monthly list lock
  describe("monthly list lock (650A)", () => {
    /** The currency as the DOM's normalised text content reads it (non-breaking spaces → spaces). */
    const zar = (amount: number) => formatCurrency(amount, "ZAR").replace(/\s/g, " ");

    it("marks a month-end reconciliation's locked list on the list page, and nothing on a draft", async () => {
      mockFetchReconciliations.mockResolvedValue({
        content: [
          makeRecon({ id: "recon-1", monthlyListId: "list-1" }),
          makeRecon({
            id: "recon-2",
            periodEnd: "2026-04-15",
            status: "DRAFT",
            completedAt: null,
            monthlyListId: null,
          }),
        ],
        totalElements: 2,
        totalPages: 1,
        pageSize: 20,
        pageNumber: 0,
      });

      await renderReconciliationList();

      const marker = screen.getByTestId("list-locked-recon-1");
      expect(marker).toHaveTextContent("List locked");
      expect(marker).toHaveAttribute(
        "href",
        "/org/acme/trust-accounting/reconciliation/lists/list-1?account=acc-1"
      );
      expect(screen.queryByTestId("list-locked-recon-2")).not.toBeInTheDocument();
    });

    it("says on step 5 that the month's list was locked and links to it", async () => {
      await driveToReviewWithAllLinesAutoMatched();
      mockCalculateReconciliation.mockResolvedValue({
        success: true,
        data: makeRecon({ status: "DRAFT", isBalanced: true, completedAt: null }),
      });
      mockCompleteReconciliation.mockResolvedValue({
        success: true,
        data: makeRecon({ status: "COMPLETED", monthlyListId: "list-1" }),
      });

      fireEvent.click(screen.getByTestId("step-next-btn"));
      expect(await screen.findByTestId("reconciliation-split-pane")).toBeInTheDocument();
      fireEvent.click(screen.getByTestId("complete-reconciliation-btn"));

      const locked = await screen.findByTestId("monthly-list-locked");
      expect(locked).toHaveTextContent("March 2026 list locked");
      expect(locked).toHaveTextContent(
        `${zar(145000)} agrees with the cashbook and the adjusted bank balance.`
      );
      expect(screen.getByTestId("view-locked-list")).toHaveAttribute(
        "href",
        "/org/acme/trust-accounting/reconciliation/lists/list-1?account=acc-1"
      );
      expect(screen.queryByTestId("monthly-list-not-locked")).not.toBeInTheDocument();
    });

    it("says on step 5 that no list was locked for a mid-month period end", async () => {
      await driveToReviewWithAllLinesAutoMatched();
      mockCalculateReconciliation.mockResolvedValue({
        success: true,
        data: makeRecon({ status: "DRAFT", isBalanced: true, completedAt: null }),
      });
      mockCompleteReconciliation.mockResolvedValue({
        success: true,
        data: makeRecon({ status: "COMPLETED", periodEnd: "2026-03-15", monthlyListId: null }),
      });

      fireEvent.click(screen.getByTestId("step-next-btn"));
      expect(await screen.findByTestId("reconciliation-split-pane")).toBeInTheDocument();
      fireEvent.click(screen.getByTestId("complete-reconciliation-btn"));

      const notLocked = await screen.findByTestId("monthly-list-not-locked");
      expect(notLocked).toHaveTextContent(
        `No monthly list was locked: ${formatLocalDate("2026-03-15")} is not the last day of a month.`
      );
      expect(screen.queryByTestId("view-locked-list")).not.toBeInTheDocument();
    });

    it("shows a locked list's totals, creditors by kind label, matters and the entries made after the lock", async () => {
      mockFetchMonthlyList.mockResolvedValue(makeMonthlyList());

      render(
        await MonthlyListPage({ params: Promise.resolve({ slug: "acme", listId: "list-1" }) })
      );

      expect(mockFetchMonthlyList).toHaveBeenCalledWith("list-1");
      expect(
        screen.getByText(`Trust creditors list — ${formatLocalDate("2026-03-31")}`)
      ).toBeInTheDocument();
      const creditors = screen.getByTestId("monthly-list-creditors");
      expect(within(creditors).getByText("Ndlovu Family Trust")).toBeInTheDocument();
      expect(within(creditors).getByText("Invested (section 86(4))")).toBeInTheDocument();
      expect(within(creditors).getByText("Legal Practitioners' Fidelity Fund")).toBeInTheDocument();
      expect(within(creditors).getByText("Estate late M Ndlovu")).toBeInTheDocument();
      expect(within(creditors).getByText("Not linked to a matter")).toBeInTheDocument();
      expect(
        within(creditors).getByText(
          `ACB CREDIT UNKNOWN · received ${formatLocalDate("2026-03-22")}`
        )
      ).toBeInTheDocument();
      // No raw kind ever reaches the screen
      expect(creditors).not.toHaveTextContent("CLIENT_INVESTMENT");
      expect(creditors).not.toHaveTextContent("UNIDENTIFIED");
      expect(creditors).toHaveTextContent(zar(145000));

      const afterLock = screen.getByTestId("monthly-list-after-lock");
      // The card title, and the table's (sr-only) caption naming it (667B)
      expect(afterLock.querySelector('[data-slot="card-title"]')?.textContent).toBe(
        "Entered after this list was locked"
      );
      expect(
        within(afterLock).getByRole("table", { name: "Entered after this list was locked" })
      ).toBeInTheDocument();
      const entry = within(afterLock).getByTestId("after-lock-entry-tx-late");
      expect(entry).toHaveTextContent("Deposit");
      expect(entry).toHaveTextContent("DEP-LATE");
      expect(entry).toHaveTextContent(zar(250));
      expect(afterLock).toHaveTextContent(zar(145250));
    });

    it("prints a client's balance brought forward at take-on under its line, and nothing for other lines (657A)", async () => {
      const list = makeMonthlyList();
      mockFetchMonthlyList.mockResolvedValue({
        ...list,
        lines: list.lines.map((line) =>
          line.kind === "CLIENT" ? { ...line, broughtForward: 25000 } : line
        ),
      });

      render(
        await MonthlyListPage({ params: Promise.resolve({ slug: "acme", listId: "list-1" }) })
      );

      const rows = screen.getAllByTestId("monthly-list-brought-forward");
      expect(rows).toHaveLength(1);
      expect(rows[0]).toHaveTextContent("B/f at take-on");
      expect(rows[0]).toHaveTextContent(zar(25000));
    });

    it("prints no brought-forward row for a list frozen before take-on figures existed (657A)", async () => {
      mockFetchMonthlyList.mockResolvedValue(makeMonthlyList());

      render(
        await MonthlyListPage({ params: Promise.resolve({ slug: "acme", listId: "list-1" }) })
      );

      expect(screen.queryByTestId("monthly-list-brought-forward")).not.toBeInTheDocument();
    });

    it("sends an expired session (401) to the re-login flow instead of the load-error card", async () => {
      const expired = new ApiError(401, "Unauthorized");
      mockFetchMonthlyList.mockRejectedValue(expired);
      mockRethrowOnExpiredSession.mockImplementationOnce(async () => {
        throw new Error("NEXT_REDIRECT");
      });

      await expect(
        MonthlyListPage({ params: Promise.resolve({ slug: "acme", listId: "list-1" }) })
      ).rejects.toThrow("NEXT_REDIRECT");
      expect(mockRethrowOnExpiredSession).toHaveBeenCalledWith(expired);
    });

    it("shows the not-found page for an unknown list, and the load-error card for other failures", async () => {
      mockFetchMonthlyList.mockRejectedValueOnce(new ApiError(404, "Not found"));
      await expect(
        MonthlyListPage({ params: Promise.resolve({ slug: "acme", listId: "missing" }) })
      ).rejects.toThrow("NEXT_NOT_FOUND");

      mockFetchMonthlyList.mockRejectedValueOnce(new ApiError(500, "Server error"));
      render(
        await MonthlyListPage({ params: Promise.resolve({ slug: "acme", listId: "list-1" }) })
      );
      expect(screen.getByTestId("monthly-list-error")).toHaveTextContent(
        "Failed to load the monthly list. Please try again."
      );
    });

    it("says nothing was entered after the lock when there are no such entries", async () => {
      mockFetchMonthlyList.mockResolvedValue(
        makeMonthlyList({
          adjustmentsSinceLock: {
            entries: [],
            cashbook: 0,
            clientLedgers: 0,
            investmentCreditors: 0,
            fundLedger: 0,
            unidentifiedDeposits: 0,
            interAccount: 0,
            liveCreditorTotal: 145000,
            changeInCreditorTotal: 0,
          },
        })
      );

      render(
        await MonthlyListPage({ params: Promise.resolve({ slug: "acme", listId: "list-1" }) })
      );

      expect(
        within(screen.getByTestId("monthly-list-after-lock")).getByText(
          "Nothing has been entered after this list was locked."
        )
      ).toBeInTheDocument();
    });
  });

  // Test 10: while the review step is being prepared (transactions, create,
  // calculate), Back and Review Matches are disabled, so a double-click cannot
  // create a second draft and a late completion cannot land after Back.
  it("disables Back and Review Matches while the review step is being prepared", async () => {
    await driveToReviewWithAllLinesAutoMatched();
    let finishCalculate: (v: unknown) => void = () => {};
    mockCalculateReconciliation.mockReturnValue(
      new Promise((resolve) => (finishCalculate = resolve))
    );

    fireEvent.click(screen.getByTestId("step-next-btn"));
    await waitFor(() =>
      expect(mockCalculateReconciliation).toHaveBeenCalledWith(
        "recon-1",
        "stmt-1",
        expect.any(String)
      )
    );
    expect(screen.getByTestId("auto-match-back-btn")).toBeDisabled();
    expect(screen.getByTestId("step-next-btn")).toBeDisabled();
    fireEvent.click(screen.getByTestId("step-next-btn"));
    expect(mockCreateReconciliation).toHaveBeenCalledTimes(1);

    await act(async () => {
      finishCalculate({
        success: true,
        data: makeRecon({ status: "DRAFT", isBalanced: true, completedAt: null }),
      });
    });
    expect(await screen.findByTestId("reconciliation-split-pane")).toBeInTheDocument();
  });

  // Test 11: `max` on the date input does not stop a typed future date, so Next
  // refuses a period end after today (South Africa time) and stays on step 1.
  describe("period end in the future", () => {
    beforeEach(() => {
      // 22:30 UTC on 17 Nov is 00:30 on 18 Nov in South Africa (UTC+2): today is 2026-11-18.
      vi.useFakeTimers({ toFake: ["Date"] });
      vi.setSystemTime(new Date("2026-11-17T22:30:00Z"));
    });

    afterEach(() => {
      vi.useRealTimers();
    });

    async function renderStepOne() {
      await renderWizard();
      expect(screen.getByTestId("trust-account-chip")).toHaveTextContent("Main Trust");
    }

    it("keeps step 1 with an error when the period end is after today", async () => {
      await renderStepOne();
      fireEvent.change(screen.getByTestId("period-end-input"), {
        target: { value: "2026-11-19" },
      });
      fireEvent.click(screen.getByTestId("step-next-btn"));

      expect(screen.getByTestId("step-select")).toBeInTheDocument();
      expect(screen.queryByTestId("file-input")).not.toBeInTheDocument();
      expect(screen.getByText("The period end cannot be in the future")).toBeInTheDocument();
    });

    it("advances to the upload step when the period end is today", async () => {
      await renderStepOne();
      fireEvent.change(screen.getByTestId("period-end-input"), {
        target: { value: "2026-11-18" },
      });
      fireEvent.click(screen.getByTestId("step-next-btn"));

      expect(await screen.findByTestId("file-input")).toBeInTheDocument();
      expect(screen.queryByText("The period end cannot be in the future")).not.toBeInTheDocument();
    });
  });

  // ── 647A: Record from statement ───────────────────────────────────

  describe("record from statement (647A)", () => {
    const FUND_INTEREST = "Interest received for the Legal Practitioners' Fidelity Fund";
    const CHARGE_REFUND = "Bank charge refunded from the business account";
    const FUND_SWEEP = "Interest paid to the Legal Practitioners' Fidelity Fund";
    const INVESTMENT_INTEREST = "Section 86(4) investment interest";
    const GROSS = "Gross — the Fund's 5% leaves in a separate debit";
    const NET = "Net of the Fund's 5%";

    function makeInvestment(overrides: Partial<TrustInvestment> = {}): TrustInvestment {
      return {
        id: "inv-1",
        trustAccountId: "acc-1",
        investmentAccountId: "acc-s864",
        investmentAccountName: "Section 86(4) Investment Account",
        clientId: "cust-1",
        clientName: "Sipho Dlamini",
        matterId: "matter-1",
        institution: "Investec",
        accountNumberLast4: "0864",
        principal: 30000,
        interestRate: 0.065,
        depositDate: "2026-09-01",
        maturityDate: null,
        grossInterest: 0,
        fundShare: 0,
        netInterest: 0,
        balance: 30000,
        status: "ACTIVE",
        awaitingApproval: false,
        withdrawalDate: null,
        withdrawalAmount: null,
        depositTransactionId: "txn-dep",
        withdrawalTransactionId: null,
        notes: null,
        investmentBasis: "CLIENT_INSTRUCTION",
        createdAt: "2026-09-01T09:00:00Z",
        updatedAt: "2026-09-01T09:00:00Z",
        ...overrides,
      };
    }

    const classificationChoices = () =>
      within(screen.getByTestId("classification-radio"))
        .getAllByRole("radio")
        .map((r) => r.getAttribute("value"));

    function renderPane(
      lines: BankStatementLineResponse[],
      handlers: Partial<
        Pick<React.ComponentProps<typeof ReconciliationSplitPane>, "onRecord" | "onUnmatch">
      > = {},
      account: { accountSection?: TrustAccountSection; investments?: TrustInvestment[] } = {}
    ) {
      render(
        <ReconciliationSplitPane
          account={MAIN_TRUST}
          {...account}
          lines={lines}
          unmatchedTransactions={[]}
          reconciliation={null}
          currency="ZAR"
          onMatch={vi.fn()}
          onExclude={vi.fn()}
          onUnmatch={handlers.onUnmatch ?? vi.fn()}
          onRecord={handlers.onRecord ?? vi.fn().mockResolvedValue({ success: true })}
          onComplete={vi.fn()}
          isCompleting={false}
        />
      );
    }

    async function openRecordDialog(lineId: string) {
      fireEvent.click(screen.getByTestId(`bank-line-${lineId}`));
      fireEvent.click(screen.getByTestId(`record-btn-${lineId}`));
      return screen.findByTestId("record-from-statement-dialog");
    }

    it("pins the six classification labels to the registry's firm labels", () => {
      expect(STATEMENT_LINE_CLASSIFICATIONS.map((c) => [c.value, c.lineSign, c.label])).toEqual([
        ["FUND_INTEREST", 1, FUND_INTEREST],
        ["CHARGE_REFUND", 1, CHARGE_REFUND],
        ["UNIDENTIFIED_DEPOSIT", 1, "Unidentified deposit"],
        ["INVESTMENT_INTEREST", 1, INVESTMENT_INTEREST],
        ["FUND_SWEEP", -1, FUND_SWEEP],
        ["BANK_CHARGE", -1, "Bank charge"],
      ]);
    });

    // 648B (OQ-10 iii): the choices follow the line's sign AND the account's section
    it("on a section 86(4) account offers a credit investment interest and a charge refund, never Fund interest", async () => {
      renderPane(
        [makeBankLine({ id: "line-cr", amount: 400 })],
        {},
        {
          accountSection: "S86_4",
          investments: [makeInvestment()],
        }
      );
      await openRecordDialog("line-cr");

      expect(classificationChoices()).toEqual(["CHARGE_REFUND", "INVESTMENT_INTEREST"]);
      expect(screen.getByRole("radio", { name: INVESTMENT_INTEREST })).toBeInTheDocument();
      expect(screen.queryByRole("radio", { name: FUND_INTEREST })).not.toBeInTheDocument();
      expect(screen.queryByRole("radio", { name: "Unidentified deposit" })).not.toBeInTheDocument();
    });

    // FU-95-7 review (CodeRabbit Major): the investment is named by its masked label, so two
    // placements of one client at one institution with the same last four must still read apart
    it("names every investment option apart: placement date and amount, then a numbered suffix", async () => {
      const user = userEvent.setup({ pointerEventsCheck: 0 });
      const same = {
        clientName: "Sipho Dlamini",
        institution: "Investec",
        accountNumberLast4: "0864",
      };
      renderPane(
        [makeBankLine({ id: "line-cr", amount: 400 })],
        {},
        {
          accountSection: "S86_4",
          investments: [
            makeInvestment({ id: "inv-1", ...same, depositDate: "2026-09-01", principal: 30000 }),
            makeInvestment({ id: "inv-2", ...same, depositDate: "2026-10-01", principal: 50000 }),
            makeInvestment({ id: "inv-4", ...same, depositDate: "2026-11-01", principal: 10000 }),
            makeInvestment({ id: "inv-3", ...same, depositDate: "2026-11-01", principal: 10000 }),
          ],
        }
      );
      const dialog = await openRecordDialog("line-cr");
      await user.click(screen.getByRole("radio", { name: INVESTMENT_INTEREST }));
      const options = within(within(dialog).getByLabelText("Investment"))
        .getAllByRole("option")
        .filter((o) => o.getAttribute("value"));
      const texts = options.map((o) => o.textContent);

      expect(new Set(texts).size).toBe(4);
      const byId = Object.fromEntries(options.map((o) => [o.getAttribute("value"), o.textContent]));
      expect(byId["inv-1"]).toBe(
        `Sipho Dlamini — Investec · ••••0864 · placed ${formatLocalDate("2026-09-01")} · ${formatCurrency(30000, "ZAR")}`
      );
      // Two placements alike in every shown detail: numbered by id, so each keeps its number
      const twin = `Sipho Dlamini — Investec · ••••0864 · placed ${formatLocalDate("2026-11-01")} · ${formatCurrency(10000, "ZAR")}`;
      expect(byId["inv-3"]).toBe(`${twin} (1 of 2)`);
      expect(byId["inv-4"]).toBe(`${twin} (2 of 2)`);
    });

    it("on a section 86(3) account offers a credit Fund interest and a charge refund, no unidentified deposit", async () => {
      renderPane([makeBankLine({ id: "line-cr", amount: 400 })], {}, { accountSection: "S86_3" });
      await openRecordDialog("line-cr");

      expect(classificationChoices()).toEqual(["FUND_INTEREST", "CHARGE_REFUND"]);
      cleanup();

      // A debit line offers the Fund payment and a bank charge on every section
      renderPane([makeBankLine({ id: "line-dr", amount: -20 })], {}, { accountSection: "S86_4" });
      await openRecordDialog("line-dr");
      expect(classificationChoices()).toEqual(["FUND_SWEEP", "BANK_CHARGE"]);
    });

    it("records a gross interest line against the investment: the line is the gross, Fund R20,00 / client R380,00", async () => {
      const user = userEvent.setup({ pointerEventsCheck: 0 });
      const onRecord = vi.fn().mockResolvedValue({ success: true });
      renderPane(
        [makeBankLine({ id: "line-cr", amount: 400 })],
        { onRecord },
        {
          accountSection: "S86_4",
          investments: [makeInvestment()],
        }
      );
      const dialog = await openRecordDialog("line-cr");

      await user.click(screen.getByRole("radio", { name: INVESTMENT_INTEREST }));
      const investment = within(dialog).getByLabelText("Investment");
      expect(within(investment).getByRole("option", { name: /Sipho Dlamini/ })).toBeInTheDocument();
      await user.selectOptions(investment, "inv-1");
      await user.click(screen.getByRole("radio", { name: GROSS }));

      const gross = within(dialog).getByLabelText("Gross interest") as HTMLInputElement;
      expect(gross.value).toBe("400");
      expect(gross.readOnly).toBe(true);
      expect(within(dialog).getByTestId("interest-fund-share").textContent).toMatch(/20,00/);
      expect(within(dialog).getByTestId("interest-client-share").textContent).toMatch(/380,00/);
      expect(within(dialog).queryByText(/\bGROSS\b|\bNET\b|INVESTMENT_INTEREST/)).toBeNull();

      await user.click(screen.getByTestId("record-submit"));
      await waitFor(() => expect(onRecord).toHaveBeenCalledTimes(1));
      expect(onRecord).toHaveBeenCalledWith(
        "line-cr",
        expect.objectContaining({
          classification: "INVESTMENT_INTEREST",
          investmentId: "inv-1",
          presentation: "GROSS",
        })
      );
    });

    it("records a net interest line with the gross the bank advised: gross R100,00 → R5,00 / R95,00", async () => {
      const user = userEvent.setup({ pointerEventsCheck: 0 });
      const onRecord = vi.fn().mockResolvedValue({ success: true });
      renderPane(
        [makeBankLine({ id: "line-cr", amount: 95 })],
        { onRecord },
        {
          accountSection: "S86_4",
          investments: [makeInvestment()],
        }
      );
      const dialog = await openRecordDialog("line-cr");

      await user.click(screen.getByRole("radio", { name: INVESTMENT_INTEREST }));
      await user.selectOptions(within(dialog).getByLabelText("Investment"), "inv-1");
      await user.click(screen.getByRole("radio", { name: NET }));
      const gross = within(dialog).getByLabelText("Gross interest") as HTMLInputElement;
      expect(gross.readOnly).toBe(false);
      await user.type(gross, "100");
      expect(within(dialog).getByTestId("interest-fund-share").textContent).toMatch(/5,00/);
      expect(within(dialog).getByTestId("interest-client-share").textContent).toMatch(/95,00/);

      await user.click(screen.getByTestId("record-submit"));
      await waitFor(() => expect(onRecord).toHaveBeenCalledTimes(1));
      expect(onRecord).toHaveBeenCalledWith(
        "line-cr",
        expect.objectContaining({
          classification: "INVESTMENT_INTEREST",
          investmentId: "inv-1",
          presentation: "NET",
          grossAmount: 100,
        })
      );
    });

    it("asks section 86(4) interest for the investment and the presentation before recording", async () => {
      const user = userEvent.setup({ pointerEventsCheck: 0 });
      const onRecord = vi.fn().mockResolvedValue({ success: true });
      renderPane(
        [makeBankLine({ id: "line-cr", amount: 95 })],
        { onRecord },
        {
          accountSection: "S86_4",
          investments: [makeInvestment()],
        }
      );
      await openRecordDialog("line-cr");

      await user.click(screen.getByRole("radio", { name: INVESTMENT_INTEREST }));
      await user.click(screen.getByTestId("record-submit"));

      expect(await screen.findByText("Choose the investment")).toBeInTheDocument();
      expect(
        screen.getByText("Say whether the bank credited the gross or the net")
      ).toBeInTheDocument();
      expect(onRecord).not.toHaveBeenCalled();
    });

    it("pre-selects a section 86(4) interest suggestion on a section 86(4) account (647C, 648B)", async () => {
      renderPane(
        [
          makeBankLine({
            id: "line-cr",
            amount: 400,
            suggestedClassification: "INVESTMENT_INTEREST",
          }),
        ],
        {},
        { accountSection: "S86_4", investments: [makeInvestment()] }
      );
      await openRecordDialog("line-cr");

      expect(screen.getByRole("radio", { name: INVESTMENT_INTEREST })).toBeChecked();
      expect(screen.getByTestId("classification-suggested-note")).toBeInTheDocument();
    });

    it("offers a credit line interest received, a charge refund and an unidentified deposit", async () => {
      renderPane([makeBankLine({ id: "line-cr", amount: 1234.56 })]);

      await openRecordDialog("line-cr");

      const radios = screen.getAllByRole("radio");
      expect(radios).toHaveLength(3);
      expect(screen.getByRole("radio", { name: FUND_INTEREST })).toBeInTheDocument();
      expect(screen.getByRole("radio", { name: CHARGE_REFUND })).toBeInTheDocument();
      expect(screen.getByRole("radio", { name: "Unidentified deposit" })).toBeInTheDocument();
      expect(screen.queryByRole("radio", { name: "Bank charge" })).not.toBeInTheDocument();
    });

    it("records a credit as an unidentified deposit, with no charge fields (647B)", async () => {
      const user = userEvent.setup({ pointerEventsCheck: 0 });
      const onRecord = vi.fn().mockResolvedValue({ success: true });
      renderPane([makeBankLine({ id: "line-cr", amount: 300 })], { onRecord });
      await openRecordDialog("line-cr");

      await user.click(screen.getByRole("radio", { name: "Unidentified deposit" }));
      expect(screen.getByTestId("classification-unidentified-note")).toHaveTextContent(
        "Held on the unidentified deposits ledger until you identify the owner."
      );
      expect(screen.queryByTestId("charge-recoverable-radio")).not.toBeInTheDocument();
      expect(screen.queryByTestId("charge-vat-input")).not.toBeInTheDocument();
      await user.type(screen.getByTestId("record-notes-input"), "Ask the bank");
      await user.click(screen.getByTestId("record-submit"));

      await waitFor(() => expect(onRecord).toHaveBeenCalledTimes(1));
      expect(onRecord).toHaveBeenCalledWith(
        "line-cr",
        expect.objectContaining({ classification: "UNIDENTIFIED_DEPOSIT", notes: "Ask the bank" })
      );
      await waitFor(() =>
        expect(screen.queryByTestId("record-from-statement-dialog")).not.toBeInTheDocument()
      );
    });

    it("does not offer an unidentified deposit on a debit line", async () => {
      renderPane([makeBankLine({ id: "line-dr", amount: -300 })]);
      await openRecordDialog("line-dr");
      expect(screen.queryByRole("radio", { name: "Unidentified deposit" })).not.toBeInTheDocument();
    });

    it("offers a debit line only the Fund payment and a bank charge", async () => {
      renderPane([makeBankLine({ id: "line-dr", amount: -57.5 })]);

      await openRecordDialog("line-dr");

      expect(screen.getAllByRole("radio")).toHaveLength(2);
      expect(screen.getByRole("radio", { name: FUND_SWEEP })).toBeInTheDocument();
      expect(screen.getByRole("radio", { name: "Bank charge" })).toBeInTheDocument();
      expect(screen.queryByRole("radio", { name: FUND_INTEREST })).not.toBeInTheDocument();
    });

    it("keeps the dialog open and the line selected when a radio inside it is clicked", async () => {
      renderPane([makeBankLine({ id: "line-dr", amount: -57.5 })]);
      await openRecordDialog("line-dr");

      fireEvent.click(screen.getByRole("radio", { name: "Bank charge" }));

      expect(screen.getByTestId("record-from-statement-dialog")).toBeInTheDocument();
      expect(screen.getByTestId("bank-line-line-dr").className).toContain("ring-2");
      expect(await screen.findByTestId("charge-vat-input")).toBeInTheDocument();
    });

    it("pre-selects the parser's suggestion and shows its fields, without recording (647C)", async () => {
      const onRecord = vi.fn().mockResolvedValue({ success: true });
      renderPane(
        [makeBankLine({ id: "line-dr", amount: -57.5, suggestedClassification: "BANK_CHARGE" })],
        { onRecord }
      );
      await openRecordDialog("line-dr");

      expect(screen.getByRole("radio", { name: "Bank charge" })).toBeChecked();
      expect(screen.getByRole("radio", { name: FUND_SWEEP })).not.toBeChecked();
      expect(await screen.findByTestId("charge-vat-input")).toBeInTheDocument();
      expect(screen.getByTestId("classification-suggested-note")).toBeInTheDocument();
      expect(onRecord).not.toHaveBeenCalled();

      // The firm may choose otherwise: the note goes with the suggestion
      fireEvent.click(screen.getByRole("radio", { name: FUND_SWEEP }));
      expect(screen.getByRole("radio", { name: FUND_SWEEP })).toBeChecked();
      expect(screen.queryByTestId("classification-suggested-note")).not.toBeInTheDocument();
      expect(onRecord).not.toHaveBeenCalled();
    });

    it("pre-selects nothing without a suggestion, or for one the line's sign does not allow (647C)", async () => {
      const noneChecked = () =>
        screen.getAllByRole("radio").every((r) => r.getAttribute("aria-checked") !== "true");

      renderPane([
        makeBankLine({ id: "line-dr", amount: -57.5, suggestedClassification: "FUND_INTEREST" }),
      ]);
      await openRecordDialog("line-dr");
      expect(noneChecked()).toBe(true);
      expect(screen.queryByTestId("classification-suggested-note")).not.toBeInTheDocument();
      cleanup();

      renderPane([
        makeBankLine({
          id: "line-cr",
          amount: 400,
          suggestedClassification: "INVESTMENT_INTEREST",
        }),
      ]);
      await openRecordDialog("line-cr");
      expect(noneChecked()).toBe(true);
      cleanup();

      renderPane([makeBankLine({ id: "line-cr", amount: 1234.56, suggestedClassification: null })]);
      await openRecordDialog("line-cr");
      expect(noneChecked()).toBe(true);
    });

    it("asks a bank charge for recoverable and VAT, and refuses VAT at or above the charge", async () => {
      const user = userEvent.setup({ pointerEventsCheck: 0 });
      const onRecord = vi.fn().mockResolvedValue({ success: true });
      renderPane([makeBankLine({ id: "line-dr", amount: -57.5 })], { onRecord });
      await openRecordDialog("line-dr");

      await user.click(screen.getByRole("radio", { name: "Bank charge" }));
      expect(screen.getByTestId("charge-recoverable-radio")).toBeInTheDocument();
      await user.click(screen.getByTestId("record-submit"));

      expect(await screen.findByText("Say whether the charge is recoverable")).toBeInTheDocument();
      expect(screen.getByText("Enter the VAT amount (0 if none)")).toBeInTheDocument();

      await user.click(screen.getByRole("radio", { name: "Recoverable" }));
      await user.type(screen.getByTestId("charge-vat-input"), "57.50");
      await user.click(screen.getByTestId("record-submit"));

      expect(await screen.findByText("VAT must be less than the charge")).toBeInTheDocument();
      expect(onRecord).not.toHaveBeenCalled();
    });

    it("refuses a VAT amount with more than two decimals", async () => {
      const schema = recordFromStatementSchemaFor(7.5);
      const charge = { classification: "BANK_CHARGE" as const, chargeRecoverable: true };
      const tooPrecise = schema.safeParse({ ...charge, chargeVatAmount: 7.499 });
      expect(tooPrecise.success).toBe(false);
      expect(tooPrecise.error?.issues.map((i) => i.message)).toContain(
        "VAT has at most two decimal places"
      );
      expect(schema.safeParse({ ...charge, chargeVatAmount: 0.29 }).success).toBe(true);
      expect(schema.safeParse({ ...charge, chargeVatAmount: 7.49 }).success).toBe(true);

      const user = userEvent.setup({ pointerEventsCheck: 0 });
      const onRecord = vi.fn().mockResolvedValue({ success: true });
      renderPane([makeBankLine({ id: "line-dr", amount: -7.5 })], { onRecord });
      await openRecordDialog("line-dr");
      await user.click(screen.getByRole("radio", { name: "Bank charge" }));
      await user.click(screen.getByRole("radio", { name: "Recoverable" }));
      await user.type(screen.getByTestId("charge-vat-input"), "7.499");
      await user.click(screen.getByTestId("record-submit"));

      expect(await screen.findByText("VAT has at most two decimal places")).toBeInTheDocument();
      expect(onRecord).not.toHaveBeenCalled();
    });

    it("submits a valid bank charge and closes the dialog", async () => {
      const user = userEvent.setup({ pointerEventsCheck: 0 });
      const onRecord = vi.fn().mockResolvedValue({ success: true });
      renderPane([makeBankLine({ id: "line-dr", amount: -57.5 })], { onRecord });
      await openRecordDialog("line-dr");

      await user.click(screen.getByRole("radio", { name: "Bank charge" }));
      await user.click(screen.getByRole("radio", { name: "Not recoverable" }));
      await user.type(screen.getByTestId("charge-vat-input"), "7.5");
      await user.click(screen.getByTestId("record-submit"));

      await waitFor(() => expect(onRecord).toHaveBeenCalledTimes(1));
      expect(onRecord).toHaveBeenCalledWith(
        "line-dr",
        expect.objectContaining({
          classification: "BANK_CHARGE",
          chargeRecoverable: false,
          chargeVatAmount: 7.5,
        })
      );
      await waitFor(() =>
        expect(screen.queryByTestId("record-from-statement-dialog")).not.toBeInTheDocument()
      );
    });

    it("shows a server refusal inside the dialog and keeps it open", async () => {
      const user = userEvent.setup({ pointerEventsCheck: 0 });
      const onRecord = vi.fn().mockResolvedValue({
        success: false,
        error: "This statement line is already matched, recorded or excluded",
      });
      renderPane([makeBankLine({ id: "line-cr", amount: 25 })], { onRecord });
      await openRecordDialog("line-cr");

      await user.click(screen.getByRole("radio", { name: FUND_INTEREST }));
      await user.click(screen.getByTestId("record-submit"));

      expect(await screen.findByRole("alert")).toHaveTextContent(
        "This statement line is already matched, recorded or excluded"
      );
      expect(screen.getByTestId("record-from-statement-dialog")).toBeInTheDocument();
    });

    it("stays open on Escape while a record is in flight and shows its later refusal", async () => {
      const user = userEvent.setup({ pointerEventsCheck: 0 });
      let resolveRecord: (value: { success: boolean; error?: string }) => void = () => {};
      const onRecord = vi.fn(
        () =>
          new Promise<{ success: boolean; error?: string }>((resolve) => {
            resolveRecord = resolve;
          })
      );
      renderPane([makeBankLine({ id: "line-cr", amount: 25 })], { onRecord });
      await openRecordDialog("line-cr");

      await user.click(screen.getByRole("radio", { name: FUND_INTEREST }));
      await user.click(screen.getByTestId("record-submit"));
      await waitFor(() => expect(onRecord).toHaveBeenCalledTimes(1));

      await user.keyboard("{Escape}");
      expect(screen.getByTestId("record-from-statement-dialog")).toBeInTheDocument();

      await act(async () => {
        resolveRecord({ success: false, error: "Trust account is closed" });
      });
      expect(await screen.findByRole("alert")).toHaveTextContent("Trust account is closed");
      expect(screen.getByTestId("record-from-statement-dialog")).toBeInTheDocument();
    });

    it("labels the recoverable question for the Fidelity Fund's list", async () => {
      const user = userEvent.setup({ pointerEventsCheck: 0 });
      renderPane([makeBankLine({ id: "line-dr", amount: -57.5 })]);
      await openRecordDialog("line-dr");

      await user.click(screen.getByRole("radio", { name: "Bank charge" }));

      expect(screen.getByText("Recoverable from the Fidelity Fund?")).toBeInTheDocument();
      expect(
        screen.getByText(
          "Is this charge on the Legal Practitioners' Fidelity Fund's list of recoverable bank charges?"
        )
      ).toBeInTheDocument();
      expect(screen.queryByText(/from the bank\?/)).not.toBeInTheDocument();
    });

    it("shows a recorded line's classification label and counts it as resolved", () => {
      renderPane([
        makeBankLine({
          id: "line-rec",
          amount: -57.5,
          matchStatus: "RECORDED",
          classification: "BANK_CHARGE",
          classificationLabel: "Bank charge",
          trustTransactionId: "tx-9",
          createdTransactionIds: ["tx-9"],
        }),
      ]);

      expect(screen.getByTestId("recorded-badge-line-rec")).toHaveTextContent(
        "Recorded: Bank charge"
      );
      expect(screen.getByTestId("bank-line-line-rec").className).toContain("bg-teal-50");
      expect(screen.getByText("1 / 1 lines resolved")).toBeInTheDocument();
      expect(screen.queryByText("BANK_CHARGE")).not.toBeInTheDocument();
    });

    it("asks before unmatching a recorded line, saying its entry will be reversed", async () => {
      const user = userEvent.setup({ pointerEventsCheck: 0 });
      const onUnmatch = vi.fn().mockResolvedValue(undefined);
      renderPane(
        [
          makeBankLine({
            id: "line-rec",
            amount: -300,
            transactionDate: "2026-03-01",
            matchStatus: "RECORDED",
            classification: "FUND_SWEEP",
            classificationLabel: FUND_SWEEP,
            trustTransactionId: "tx-9",
            createdTransactionIds: ["tx-9"],
          }),
        ],
        { onUnmatch }
      );

      await user.click(screen.getByTestId("unmatch-btn-line-rec"));
      const dialog = await screen.findByTestId("unmatch-recorded-dialog");
      expect(dialog).toHaveTextContent("reverses the entry it created");
      expect(dialog).toHaveTextContent(formatLocalDate("2026-03-01"));
      expect(dialog).toHaveTextContent(FUND_SWEEP);

      await user.click(screen.getByRole("button", { name: "Keep" }));
      await waitFor(() =>
        expect(screen.queryByTestId("unmatch-recorded-dialog")).not.toBeInTheDocument()
      );
      expect(onUnmatch).not.toHaveBeenCalled();

      await user.click(screen.getByTestId("unmatch-btn-line-rec"));
      await user.click(await screen.findByTestId("unmatch-recorded-confirm"));
      await waitFor(() => expect(onUnmatch).toHaveBeenCalledTimes(1));
      expect(onUnmatch).toHaveBeenCalledWith("line-rec");
    });

    it("unmatches a matched line at once, without a confirmation", () => {
      const onUnmatch = vi.fn().mockResolvedValue(undefined);
      renderPane(
        [
          makeBankLine({
            id: "line-m",
            matchStatus: "MANUALLY_MATCHED",
            trustTransactionId: "tx-1",
          }),
        ],
        { onUnmatch }
      );

      fireEvent.click(screen.getByTestId("unmatch-btn-line-m"));

      expect(onUnmatch).toHaveBeenCalledWith("line-m");
      expect(screen.queryByTestId("unmatch-recorded-dialog")).not.toBeInTheDocument();
    });

    it("reports a failed recalculation after a line is recorded", async () => {
      const user = userEvent.setup({ pointerEventsCheck: 0 });
      const line = makeBankLine({ id: "line-1", amount: 1234.56, reference: "INT-OCT" });
      const statement = {
        id: "stmt-1",
        trustAccountId: "acc-1",
        periodStart: "2026-03-01",
        periodEnd: "2026-03-31",
        openingBalance: 0,
        closingBalance: 1234.56,
        fileName: "march-2026.csv",
        format: "CSV",
        lineCount: 1,
        matchedCount: 0,
        status: "IMPORTED",
        importedBy: "member-1",
        createdAt: "2026-04-01T00:00:00Z",
        updatedAt: "2026-04-01T00:00:00Z",
        lines: [line],
      };
      mockUploadBankStatement.mockResolvedValue({ success: true, data: statement });
      mockAutoMatch.mockResolvedValue({
        success: true,
        data: { totalLines: 1, autoMatched: 0, alreadyMatched: 0, unmatched: 1 },
      });
      mockFetchBankStatement.mockResolvedValue(statement);
      mockCreateReconciliation.mockResolvedValue({
        success: true,
        data: makeRecon({ status: "DRAFT", isBalanced: false, completedAt: null }),
      });
      mockCalculateReconciliation
        .mockResolvedValueOnce({
          success: true,
          data: makeRecon({ status: "DRAFT", isBalanced: false, completedAt: null }),
        })
        .mockResolvedValueOnce({ success: false, error: "boom" });
      mockRecordFromStatement.mockResolvedValue({
        success: true,
        data: {
          line: {
            ...line,
            matchStatus: "RECORDED",
            classification: "FUND_INTEREST",
            classificationLabel: FUND_INTEREST,
            trustTransactionId: "tx-new",
            createdTransactionIds: ["tx-new"],
          },
          transactions: [],
          unidentifiedDepositId: null,
          investmentInterestId: null,
        },
      });

      await renderWizard();
      expect(screen.getByTestId("trust-account-chip")).toHaveTextContent("Main Trust");
      fireEvent.change(screen.getByTestId("period-end-input"), {
        target: { value: "2026-03-31" },
      });
      fireEvent.click(screen.getByTestId("step-next-btn"));
      fireEvent.change(await screen.findByTestId("file-input"), {
        target: { files: [new File(["csv"], "march-2026.csv", { type: "text/csv" })] },
      });
      await waitFor(() => expect(screen.getByTestId("step-next-btn")).toBeEnabled());
      fireEvent.click(screen.getByTestId("step-next-btn"));
      fireEvent.click(await screen.findByTestId("auto-match-btn"));
      expect(await screen.findByText("Auto-matched 0 lines")).toBeInTheDocument();
      fireEvent.click(screen.getByTestId("step-next-btn"));
      expect(await screen.findByTestId("reconciliation-split-pane")).toBeInTheDocument();

      await openRecordDialog("line-1");
      await user.click(screen.getByRole("radio", { name: FUND_INTEREST }));
      await user.click(screen.getByTestId("record-submit"));

      expect(await screen.findByTestId("reconciliation-error")).toHaveTextContent(
        "The line was recorded but the balances could not be recalculated: boom"
      );
      expect(
        within(screen.getByTestId("balance-summary")).getByTestId("reconciliation-figures-stale")
      ).toBeInTheDocument();
      expect(mockRecordFromStatement).toHaveBeenCalledWith(
        "line-1",
        expect.objectContaining({ classification: "FUND_INTEREST" }),
        expect.any(String)
      );
      expect(screen.getByTestId("recorded-badge-line-1")).toHaveTextContent(
        `Recorded: ${FUND_INTEREST}`
      );
    });

    it("ignores a recalculation that lands after the wizard was reset", async () => {
      const user = userEvent.setup({ pointerEventsCheck: 0 });
      const line = makeBankLine({ id: "line-1", amount: 1234.56, reference: "INT-OCT" });
      const statement = {
        id: "stmt-1",
        trustAccountId: "acc-1",
        periodStart: "2026-03-01",
        periodEnd: "2026-03-31",
        openingBalance: 0,
        closingBalance: 1234.56,
        fileName: "march-2026.csv",
        format: "CSV",
        lineCount: 1,
        matchedCount: 0,
        status: "IMPORTED",
        importedBy: "member-1",
        createdAt: "2026-04-01T00:00:00Z",
        updatedAt: "2026-04-01T00:00:00Z",
        lines: [line],
      };
      mockUploadBankStatement.mockResolvedValue({ success: true, data: statement });
      mockAutoMatch.mockResolvedValue({
        success: true,
        data: { totalLines: 1, autoMatched: 0, alreadyMatched: 0, unmatched: 1 },
      });
      mockFetchBankStatement.mockResolvedValue(statement);
      mockCreateReconciliation.mockResolvedValue({
        success: true,
        data: makeRecon({ status: "DRAFT", isBalanced: false, completedAt: null }),
      });
      let resolveRecalc: (value: { success: boolean; error?: string }) => void = () => {};
      mockCalculateReconciliation
        .mockResolvedValueOnce({
          success: true,
          data: makeRecon({ status: "DRAFT", isBalanced: false, completedAt: null }),
        })
        .mockImplementationOnce(
          () =>
            new Promise((resolve) => {
              resolveRecalc = resolve;
            })
        );
      mockRecordFromStatement.mockResolvedValue({
        success: true,
        data: {
          line: {
            ...line,
            matchStatus: "RECORDED",
            classification: "FUND_INTEREST",
            classificationLabel: FUND_INTEREST,
            trustTransactionId: "tx-new",
            createdTransactionIds: ["tx-new"],
          },
          transactions: [],
          unidentifiedDepositId: null,
          investmentInterestId: null,
        },
      });

      await renderWizard();
      expect(screen.getByTestId("trust-account-chip")).toHaveTextContent("Main Trust");
      fireEvent.change(screen.getByTestId("period-end-input"), {
        target: { value: "2026-03-31" },
      });
      fireEvent.click(screen.getByTestId("step-next-btn"));
      fireEvent.change(await screen.findByTestId("file-input"), {
        target: { files: [new File(["csv"], "march-2026.csv", { type: "text/csv" })] },
      });
      await waitFor(() => expect(screen.getByTestId("step-next-btn")).toBeEnabled());
      fireEvent.click(screen.getByTestId("step-next-btn"));
      fireEvent.click(await screen.findByTestId("auto-match-btn"));
      expect(await screen.findByText("Auto-matched 0 lines")).toBeInTheDocument();
      fireEvent.click(screen.getByTestId("step-next-btn"));
      expect(await screen.findByTestId("reconciliation-split-pane")).toBeInTheDocument();

      await openRecordDialog("line-1");
      await user.click(screen.getByRole("radio", { name: FUND_INTEREST }));
      await user.click(screen.getByTestId("record-submit"));
      await waitFor(() => expect(mockCalculateReconciliation).toHaveBeenCalledTimes(2));

      // Back to step 1 while the recalculation is in flight, and change the period (a reset).
      fireEvent.click(screen.getByRole("button", { name: "Back", hidden: true }));
      fireEvent.click(await screen.findByTestId("auto-match-back-btn"));
      fireEvent.click(await screen.findByRole("button", { name: "Back" }));
      fireEvent.change(await screen.findByTestId("period-end-input"), {
        target: { value: "2026-02-28" },
      });

      await act(async () => {
        resolveRecalc({ success: false, error: "boom" });
      });

      expect(screen.getByTestId("step-select")).toBeInTheDocument();
      expect(screen.queryByTestId("reconciliation-error")).not.toBeInTheDocument();
    });
  });

  // 652A (E8 wizard defect 1): a match, exclude or unmatch is saved, then the recalculation is
  // refused (since 646C calculate re-checks the period rules). The change stands, so the wizard
  // says the balances were not recalculated and marks the summary's figures as out of date.
  describe("a failed recalculation after a saved change (652A)", () => {
    const REFUSAL =
      "This statement has lines dated after 31 March 2026. Choose a later period end, or import a statement that ends on or before it.";

    // Step 4 with line-1 unmatched (a R15 000 deposit, candidate tx-1) and line-2 auto-matched;
    // the first calculation succeeds, the next one (after the action under test) is refused.
    async function driveToReviewThenRefuseRecalculation() {
      const statement = {
        id: "stmt-1",
        trustAccountId: "acc-1",
        periodStart: "2026-03-01",
        periodEnd: "2026-03-31",
        openingBalance: 0,
        closingBalance: 12500,
        fileName: "march-2026.csv",
        format: "CSV",
        lineCount: 2,
        matchedCount: 1,
        status: "IMPORTED",
        importedBy: "member-1",
        createdAt: "2026-04-01T00:00:00Z",
        updatedAt: "2026-04-01T00:00:00Z",
        lines: [
          makeBankLine({ id: "line-1" }),
          makeBankLine({
            id: "line-2",
            lineNumber: 2,
            reference: "PAY/2026/002",
            amount: -2500,
            matchStatus: "AUTO_MATCHED",
            trustTransactionId: "tx-2",
          }),
        ],
      };
      const draft = makeRecon({
        status: "DRAFT",
        isBalanced: false,
        completedAt: null,
        completedBy: null,
        unresolvedLineCount: 1,
      });
      mockUploadBankStatement.mockResolvedValue({ success: true, data: statement });
      mockAutoMatch.mockResolvedValue({
        success: true,
        data: { totalLines: 2, autoMatched: 1, alreadyMatched: 0, unmatched: 1 },
      });
      mockFetchBankStatement.mockResolvedValue(statement);
      mockCreateReconciliation.mockResolvedValue({ success: true, data: draft });
      mockCalculateReconciliation
        .mockResolvedValueOnce({ success: true, data: draft })
        .mockResolvedValueOnce({ success: false, error: REFUSAL });
      vi.mocked(fetchTransactions).mockResolvedValueOnce({
        content: [makeTx({ id: "tx-1" })],
        totalElements: 1,
        totalPages: 1,
        pageSize: 1000,
        pageNumber: 0,
      });

      await renderWizard();
      expect(screen.getByTestId("trust-account-chip")).toHaveTextContent("Main Trust");
      fireEvent.change(screen.getByTestId("period-end-input"), {
        target: { value: "2026-03-31" },
      });
      fireEvent.click(screen.getByTestId("step-next-btn"));
      fireEvent.change(await screen.findByTestId("file-input"), {
        target: { files: [new File(["csv"], "march-2026.csv", { type: "text/csv" })] },
      });
      await waitFor(() => expect(screen.getByTestId("step-next-btn")).toBeEnabled());
      fireEvent.click(screen.getByTestId("step-next-btn"));
      fireEvent.click(await screen.findByTestId("auto-match-btn"));
      expect(await screen.findByText("Auto-matched 1 lines")).toBeInTheDocument();
      fireEvent.click(screen.getByTestId("step-next-btn"));
      expect(await screen.findByTestId("reconciliation-split-pane")).toBeInTheDocument();
      expect(screen.queryByTestId("reconciliation-error")).not.toBeInTheDocument();
      expect(screen.queryByTestId("reconciliation-figures-stale")).not.toBeInTheDocument();
    }

    function expectFiguresMarkedStale() {
      expect(
        within(screen.getByTestId("balance-summary")).getByTestId("reconciliation-figures-stale")
      ).toBeInTheDocument();
    }

    it("reports a refused recalculation after a match and marks the figures stale", async () => {
      mockManualMatch.mockResolvedValue({ success: true });
      await driveToReviewThenRefuseRecalculation();

      fireEvent.click(screen.getByTestId("bank-line-line-1"));
      fireEvent.click(await screen.findByTestId("match-btn-tx-1"));

      expect(await screen.findByTestId("reconciliation-error")).toHaveTextContent(
        `The match was saved but the balances could not be recalculated: ${REFUSAL}`
      );
      expect(mockManualMatch).toHaveBeenCalledWith("line-1", "tx-1", expect.any(String));
      expect(mockCalculateReconciliation).toHaveBeenCalledTimes(2);
      expectFiguresMarkedStale();
      // The match itself stands.
      expect(
        within(screen.getByTestId("bank-line-line-1")).getByText("Matched")
      ).toBeInTheDocument();
    });

    it("reports a refused recalculation after an exclude and marks the figures stale", async () => {
      mockExcludeLine.mockResolvedValue({ success: true });
      await driveToReviewThenRefuseRecalculation();

      fireEvent.click(screen.getByTestId("bank-line-line-1"));
      fireEvent.click(await screen.findByTestId("exclude-btn-line-1"));

      expect(await screen.findByTestId("reconciliation-error")).toHaveTextContent(
        `The line was excluded but the balances could not be recalculated: ${REFUSAL}`
      );
      expect(mockExcludeLine).toHaveBeenCalledWith("line-1", "Non-trust item", expect.any(String));
      expect(mockCalculateReconciliation).toHaveBeenCalledTimes(2);
      expectFiguresMarkedStale();
      expect(
        within(screen.getByTestId("bank-line-line-1")).getByText("Excluded")
      ).toBeInTheDocument();
    });

    it("reports a recalculation request that fails to arrive like a refused one", async () => {
      mockManualMatch.mockResolvedValue({ success: true });
      await driveToReviewThenRefuseRecalculation();
      mockCalculateReconciliation.mockReset();
      mockCalculateReconciliation.mockRejectedValueOnce(new TypeError("Failed to fetch"));

      fireEvent.click(screen.getByTestId("bank-line-line-1"));
      fireEvent.click(await screen.findByTestId("match-btn-tx-1"));

      expect(await screen.findByTestId("reconciliation-error")).toHaveTextContent(
        "The match was saved but the balances could not be recalculated: Failed to fetch"
      );
      expectFiguresMarkedStale();
    });

    it("reports a recalculation request that fails to arrive after a record like a refused one", async () => {
      const user = userEvent.setup({ pointerEventsCheck: 0 });
      const unhandled = vi.fn();
      process.on("unhandledRejection", unhandled);
      try {
        mockRecordFromStatement.mockResolvedValue({
          success: true,
          data: {
            line: {
              ...makeBankLine({ id: "line-1" }),
              matchStatus: "RECORDED",
              classification: "FUND_INTEREST",
              classificationLabel: "Interest received for the Legal Practitioners' Fidelity Fund",
              trustTransactionId: "tx-new",
              createdTransactionIds: ["tx-new"],
            },
            transactions: [],
            unidentifiedDepositId: null,
            investmentInterestId: null,
          },
        });
        await driveToReviewThenRefuseRecalculation();
        mockCalculateReconciliation.mockReset();
        mockCalculateReconciliation.mockRejectedValueOnce(new TypeError("Failed to fetch"));

        fireEvent.click(screen.getByTestId("bank-line-line-1"));
        fireEvent.click(screen.getByTestId("record-btn-line-1"));
        await screen.findByTestId("record-from-statement-dialog");
        await user.click(
          screen.getByRole("radio", {
            name: "Interest received for the Legal Practitioners' Fidelity Fund",
          })
        );
        await user.click(screen.getByTestId("record-submit"));

        expect(await screen.findByTestId("reconciliation-error")).toHaveTextContent(
          "The line was recorded but the balances could not be recalculated: Failed to fetch"
        );
        expectFiguresMarkedStale();
        expect(mockRecordFromStatement).toHaveBeenCalledWith(
          "line-1",
          expect.objectContaining({ classification: "FUND_INTEREST" }),
          expect.any(String)
        );
        // The rejection is handled in the page: the record stands and the dialog closes cleanly.
        await waitFor(() =>
          expect(screen.queryByTestId("record-from-statement-dialog")).not.toBeInTheDocument()
        );
        expect(screen.queryByText("An unexpected error occurred")).not.toBeInTheDocument();
        expect(unhandled).not.toHaveBeenCalled();
      } finally {
        process.off("unhandledRejection", unhandled);
      }
    });

    it("reports a refused recalculation after an unmatch and marks the figures stale", async () => {
      mockUnmatch.mockResolvedValue({ success: true });
      await driveToReviewThenRefuseRecalculation();

      fireEvent.click(screen.getByTestId("unmatch-btn-line-2"));

      expect(await screen.findByTestId("reconciliation-error")).toHaveTextContent(
        `The line was unmatched but the balances could not be recalculated: ${REFUSAL}`
      );
      expect(mockUnmatch).toHaveBeenCalledWith("line-2", expect.any(String));
      expect(mockCalculateReconciliation).toHaveBeenCalledTimes(2);
      expectFiguresMarkedStale();
      expect(
        within(screen.getByTestId("bank-line-line-2")).getByText("Unmatched")
      ).toBeInTheDocument();
    });

    it("clears the out-of-date marking once a later recalculation succeeds", async () => {
      mockManualMatch.mockResolvedValue({ success: true });
      mockUnmatch.mockResolvedValue({ success: true });
      await driveToReviewThenRefuseRecalculation();
      mockCalculateReconciliation.mockResolvedValueOnce({
        success: true,
        data: makeRecon({ status: "DRAFT", isBalanced: false, completedAt: null }),
      });

      fireEvent.click(screen.getByTestId("bank-line-line-1"));
      fireEvent.click(await screen.findByTestId("match-btn-tx-1"));
      expect(await screen.findByTestId("reconciliation-error")).toBeInTheDocument();
      expectFiguresMarkedStale();

      fireEvent.click(screen.getByTestId("unmatch-btn-line-2"));

      await waitFor(() =>
        expect(screen.queryByTestId("reconciliation-figures-stale")).not.toBeInTheDocument()
      );
      expect(mockCalculateReconciliation).toHaveBeenCalledTimes(3);
      expect(screen.queryByTestId("reconciliation-error")).not.toBeInTheDocument();
      expect(screen.getByTestId("balance-summary")).toBeInTheDocument();
    });

    // D-6 (CF-1): Back to step 1 and a new period while the recalculation is in flight (a reset),
    // then a new statement and auto-match; the old recalculation lands on step 3. Its result is the
    // old reconciliation's: no banner, and Review creates a new reconciliation, not marked stale.
    it.each([
      { action: "match", outcome: "refused" },
      { action: "exclude", outcome: "refused" },
      { action: "unmatch", outcome: "refused" },
      { action: "match", outcome: "successful" },
    ])(
      "drops a $outcome recalculation after a $action that lands after the wizard was reset",
      async ({ action, outcome }) => {
        mockManualMatch.mockResolvedValue({ success: true });
        mockExcludeLine.mockResolvedValue({ success: true });
        mockUnmatch.mockResolvedValue({ success: true });
        await driveToReviewThenRefuseRecalculation();
        const draft = makeRecon({ status: "DRAFT", isBalanced: false, completedAt: null });
        let resolveRecalc: (value: unknown) => void = () => {};
        mockCalculateReconciliation.mockReset();
        mockCalculateReconciliation
          .mockImplementationOnce(
            () =>
              new Promise((resolve) => {
                resolveRecalc = resolve;
              })
          )
          .mockResolvedValueOnce({ success: true, data: draft });

        if (action === "unmatch") {
          fireEvent.click(screen.getByTestId("unmatch-btn-line-2"));
        } else {
          fireEvent.click(screen.getByTestId("bank-line-line-1"));
          fireEvent.click(
            await screen.findByTestId(action === "match" ? "match-btn-tx-1" : "exclude-btn-line-1")
          );
        }
        await waitFor(() => expect(mockCalculateReconciliation).toHaveBeenCalledTimes(1));

        fireEvent.click(screen.getByRole("button", { name: "Back" }));
        fireEvent.click(await screen.findByTestId("auto-match-back-btn"));
        fireEvent.click(await screen.findByRole("button", { name: "Back" }));
        fireEvent.change(await screen.findByTestId("period-end-input"), {
          target: { value: "2026-03-30" },
        });
        fireEvent.change(screen.getByTestId("period-end-input"), {
          target: { value: "2026-03-31" },
        });
        fireEvent.click(screen.getByTestId("step-next-btn"));
        fireEvent.change(await screen.findByTestId("file-input"), {
          target: { files: [new File(["csv"], "march-2026.csv", { type: "text/csv" })] },
        });
        await waitFor(() => expect(screen.getByTestId("step-next-btn")).toBeEnabled());
        fireEvent.click(screen.getByTestId("step-next-btn"));
        fireEvent.click(await screen.findByTestId("auto-match-btn"));
        expect(await screen.findByText("Auto-matched 1 lines")).toBeInTheDocument();

        await act(async () => {
          resolveRecalc(
            outcome === "refused"
              ? { success: false, error: REFUSAL }
              : { success: true, data: draft }
          );
        });
        expect(screen.queryByTestId("reconciliation-error")).not.toBeInTheDocument();

        fireEvent.click(screen.getByTestId("step-next-btn"));
        expect(await screen.findByTestId("reconciliation-split-pane")).toBeInTheDocument();
        expect(mockCreateReconciliation).toHaveBeenCalledTimes(2);
        expect(screen.queryByTestId("reconciliation-error")).not.toBeInTheDocument();
        expect(screen.queryByTestId("reconciliation-figures-stale")).not.toBeInTheDocument();
      }
    );

    // D-6 (CF-5): the unmatch is saved; a failed re-read of the transactions does not skip the
    // recalculation, and the banner says the transactions list may be out of date.
    it("still recalculates after an unmatch when the transactions cannot be re-read", async () => {
      mockUnmatch.mockResolvedValue({ success: true });
      await driveToReviewThenRefuseRecalculation();
      vi.mocked(fetchTransactions).mockRejectedValueOnce(new TypeError("Failed to fetch"));
      mockCalculateReconciliation.mockReset();
      mockCalculateReconciliation.mockResolvedValueOnce({
        success: true,
        data: makeRecon({ status: "DRAFT", isBalanced: false, completedAt: null }),
      });

      fireEvent.click(screen.getByTestId("unmatch-btn-line-2"));

      expect(await screen.findByTestId("reconciliation-error")).toHaveTextContent(
        "The line was unmatched. The unmatched transactions could not be refreshed and may be out of date."
      );
      expect(mockCalculateReconciliation).toHaveBeenCalledWith(
        "recon-1",
        "stmt-1",
        expect.any(String)
      );
      expect(screen.queryByTestId("reconciliation-figures-stale")).not.toBeInTheDocument();
      expect(
        within(screen.getByTestId("bank-line-line-2")).getByText("Unmatched")
      ).toBeInTheDocument();
    });

    it("marks the figures stale after an unmatch when neither the re-read nor the recalculation works", async () => {
      mockUnmatch.mockResolvedValue({ success: true });
      await driveToReviewThenRefuseRecalculation();
      vi.mocked(fetchTransactions).mockRejectedValueOnce(new TypeError("Failed to fetch"));

      fireEvent.click(screen.getByTestId("unmatch-btn-line-2"));

      expect(await screen.findByTestId("reconciliation-error")).toHaveTextContent(
        `The line was unmatched but the balances could not be recalculated: ${REFUSAL} The unmatched transactions could not be refreshed and may be out of date.`
      );
      expect(mockCalculateReconciliation).toHaveBeenCalledTimes(2);
      expectFiguresMarkedStale();
    });
  });

  // 652B (E8 wizard defect 3): the manual-match pane lists the account's posted, unlinked
  // transactions — RECORDED (every deposit and transfer leg lands RECORDED) and APPROVED (a payment,
  // fee transfer or refund after approval). The backend matches either (R9); the list endpoint takes
  // one status, so the wizard reads both. A row already linked to a statement line is not offered,
  // nor is a transfer leg or unidentified-deposit allocation: it moves no bank money, so the
  // backend's sign check refuses to match it (652B D-2). 652H: REVERSED is read too — a reversed
  // original is still posted — except a reversed row recorded from a statement line (D-1).
  describe("the manual-match pane offers recorded and approved transactions (652B)", () => {
    function pageOf(content: TrustTransaction[]) {
      return {
        content,
        totalElements: content.length,
        totalPages: content.length > 0 ? 1 : 0,
        pageSize: 1000,
        pageNumber: 0,
      };
    }

    /** fetchTransactions answers by the `status` it is asked for (any other status: empty). */
    function transactionsByStatus(byStatus: Partial<Record<string, TrustTransaction[]>>) {
      vi.mocked(fetchTransactions).mockImplementation(async (_accountId, params = {}) =>
        pageOf(byStatus[params.status ?? ""] ?? [])
      );
    }

    const recordedDeposit = makeTx({
      id: "tx-rec",
      status: "RECORDED",
      approvedBy: null,
      approvedAt: null,
      reference: "DEP/652B/REC",
      amount: 15000,
    });
    const linkedRecordedDeposit = makeTx({
      id: "tx-linked",
      status: "RECORDED",
      approvedBy: null,
      approvedAt: null,
      reference: "DEP/652B/LINKED",
      bankStatementLineId: "line-other",
    });
    const approvedPayment = makeTx({
      id: "tx-app",
      transactionType: "PAYMENT",
      typeLabel: "Payment",
      direction: "OUT",
      status: "APPROVED",
      reference: "PAY/652B/APP",
      amount: 1250,
    });

    afterEach(() => {
      // Back to the module default (an empty page) for the tests that follow.
      vi.mocked(fetchTransactions).mockResolvedValue(pageOf([]));
    });

    // Step 4 with line-1 unmatched (a R15 000 deposit) and line-2 auto-matched to tx-2 (a R2 500
    // recorded deposit); every calculation succeeds. `expectPane: false` stops after asking for it.
    async function driveToReview({ expectPane = true }: { expectPane?: boolean } = {}) {
      const statement = {
        id: "stmt-1",
        trustAccountId: "acc-1",
        periodStart: "2026-03-01",
        periodEnd: "2026-03-31",
        openingBalance: 0,
        closingBalance: 17500,
        fileName: "march-2026.csv",
        format: "CSV",
        lineCount: 2,
        matchedCount: 1,
        status: "IMPORTED",
        importedBy: "member-1",
        createdAt: "2026-04-01T00:00:00Z",
        updatedAt: "2026-04-01T00:00:00Z",
        lines: [
          makeBankLine({ id: "line-1" }),
          makeBankLine({
            id: "line-2",
            lineNumber: 2,
            reference: "DEP/652B/002",
            amount: 2500,
            matchStatus: "AUTO_MATCHED",
            trustTransactionId: "tx-2",
          }),
        ],
      };
      const draft = makeRecon({
        status: "DRAFT",
        isBalanced: false,
        completedAt: null,
        completedBy: null,
        unresolvedLineCount: 1,
      });
      mockUploadBankStatement.mockResolvedValue({ success: true, data: statement });
      mockAutoMatch.mockResolvedValue({
        success: true,
        data: { totalLines: 2, autoMatched: 1, alreadyMatched: 0, unmatched: 1 },
      });
      mockFetchBankStatement.mockResolvedValue(statement);
      mockCreateReconciliation.mockResolvedValue({ success: true, data: draft });
      mockCalculateReconciliation.mockResolvedValue({ success: true, data: draft });

      await renderWizard();
      expect(screen.getByTestId("trust-account-chip")).toHaveTextContent("Main Trust");
      fireEvent.change(screen.getByTestId("period-end-input"), {
        target: { value: "2026-03-31" },
      });
      fireEvent.click(screen.getByTestId("step-next-btn"));
      fireEvent.change(await screen.findByTestId("file-input"), {
        target: { files: [new File(["csv"], "march-2026.csv", { type: "text/csv" })] },
      });
      await waitFor(() => expect(screen.getByTestId("step-next-btn")).toBeEnabled());
      fireEvent.click(screen.getByTestId("step-next-btn"));
      fireEvent.click(await screen.findByTestId("auto-match-btn"));
      expect(await screen.findByText("Auto-matched 1 lines")).toBeInTheDocument();
      fireEvent.click(screen.getByTestId("step-next-btn"));
      if (expectPane) {
        expect(await screen.findByTestId("reconciliation-split-pane")).toBeInTheDocument();
      }
    }

    it("reads every page of each status, so no matchable row falls outside the first page (657A)", async () => {
      const onFirstPage = makeTx({ id: "tx-page-0", status: "APPROVED", reference: "P0" });
      const onSecondPage = makeTx({ id: "tx-page-1", status: "APPROVED", reference: "P1" });
      vi.mocked(fetchTransactions).mockImplementation(async (_accountId, params = {}) => {
        if (params.status !== "APPROVED") return pageOf([]);
        const content = params.page === 1 ? [onSecondPage] : [onFirstPage];
        return {
          content,
          totalElements: 2,
          totalPages: 2,
          pageSize: 1000,
          pageNumber: params.page ?? 0,
        };
      });
      await driveToReview();

      expect(screen.getByTestId("transaction-tx-page-0")).toBeInTheDocument();
      expect(screen.getByTestId("transaction-tx-page-1")).toBeInTheDocument();
      expect(vi.mocked(fetchTransactions)).toHaveBeenCalledWith(
        "acc-1",
        expect.objectContaining({ status: "APPROVED", page: 1, size: 1000 })
      );
      // a status that fits on one page is read once
      expect(
        vi
          .mocked(fetchTransactions)
          .mock.calls.filter(([, params]) => params?.status === "RECORDED")
      ).toHaveLength(1);
    });

    it("does not open the review when the type registry cannot be read (657A)", async () => {
      transactionsByStatus({ APPROVED: [approvedPayment] });
      vi.mocked(fetchTrustTransactionTypes).mockRejectedValueOnce(new Error("Registry down"));
      await driveToReview({ expectPane: false });

      expect(await screen.findByTestId("reconciliation-error")).toHaveTextContent("Registry down");
      expect(screen.queryByTestId("reconciliation-split-pane")).not.toBeInTheDocument();
    });

    it("never offers a take-on row cleared at the cutover date, but offers an item outstanding at cutover (657A)", async () => {
      const cleared = makeTx({
        id: "tx-takeon-client",
        transactionType: "TAKEON_CLIENT",
        typeLabel: "Balance brought forward — take-on",
        status: "APPROVED",
        reference: "TO-CLIENT",
        amount: 15000,
      });
      const unpresented = makeTx({
        id: "tx-takeon-cheque",
        transactionType: "TAKEON_PAY_UNPRES",
        typeLabel: "Payment not yet presented at take-on",
        direction: "OUT",
        status: "APPROVED",
        reference: "PAY-778",
        amount: 2000,
      });
      transactionsByStatus({ APPROVED: [cleared, unpresented] });
      await driveToReview();

      expect(screen.queryByTestId("transaction-tx-takeon-client")).not.toBeInTheDocument();
      expect(screen.getByTestId("transaction-tx-takeon-cheque")).toBeInTheDocument();
    });

    it("offers an unlinked recorded deposit beside an approved payment when the review opens", async () => {
      transactionsByStatus({
        RECORDED: [recordedDeposit, linkedRecordedDeposit],
        APPROVED: [approvedPayment],
      });
      await driveToReview();

      expect(screen.getByTestId("transaction-tx-rec")).toBeInTheDocument();
      expect(screen.getByTestId("transaction-tx-app")).toBeInTheDocument();
      expect(screen.queryByTestId("transaction-tx-linked")).not.toBeInTheDocument();
      expect(vi.mocked(fetchTransactions)).toHaveBeenCalledWith(
        "acc-1",
        expect.objectContaining({ status: "RECORDED" })
      );
      expect(vi.mocked(fetchTransactions)).toHaveBeenCalledWith(
        "acc-1",
        expect.objectContaining({ status: "APPROVED" })
      );
      // The recorded deposit is a candidate for the R15 000 line and can be matched.
      fireEvent.click(screen.getByTestId("bank-line-line-1"));
      expect(screen.getByTestId("match-btn-tx-rec")).toBeInTheDocument();
    });

    it("offers a recorded deposit freed by an unmatch when the transactions are re-read", async () => {
      transactionsByStatus({ APPROVED: [approvedPayment] });
      mockUnmatch.mockResolvedValue({ success: true });
      await driveToReview();
      expect(screen.queryByTestId("transaction-tx-2")).not.toBeInTheDocument();

      // Unmatching line-2 frees tx-2, a recorded deposit.
      transactionsByStatus({
        RECORDED: [makeTx({ id: "tx-2", status: "RECORDED", amount: 2500 })],
        APPROVED: [approvedPayment],
      });
      fireEvent.click(screen.getByTestId("unmatch-btn-line-2"));

      expect(await screen.findByTestId("transaction-tx-2")).toBeInTheDocument();
      expect(screen.getByTestId("transaction-tx-app")).toBeInTheDocument();
      expect(screen.queryByTestId("reconciliation-error")).not.toBeInTheDocument();
    });

    it("offers a recorded deposit in the re-read after a refused completion", async () => {
      transactionsByStatus({ APPROVED: [approvedPayment] });
      await driveToReviewWithAllLinesAutoMatched();
      mockCalculateReconciliation.mockResolvedValue({
        success: true,
        data: makeRecon({ status: "DRAFT", isBalanced: true, completedAt: null }),
      });
      mockCompleteReconciliation.mockResolvedValue({
        success: false,
        error: "1 statement line is neither matched, recorded nor excluded.",
      });
      fireEvent.click(screen.getByTestId("step-next-btn"));
      expect(await screen.findByTestId("reconciliation-split-pane")).toBeInTheDocument();

      // Another user unmatched line-1: tx-1, a recorded deposit, is free again.
      mockFetchBankStatement.mockResolvedValue({
        id: "stmt-1",
        lines: [makeBankLine({ id: "line-1", matchStatus: "UNMATCHED", trustTransactionId: null })],
      });
      transactionsByStatus({
        RECORDED: [makeTx({ id: "tx-1", status: "RECORDED" })],
        APPROVED: [approvedPayment],
      });
      fireEvent.click(screen.getByTestId("complete-reconciliation-btn"));

      expect(await screen.findByTestId("reconciliation-error")).toHaveTextContent(
        "1 statement line is neither matched, recorded nor excluded."
      );
      expect(await screen.findByTestId("transaction-tx-1")).toBeInTheDocument();
      expect(screen.getByTestId("transaction-tx-app")).toBeInTheDocument();
    });

    it("does not offer recorded transfer legs, which move no bank money", async () => {
      transactionsByStatus({
        RECORDED: [
          recordedDeposit,
          makeTx({
            id: "tx-transfer-in",
            transactionType: "TRANSFER_IN",
            typeLabel: "Transfer in",
            status: "RECORDED",
            approvedBy: null,
            approvedAt: null,
            amount: 15000,
          }),
          makeTx({
            id: "tx-transfer-out",
            transactionType: "TRANSFER_OUT",
            typeLabel: "Transfer out",
            direction: "OUT",
            status: "RECORDED",
            approvedBy: null,
            approvedAt: null,
            amount: 15000,
          }),
        ],
      });
      await driveToReview();

      expect(screen.getByTestId("transaction-tx-rec")).toBeInTheDocument();
      expect(screen.queryByTestId("transaction-tx-transfer-in")).not.toBeInTheDocument();
      expect(screen.queryByTestId("transaction-tx-transfer-out")).not.toBeInTheDocument();
      // Selecting the R15 000 line offers only the deposit, not the same-amount transfer legs.
      fireEvent.click(screen.getByTestId("bank-line-line-1"));
      expect(screen.getByTestId("match-btn-tx-rec")).toBeInTheDocument();
      expect(screen.queryByTestId("match-btn-tx-transfer-in")).not.toBeInTheDocument();
      expect(screen.queryByTestId("match-btn-tx-transfer-out")).not.toBeInTheDocument();
    });

    // 652H: a reversed original is still posted (its effect stands; its contra cancels it), so it
    // is offered like any posted row — the bank line that shows it must be matchable. Its contra
    // (APPROVED, a credit contra) is offered too.
    it("offers an unlinked reversed original beside its contra (652H)", async () => {
      const reversedDeposit = makeTx({
        id: "tx-reversed",
        status: "REVERSED",
        approvedBy: null,
        approvedAt: null,
        reference: "DEP/652H/REV",
        amount: 15000,
        reversedById: "tx-contra",
      });
      const contra = makeTx({
        id: "tx-contra",
        transactionType: "REVERSAL",
        typeLabel: "Reversal",
        direction: "OUT",
        status: "APPROVED",
        reference: "REV-DEP/652H/REV",
        amount: 15000,
        reversalOf: "tx-reversed",
        transactionDate: "2026-03-03",
      });
      transactionsByStatus({ REVERSED: [reversedDeposit], APPROVED: [contra] });
      await driveToReview();

      expect(vi.mocked(fetchTransactions)).toHaveBeenCalledWith(
        "acc-1",
        expect.objectContaining({ status: "REVERSED" })
      );
      expect(screen.getByTestId("transaction-tx-reversed")).toBeInTheDocument();
      expect(screen.getByTestId("transaction-tx-contra")).toBeInTheDocument();
      // The reversed deposit is a candidate for the R15 000 deposit line and can be matched.
      fireEvent.click(screen.getByTestId("bank-line-line-1"));
      expect(screen.getByTestId("match-btn-tx-reversed")).toBeInTheDocument();
    });

    // 652H D-1 (R-1): a reversed row of a type only ever recorded from a statement line (here an
    // unidentified deposit, unrecorded by unmatching its line) was born of that line; the backend
    // refuses to match it again, so the pane does not offer it.
    it("does not offer a reversed row that was recorded from a statement line (652H)", async () => {
      transactionsByStatus({
        REVERSED: [
          makeTx({
            id: "tx-reversed",
            status: "REVERSED",
            approvedBy: null,
            approvedAt: null,
            amount: 15000,
            reversedById: "tx-contra",
          }),
          makeTx({
            id: "tx-unrecorded",
            transactionType: "UNIDENTIFIED_DEPOSIT",
            typeLabel: "Unidentified deposit",
            status: "REVERSED",
            approvedBy: null,
            approvedAt: null,
            amount: 15000,
            reversedById: "tx-unrecorded-contra",
          }),
        ],
      });
      await driveToReview();

      expect(screen.getByTestId("transaction-tx-reversed")).toBeInTheDocument();
      expect(screen.queryByTestId("transaction-tx-unrecorded")).not.toBeInTheDocument();
      fireEvent.click(screen.getByTestId("bank-line-line-1"));
      expect(screen.getByTestId("match-btn-tx-reversed")).toBeInTheDocument();
      expect(screen.queryByTestId("match-btn-tx-unrecorded")).not.toBeInTheDocument();
    });

    it("lists the merged recorded and approved transactions newest first", async () => {
      transactionsByStatus({
        RECORDED: [makeTx({ id: "tx-rec-old", status: "RECORDED", transactionDate: "2026-03-02" })],
        APPROVED: [
          makeTx({ id: "tx-app-new", status: "APPROVED", transactionDate: "2026-03-20" }),
          makeTx({ id: "tx-app-mid", status: "APPROVED", transactionDate: "2026-03-10" }),
        ],
      });
      await driveToReview();

      const listed = screen
        .getAllByTestId(/^transaction-tx-/)
        .map((row) => row.getAttribute("data-testid"));
      expect(listed).toEqual([
        "transaction-tx-app-new",
        "transaction-tx-app-mid",
        "transaction-tx-rec-old",
      ]);
    });
  });
});
