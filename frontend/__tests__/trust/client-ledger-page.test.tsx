import { describe, it, expect, vi, afterEach } from "vitest";
import { cleanup, render, screen, within } from "@testing-library/react";

// Must mock server-only before importing components that use it
vi.mock("server-only", () => ({}));

// ── Mock org settings & capabilities ─────────────────────────────
const mockGetOrgSettings = vi.fn();
vi.mock("@/lib/api/settings", () => ({
  getOrgSettings: (...args: unknown[]) => mockGetOrgSettings(...args),
}));

const mockFetchMyCapabilities = vi.fn();
vi.mock("@/lib/api/capabilities", () => ({
  fetchMyCapabilities: (...args: unknown[]) => mockFetchMyCapabilities(...args),
}));

// ── Registry types (646E): pills come from GET /api/trust-transaction-types ──
const { REGISTRY_TYPES } = vi.hoisted(() => {
  const typeInfo = (code: string, label: string, ledger: string | null) => ({
    code,
    label,
    direction: ledger === null ? "NEUTRAL" : "IN",
    ledger,
    origin: ledger === null ? null : "FIRM",
    requiresApproval: false,
    reversal: "NONE",
    clientVisible: true,
    takeOnOnly: false,
    clearedAtCutover: false,
  });
  return {
    REGISTRY_TYPES: [
      typeInfo("DEPOSIT", "Deposit", "CLIENT"),
      typeInfo("REFUND", "Refund", "CLIENT"),
      typeInfo("REVERSAL", "Reversal", null),
      typeInfo(
        "FUND_INTEREST",
        "Interest received for the Legal Practitioners' Fidelity Fund",
        "NON_CLIENT"
      ),
      typeInfo("INV_INTEREST", "Section 86(4) investment interest", "CLIENT_INVESTMENT"),
      typeInfo("FIRM_INV_PLACE", "Placed in section 86(3) investment", "INTER_ACCOUNT"),
      // 657A: a CLIENT-ledger type a take-on alone creates — never offered as a pill
      {
        ...typeInfo("TAKEON_CLIENT", "Balance brought forward — take-on", "CLIENT"),
        origin: "TAKE_ON",
        takeOnOnly: true,
        clearedAtCutover: true,
      },
    ],
  };
});

