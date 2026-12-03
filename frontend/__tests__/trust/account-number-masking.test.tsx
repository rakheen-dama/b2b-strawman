import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";

// Phase 95 follow-up 7 (XC-2, D-43, F-683B-2): no screen shows a full trust or investment account
// number. Settings rows and the Place Investment option name an account by `name · ••••last4`; an
// investment by `institution · ••••last4`. Only the Settings edit dialog (MANAGE_TRUST) reads the
// full number, from its own endpoint, when it opens.

vi.mock("server-only", () => ({}));

const { mockGet, mockPost, mockPut, mockRefresh } = vi.hoisted(() => ({
  mockGet: vi.fn(),
  mockPost: vi.fn(),
  mockPut: vi.fn(),
  mockRefresh: vi.fn(),
}));

vi.mock("@/lib/api", () => ({
  api: {
    get: (...args: unknown[]) => mockGet(...args),
    post: (...args: unknown[]) => mockPost(...args),
    put: (...args: unknown[]) => mockPut(...args),
  },
}));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ refresh: mockRefresh, push: vi.fn(), replace: vi.fn(), prefetch: vi.fn() }),
  usePathname: () => "/org/acme/trust-accounting/investments",
  useSearchParams: () => new URLSearchParams(),
}));
vi.mock("sonner", () => ({ toast: { success: vi.fn(), error: vi.fn() } }));
vi.mock("@/app/(app)/org/[slug]/trust-accounting/investments/actions", () => ({
  fetchInvestments: vi.fn(),
  placeInvestment: vi.fn(),
  recordInvestmentInterest: vi.fn(),
  fetchUnmatchedCreditLines: vi.fn(),
  withdrawInvestment: vi.fn(),
  fetchMaturing: vi.fn(),
  fetchInvestmentInterest: vi.fn().mockResolvedValue([]),
  reverseInvestmentInterest: vi.fn(),
}));

import { TrustAccountsList } from "@/components/trust/TrustAccountsList";
import { EditTrustAccountDialog } from "@/components/trust/EditTrustAccountDialog";
import { PlaceInvestmentDialog } from "@/components/trust/PlaceInvestmentDialog";
import { InvestmentsDataTable } from "@/components/trust/investments-data-table";
import type { TrustAccount, TrustInvestment } from "@/lib/types/trust";
import { formatLocalDate } from "@/lib/format";
import { trustAccount } from "../helpers/trust-accounts";

// The full numbers the server holds; none of them may reach the screen except through the edit
// dialog's own read.
const MAIN_NUMBER = "6200009911";
const FD_NUMBER = "6200004444";
const PLACEMENT_NUMBER = "FD-0987654321";

const MAIN = trustAccount("acc-main", {
  accountName: "Main Trust",
  bankName: "Standard Bank",
  branchCode: "051001",
  accountNumberLast4: "9911",
  isPrimary: true,
  isDefault: true,
});
const FD = trustAccount("acc-fd", {
  accountName: "Fixed Deposit",
  bankName: "Investec",
  branchCode: "580105",
  accountType: "INVESTMENT",
  investmentBasis: "FIRM_DISCRETION",
  section: "S86_3",
  accountNumberLast4: "4444",
});

/** As an older API sent it: the full number on the row too. The screens must never print it. */
function withFullNumber(account: TrustAccount, accountNumber: string): TrustAccount {
  return { ...account, accountNumber } as TrustAccount;
}

function placement(overrides: Partial<TrustInvestment> = {}): TrustInvestment {
  return {
    id: "inv-1",
    trustAccountId: MAIN.id,
    investmentAccountId: FD.id,
    investmentAccountName: FD.accountName,
    clientId: null,
    clientName: null,
    matterId: null,
    institution: "ABSA Bank",
    accountNumberLast4: "4321",
    principal: 20000,
    interestRate: 0.075,
    depositDate: "2026-10-01",
    maturityDate: null,
    grossInterest: 0,
    fundShare: 0,
    netInterest: 0,
    balance: 20000,
    status: "ACTIVE",
    awaitingApproval: false,
    withdrawalDate: null,
    withdrawalAmount: null,
    depositTransactionId: "txn-1",
    withdrawalTransactionId: null,
    notes: null,
    investmentBasis: "FIRM_DISCRETION",
    createdAt: "2026-10-01T09:00:00Z",
    updatedAt: "2026-10-01T09:00:00Z",
    ...overrides,
  } as TrustInvestment;
}

beforeEach(() => {
  mockGet.mockReset();
  mockPut.mockReset();
  mockRefresh.mockReset();
  window.sessionStorage.clear();
});
afterEach(() => cleanup());

