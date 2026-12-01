import React from "react";
import { describe, it, expect, vi, afterEach, beforeEach } from "vitest";
import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";

// Phase 92 650D (PR #1807 review): the card's posting dialogs receive the *resolved* account's
// lockedThrough — the default account's, or that of the account chosen on the tab (681A). A real
// (non-null) lockedThrough must flow from the accounts list through the card into the dialogs.

vi.mock("server-only", () => ({}));

vi.mock("@/lib/capabilities", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/lib/capabilities")>()),
  useCapabilities: () => ({ hasCapability: () => true }),
}));

vi.mock("swr", () => ({
  default: vi.fn(),
  useSWRConfig: () => ({ mutate: vi.fn() }),
}));

vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: vi.fn(), refresh: vi.fn(), replace: vi.fn() }),
  usePathname: () => "/org/acme/clients/cust-1",
  useSearchParams: () => new URLSearchParams(),
}));

vi.mock("sonner", () => ({
  toast: { success: vi.fn(), error: vi.fn() },
}));

vi.mock("@/app/(app)/org/[slug]/trust-accounting/actions", () => ({
  fetchTrustAccounts: vi.fn().mockResolvedValue([]),
  fetchMatterTrustBalance: vi.fn(),
}));

vi.mock("@/app/(app)/org/[slug]/trust-accounting/client-ledgers/actions", () => ({
  fetchClientLedger: vi.fn().mockResolvedValue(null),
  fetchClientTrustBalances: vi.fn(),
  fetchClientsTrustBalances: vi.fn(),
  fetchClientHistory: vi.fn().mockResolvedValue({ content: [] }),
}));

vi.mock("@/app/(app)/org/[slug]/trust-accounting/transactions/actions", () => ({
  fetchTransactions: vi.fn().mockResolvedValue({ content: [] }),
  recordDeposit: vi.fn(),
  recordPayment: vi.fn(),
  recordFeeTransfer: vi.fn(),
}));

vi.mock("@/app/(app)/org/[slug]/clients/[id]/actions", () => ({
  fetchCustomerProjects: vi.fn().mockResolvedValue([]),
}));

// --- Imports after mocks ---

import useSWR from "swr";
import { OrgProfileProvider } from "@/lib/org-profile";
import { TrustBalanceCard } from "@/components/trust/TrustBalanceCard";
import type { TrustAccount } from "@/lib/types/trust";
import { trustAccount } from "../helpers/trust-accounts";
import { balancesOf, clientBalances, clientRow } from "../helpers/trust-balances";

afterEach(() => cleanup());
beforeEach(() => vi.clearAllMocks());

const LOCKED =
  "This date falls in a month whose list is locked. The entry will be recorded and shown as a later adjustment.";

function withTrustEnabled(ui: React.ReactElement) {
  return (
    <OrgProfileProvider
      verticalProfile="legal-za"
      enabledModules={["trust_accounting"]}
      terminologyNamespace={null}
    >
      {ui}
    </OrgProfileProvider>
  );
}

const CLIENTS = [{ id: "cust-1", name: "Moroka Holdings" }];
const DEFAULT = trustAccount("acc-1", { isPrimary: true, isDefault: true });

/** SWR responses by key; a null key (fetch skipped) answers no data, as real SWR does. */
function mockSwr(accounts: TrustAccount[], { accountsFail = false } = {}) {
  vi.mocked(useSWR).mockImplementation(((key: string | null) => {
    const ok = (data: unknown) => ({
      data,
      error: undefined,
      isLoading: false,
      mutate: vi.fn(),
      isValidating: false,
    });
    if (key && key.startsWith("trust-accounts-")) {
      return accountsFail
        ? { ...ok(undefined), error: new Error("accounts fetch failed") }
        : ok(accounts);
    }
    if (key && key.startsWith("client-trust-balances-")) {
      return ok(balancesOf(clientBalances("cust-1", [clientRow(DEFAULT, 3751.34)])));
    }
    return ok(undefined);
  }) as typeof useSWR);
}

async function chooseSecond() {
  const user = userEvent.setup();
  await user.click(screen.getByTestId("trust-tab-account-chooser"));
  await user.click(await screen.findByRole("option", { name: /Second/ }));
}

function setDate(input: HTMLElement, value: string) {
  fireEvent.change(input, { target: { value } });
}

describe("TrustBalanceCard — locked-month warning in its posting dialogs (650D)", () => {
  it("passes the default account's lockedThrough to the deposit dialog", () => {
    mockSwr([
      trustAccount("acc-2", { accountName: "Second" }),
      { ...DEFAULT, lockedThrough: "2026-03-31" },
    ]);

    render(withTrustEnabled(<TrustBalanceCard clients={CLIENTS} slug="acme" showQuickActions />));

    fireEvent.click(screen.getByRole("button", { name: "Record Deposit" }));
    const date = screen.getByLabelText("Transaction Date");

    setDate(date, "2026-04-01");
    expect(screen.queryByTestId("locked-month-warning")).not.toBeInTheDocument();

    setDate(date, "2026-03-31");
    expect(screen.getByTestId("locked-month-warning")).toHaveTextContent(LOCKED);
  });

  it("passes the chosen account's lockedThrough (not the default's) to all three dialogs", async () => {
    // The default has nothing locked; the account chosen on the tab has March locked
    mockSwr([
      DEFAULT,
      trustAccount("acc-2", { accountName: "Second", lockedThrough: "2026-03-31" }),
    ]);

    render(withTrustEnabled(<TrustBalanceCard clients={CLIENTS} slug="acme" showQuickActions />));

    // Deposit
    await chooseSecond();
    fireEvent.click(screen.getByRole("button", { name: "Record Deposit" }));
    setDate(screen.getByLabelText("Transaction Date"), "2026-03-31");
    expect(screen.getByTestId("locked-month-warning")).toHaveTextContent(LOCKED);
    cleanup();

    // Payment
    render(withTrustEnabled(<TrustBalanceCard clients={CLIENTS} slug="acme" showQuickActions />));
    await chooseSecond();
    fireEvent.click(screen.getByRole("button", { name: "Record Payment" }));
    setDate(screen.getByLabelText("Transaction Date"), "2026-03-15");
    expect(screen.getByTestId("locked-month-warning")).toHaveTextContent(LOCKED);
    cleanup();

    // Fee transfer
    render(withTrustEnabled(<TrustBalanceCard clients={CLIENTS} slug="acme" showQuickActions />));
    await chooseSecond();
    fireEvent.click(screen.getByRole("button", { name: "Fee Transfer" }));
    setDate(screen.getByTestId("fee-transfer-date-input"), "2026-03-20");
    expect(screen.getByTestId("locked-month-warning")).toHaveTextContent(LOCKED);
  });

  it("when the accounts list fails, the balance stays and no posting is offered (679B)", () => {
    // The list names the account a dialog posts to: without it there is nothing to name, and the
    // failure must not blank the card
    mockSwr([], { accountsFail: true });

    render(withTrustEnabled(<TrustBalanceCard clients={CLIENTS} slug="acme" showQuickActions />));

    expect(screen.getByTestId("trust-balance-primary")).toHaveTextContent(/3[\s ,]751[,.]34/);
    expect(screen.queryByText("Unable to load trust balance")).toBeNull();
    for (const name of ["Record Deposit", "Record Payment", "Fee Transfer"]) {
      expect(screen.queryByRole("button", { name })).not.toBeInTheDocument();
    }
  });
});