// ── Mock parent trust actions ────────────────────────────────────
vi.mock("@/app/(app)/org/[slug]/trust-accounting/actions", () => ({
  fetchTrustTransactionTypes: vi.fn().mockResolvedValue(REGISTRY_TYPES),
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

// ── Mock client ledger actions ───────────────────────────────────
const mockFetchClientLedgers = vi.fn();
const mockFetchClientLedger = vi.fn();
const mockFetchClientHistory = vi.fn();
const mockGenerateStatementPdf = vi.fn();

vi.mock("@/app/(app)/org/[slug]/trust-accounting/client-ledgers/actions", () => ({
  fetchClientLedgers: (...args: unknown[]) => mockFetchClientLedgers(...args),
  fetchClientLedger: (...args: unknown[]) => mockFetchClientLedger(...args),
  fetchClientHistory: (...args: unknown[]) => mockFetchClientHistory(...args),
  fetchClientStatement: vi.fn(),
  generateStatementPdf: (...args: unknown[]) => mockGenerateStatementPdf(...args),
}));

// ── Mock next/navigation ─────────────────────────────────────────
vi.mock("next/navigation", () => ({
  notFound: () => {
    throw new Error("NEXT_NOT_FOUND");
  },
  useRouter: () => ({
    push: vi.fn(),
    refresh: vi.fn(),
    replace: vi.fn(),
    back: vi.fn(),
    forward: vi.fn(),
    prefetch: vi.fn(),
  }),
  usePathname: () => "/org/acme/trust-accounting/client-ledgers/cust-1",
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
import ClientDetailPage from "@/app/(app)/org/[slug]/trust-accounting/client-ledgers/[clientId]/page";
import { formatCurrency } from "@/lib/format";

// G88-F23 (Phase 89 630C, ADR-361): the client-ledger card renders the server-computed
// `runningBalance` on every page — no client-side backward walk — with "—" for null
// (unposted rows only since 647C #2), and REFUND is an outflow.

function setupDefaultMocks() {
  mockGetOrgSettings.mockResolvedValue({
    enabledModules: ["trust_accounting"],
    defaultCurrency: "ZAR",
  });
  mockFetchMyCapabilities.mockResolvedValue({
    capabilities: ["VIEW_TRUST", "MANAGE_TRUST"],
    role: "OWNER",
    isAdmin: false,
    isOwner: true,
  });
  mockFetchClientLedger.mockResolvedValue({
    id: "ledger-1",
    trustAccountId: "acc-1",
    clientId: "cust-1",
    clientName: "Moroka Holdings",
    balance: 7850,
    totalDeposits: 10000,
    // The seeded history: R1 000 refund, fee transfer R1 150, the R700 payment reversed (G89-F13)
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
  });
}

function makeTx(overrides: Record<string, unknown> = {}) {
  return {
    id: "tx-1",
    trustAccountId: "acc-1",
    transactionType: "DEPOSIT",
    typeLabel: "Deposit",
    direction: "IN",
    ledger: "CLIENT",
    amount: 10000,
    clientId: "cust-1",
    matterId: null,
    counterpartyClientId: null,
    invoiceId: null,
    reference: "DEP-001",
    description: null,
    transactionDate: "2026-10-01",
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
    recordedBy: "member-1",
    createdAt: "2026-10-01T09:00:00Z",
    creditorAccountId: null,
    investmentId: null,
    postedAt: "2026-10-01T09:00:00Z",
    runningBalance: 10000,
    ...overrides,
  };
}

async function renderDetailPage(searchParams: Record<string, string> = {}) {
  const result = await ClientDetailPage({
    params: Promise.resolve({ slug: "acme", clientId: "cust-1" }),
    searchParams: Promise.resolve(searchParams),
  });
  render(result);
}

function balanceCell(txId: string): HTMLElement {
  const cells = within(screen.getByTestId(`history-row-${txId}`)).getAllByRole("cell");
  return cells[cells.length - 1];
}

function amountSpan(txId: string): HTMLElement {
  const cells = within(screen.getByTestId(`history-row-${txId}`)).getAllByRole("cell");
  return cells[3].querySelector("span") as HTMLElement;
}

describe("Client ledger card — server running balance (630C)", () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it("renders server balances on page 2 (not '—')", async () => {
    setupDefaultMocks();
    mockFetchClientHistory.mockResolvedValue({
      content: [
        makeTx({
          id: "tx-ref",
          transactionType: "REFUND",
          typeLabel: "Refund",
          direction: "OUT",
          amount: 1000,
          runningBalance: 9000,
        }),
        makeTx({ id: "tx-dep", transactionType: "DEPOSIT", amount: 10000, runningBalance: 10000 }),
      ],
      totalElements: 22,
      totalPages: 2,
      pageSize: 20,
      pageNumber: 1,
    });

    await renderDetailPage({ page: "1" });

    expect(balanceCell("tx-ref").textContent).toBe(formatCurrency(9000, "ZAR"));
    expect(balanceCell("tx-dep").textContent).toBe(formatCurrency(10000, "ZAR"));
  });

  it("renders the server value as-is on page 0 and '—' for a null (non-posted) row", async () => {
    setupDefaultMocks();
    mockFetchClientHistory.mockResolvedValue({
      content: [
        makeTx({
          id: "tx-rej",
          transactionType: "PAYMENT",
          typeLabel: "Payment",
          direction: "OUT",
          amount: 500,
          status: "REJECTED",
          reference: "PAY-REJ",
          runningBalance: null,
        }),
        makeTx({
          id: "tx-ft",
          transactionType: "FEE_TRANSFER",
          typeLabel: "Fee transfer",
          direction: "OUT",
          amount: 1150,
          status: "APPROVED",
          reference: "FT-001",
          runningBalance: 7850,
        }),
        makeTx({
          id: "tx-ref",
          transactionType: "REFUND",
          typeLabel: "Refund",
          direction: "OUT",
          amount: 1000,
          status: "APPROVED",
          reference: "REF-001",
          runningBalance: 9000,
        }),
        makeTx({ id: "tx-dep", reference: "DEP-001", runningBalance: 10000 }),
      ],
      totalElements: 4,
      totalPages: 1,
      pageSize: 20,
      pageNumber: 0,
    });

    await renderDetailPage();

    expect(balanceCell("tx-rej").textContent).toBe("—");
    expect(balanceCell("tx-ft").textContent).toBe(formatCurrency(7850, "ZAR"));
    expect(balanceCell("tx-ref").textContent).toBe(formatCurrency(9000, "ZAR"));
    expect(balanceCell("tx-dep").textContent).toBe(formatCurrency(10000, "ZAR"));
  });

  it("renders REFUND as an outflow (no green, up-right arrow)", async () => {
    setupDefaultMocks();
    mockFetchClientHistory.mockResolvedValue({
      content: [
        makeTx({
          id: "tx-ref",
          transactionType: "REFUND",
          typeLabel: "Refund",
          direction: "OUT",
          amount: 1000,
          status: "APPROVED",
          runningBalance: 9000,
        }),
        makeTx({ id: "tx-dep", runningBalance: 10000 }),
      ],
      totalElements: 2,
      totalPages: 1,
      pageSize: 20,
      pageNumber: 0,
    });

    await renderDetailPage();

    const refund = amountSpan("tx-ref");
    expect(refund.className).not.toContain("text-success-foreground");
    expect(refund).toHaveAttribute("data-direction", "out");
    expect(refund.querySelector(".lucide-arrow-up-right")).not.toBeNull();
    expect(refund.querySelector(".lucide-arrow-down-left")).toBeNull();

    const deposit = amountSpan("tx-dep");
    expect(deposit.className).toContain("text-success-foreground");
    expect(deposit).toHaveAttribute("data-direction", "in");
    expect(deposit.querySelector(".lucide-arrow-down-left")).not.toBeNull();
  });

  // 646E F8: the arrow follows the row's `direction` — a refund's reversal returns money (IN).
  it("renders a refund's reversal as an inflow (F8)", async () => {
    setupDefaultMocks();
    mockFetchClientHistory.mockResolvedValue({
      content: [
        makeTx({
          id: "tx-rev",
          transactionType: "REVERSAL",
          typeLabel: "Reversal",
          direction: "IN",
          reversalOf: "tx-ref",
          runningBalance: null,
        }),
      ],
      totalElements: 1,
      totalPages: 1,
      pageSize: 20,
      pageNumber: 0,
    });

    await renderDetailPage();

    const reversal = amountSpan("tx-rev");
    expect(reversal.className).toContain("text-success-foreground");
    expect(reversal).toHaveAttribute("data-direction", "in");
    expect(reversal.querySelector(".lucide-arrow-down-left")).not.toBeNull();
    expect(within(screen.getByTestId("history-row-tx-rev")).getByText("Reversal")).toBeVisible();
  });
});

describe("Client ledger card — type filters from the registry (646E)", () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  // 646A found-1: the retired "Interest Credit" / "Interest LPFF" pills are gone; a client ledger
  // lists only the types that can sit on it (CLIENT / CLIENT_INVESTMENT ledgers, plus Reversal),
  // never a take-on-only type (657A).
  it("lists the client-ledger subset of the registry, no retired interest pills", async () => {
    setupDefaultMocks();
    mockFetchClientHistory.mockResolvedValue({
      content: [],
      totalElements: 0,
      totalPages: 0,
      pageSize: 20,
      pageNumber: 0,
    });

    await renderDetailPage();

    const pills = within(screen.getByTestId("type-filters")).getAllByRole("link");
    expect(pills.map((p) => p.textContent)).toEqual([
      "All",
      "Deposit",
      "Refund",
      "Reversal",
      "Section 86(4) investment interest",
    ]);
    expect(screen.queryByText("Interest Credit")).not.toBeInTheDocument();
    expect(screen.queryByText("Interest LPFF")).not.toBeInTheDocument();
    expect(
      within(screen.getByTestId("type-filters")).queryByRole("link", {
        name: "Balance brought forward — take-on",
      })
    ).not.toBeInTheDocument();
  });
});

describe("Client ledger card — totals reconcile to the balance (G89-F13)", () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  function total(key: string): string | null {
    return screen.getByTestId(`ledger-total-${key}`).querySelector("dd")?.textContent ?? null;
  }

  it("shows Deposits − Payments − Fee transfers − Refunds = Balance", async () => {
    setupDefaultMocks();
    mockFetchClientHistory.mockResolvedValue({
      content: [],
      totalElements: 0,
      totalPages: 0,
      pageSize: 20,
      pageNumber: 0,
    });

    await renderDetailPage();

    const summary = screen.getByTestId("client-summary");
    expect(within(summary).getByTestId("ledger-totals-breakdown")).toBeInTheDocument();
    expect(total("deposits")).toBe(formatCurrency(10000, "ZAR"));
    expect(screen.queryByTestId("ledger-total-interest")).toBeNull();
    expect(total("payments")).toBe(formatCurrency(0, "ZAR"));
    expect(total("fee-transfers")).toBe(formatCurrency(1150, "ZAR"));
    expect(total("refunds")).toBe(formatCurrency(1000, "ZAR"));
    expect(total("balance")).toBe(formatCurrency(7850, "ZAR"));
    // F-667A-A1: each tile is a valid dl group — one dt (label) and one dd (amount)
    for (const group of Array.from(
      within(summary).getByTestId("ledger-totals-breakdown").children
    )) {
      expect(group.tagName).toBe("DIV");
      expect(group.getAttribute("data-testid")).toMatch(/^ledger-total-/);
      expect(Array.from(group.children).map((c) => c.tagName)).toEqual(["DT", "DD"]);
    }
    expect(screen.getByTestId("ledger-total-balance").querySelector("dt")!.textContent).toBe(
      "Balance"
    );
    // Transfer rows are hidden while zero
    expect(screen.queryByTestId("ledger-total-transfers-in")).toBeNull();
    expect(screen.queryByTestId("ledger-total-transfers-out")).toBeNull();
  });

  it("shows transfer rows when the client has transfers", async () => {
    setupDefaultMocks();
    mockFetchClientLedger.mockResolvedValue({
      id: "ledger-2",
      trustAccountId: "acc-1",
      clientId: "cust-1",
      clientName: "Moroka Holdings",
      balance: 600,
      totalDeposits: 1000,
      totalTransfersIn: 200,
      totalPayments: 0,
      totalFeeTransfers: 0,
      totalRefunds: 0,
      totalTransfersOut: 600,
      totalInvestmentPlacements: 0,
      totalInvestmentReturns: 0,
      investedBalance: 0,
      lastTransactionDate: "2026-11-02",
      createdAt: "2026-01-01T00:00:00Z",
      updatedAt: "2026-11-02T00:00:00Z",
    });
    mockFetchClientHistory.mockResolvedValue({
      content: [],
      totalElements: 0,
      totalPages: 0,
      pageSize: 20,
      pageNumber: 0,
    });

    await renderDetailPage();

    expect(total("transfers-in")).toBe(formatCurrency(200, "ZAR"));
    expect(total("transfers-out")).toBe(formatCurrency(600, "ZAR"));
    expect(total("balance")).toBe(formatCurrency(600, "ZAR"));
  });
});