describe("Settings › trust accounts rows (D-43)", () => {
  it("names the account by its label and shows bank and branch, never the full number", () => {
    const { container } = render(
      <TrustAccountsList
        accounts={[withFullNumber(MAIN, MAIN_NUMBER), withFullNumber(FD, FD_NUMBER)]}
        canManage={false}
      />
    );
    const row = screen.getByTestId(`trust-account-row-${MAIN.id}`);
    expect(within(row).getByText("Main Trust · ••••9911")).toBeInTheDocument();
    expect(within(row).getByText("Standard Bank · 051001")).toBeInTheDocument();
    expect(container.innerHTML).not.toContain(MAIN_NUMBER);
    expect(container.innerHTML).not.toContain(FD_NUMBER);
  });
});

describe("Place Investment › investment account option (F-683B-2)", () => {
  it("offers the account by its label and bank, never the full number", async () => {
    const user = userEvent.setup();
    render(
      <PlaceInvestmentDialog
        account={MAIN}
        investmentAccounts={[withFullNumber(FD, FD_NUMBER)]}
        open={true}
        onOpenChange={vi.fn()}
        onSuccess={vi.fn()}
      />
    );
    await user.click(screen.getByTestId("investment-account-select"));
    const option = screen.getByRole("option", { name: "Fixed Deposit · ••••4444 (Investec)" });
    expect(option).toBeInTheDocument();
    expect(document.body.innerHTML).not.toContain(FD_NUMBER);
  });

  // FU-95-7 review: FD-12 only warns about a second account with the same name and last four, so
  // two such accounts at one bank must still read apart in the picker (the opened date, then a number)
  it("tells two accounts with the same label and bank apart", async () => {
    const user = userEvent.setup();
    const twinA = { ...FD, id: "acc-fd-a", openedDate: "2026-02-01" };
    const twinB = { ...FD, id: "acc-fd-b", openedDate: "2026-05-01" };
    const twinC = { ...FD, id: "acc-fd-c", openedDate: "2026-05-01" };
    render(
      <PlaceInvestmentDialog
        account={MAIN}
        investmentAccounts={[twinC, twinA, twinB]}
        open={true}
        onOpenChange={vi.fn()}
        onSuccess={vi.fn()}
      />
    );
    await user.click(screen.getByTestId("investment-account-select"));
    const names = screen.getAllByRole("option").map((o) => o.textContent);
    expect(new Set(names).size).toBe(3);
    const base = "Fixed Deposit · ••••4444 (Investec)";
    expect(names).toContain(`${base} · opened ${formatLocalDate("2026-02-01")}`);
    expect(names).toContain(`${base} · opened ${formatLocalDate("2026-05-01")} (1 of 2)`);
    expect(names).toContain(`${base} · opened ${formatLocalDate("2026-05-01")} (2 of 2)`);
  });
});

describe("Investments register › investment account cell", () => {
  it("names the placement by institution and the last four only", () => {
    const row = { ...placement(), accountNumber: PLACEMENT_NUMBER } as TrustInvestment;
    const { container } = render(
      <InvestmentsDataTable
        rows={[row]}
        currency="ZAR"
        pageIndex={0}
        pageCount={1}
        basePath="/org/acme/trust-accounting/investments"
        query={{}}
        fundingAccounts={{}}
        showFundingAccount={false}
        canManageTrust={false}
        todayIso="2026-11-27"
        empty={null}
      />
    );
    const cell = screen.getByTestId("investment-account-cell");
    expect(cell).toHaveTextContent("ABSA Bank · ••••4321");
    expect(container.innerHTML).not.toContain(PLACEMENT_NUMBER);
  });
});

describe("Settings › edit trust account (MANAGE_TRUST)", () => {
  it("reads the full number from its own endpoint when it opens, and only then", async () => {
    mockGet.mockResolvedValue({ id: MAIN.id, accountNumber: MAIN_NUMBER });
    const user = userEvent.setup();
    render(<EditTrustAccountDialog account={MAIN} accounts={[MAIN, FD]} />);
    expect(mockGet).not.toHaveBeenCalled();

    await user.click(screen.getByRole("button", { name: "Edit Main Trust · ••••9911" }));
    await screen.findByRole("dialog", { name: "Edit trust account" });
    await waitFor(() => expect(screen.getByLabelText("Account Number")).toHaveValue(MAIN_NUMBER));
    expect(mockGet).toHaveBeenCalledWith(`/api/trust-accounts/${MAIN.id}/account-number`);
  });

  it("cannot be saved while the number is unread; a failed read says so", async () => {
    mockGet.mockRejectedValue(Object.assign(new Error("Forbidden"), { status: 403 }));
    const user = userEvent.setup();
    render(<EditTrustAccountDialog account={MAIN} accounts={[MAIN, FD]} />);
    await user.click(screen.getByRole("button", { name: "Edit Main Trust · ••••9911" }));
    expect(await screen.findByTestId("edit-account-error")).toHaveTextContent(
      "Couldn't read the account number. Close and try again."
    );
    expect(screen.getByRole("button", { name: "Save changes" })).toBeDisabled();
    expect(mockPut).not.toHaveBeenCalled();
  });
});
