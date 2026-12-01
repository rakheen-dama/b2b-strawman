import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { cleanup, render, screen, within } from "@testing-library/react";

// Phase 95 681A (ADR-406, FD-2): a client's Trust tab is what is held for the client on every
// account, general and section 86(4) invested, one row per account.

vi.mock("server-only", () => ({}));
vi.mock("swr", async () => (await import("../helpers/trust-card")).swrMock);
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: vi.fn(), refresh: vi.fn(), replace: vi.fn() }),
  usePathname: () => "/org/acme/clients/client-1",
  useSearchParams: () => new URLSearchParams(),
}));
vi.mock("@/app/(app)/org/[slug]/trust-accounting/actions", () => ({
  fetchTrustAccounts: vi.fn(),
  fetchMatterTrustBalance: vi.fn(),
}));
vi.mock("@/app/(app)/org/[slug]/trust-accounting/client-ledgers/actions", () => ({
  fetchClientLedger: vi.fn(),
  fetchClientTrustBalances: vi.fn(),
  fetchClientsTrustBalances: vi.fn(),
}));
vi.mock("@/app/(app)/org/[slug]/trust-accounting/transactions/actions", () => ({
  recordDeposit: vi.fn(),
  recordPayment: vi.fn(),
  recordFeeTransfer: vi.fn(),
}));
vi.mock("@/app/(app)/org/[slug]/clients/[id]/actions", () => ({
  fetchCustomerProjects: vi.fn().mockResolvedValue([]),
}));

import { TrustBalanceCard } from "@/components/trust/TrustBalanceCard";
import { A, B, I, X, trustAccount } from "../helpers/trust-accounts";
import { balancesOf, clientBalances, clientRow, rand } from "../helpers/trust-balances";
import { inZone } from "../helpers/time-zone";
import { asMember, cardReads, requestedKeys, resetCardReads } from "../helpers/trust-card";
import type { ClientAccountBalance } from "@/lib/types/trust";

const CLIENT = { id: "client-1", name: "Dlamini Holdings" };
const LEDGER = {
  clientName: CLIENT.name,
  balance: 100,
  totalDeposits: 100,
  totalPayments: 0,
  totalFeeTransfers: 0,
  totalRefunds: 0,
  totalTransfersIn: 0,
  totalTransfersOut: 0,
  totalInvestmentPlacements: 0,
  totalInvestmentReturns: 0,
  investedBalance: 0,
};

function show(...rows: ClientAccountBalance[]) {
  cardReads.answers.balances = balancesOf(clientBalances(CLIENT.id, rows));
  return renderCard();
}

function renderCard() {
  return render(asMember(<TrustBalanceCard clients={[CLIENT]} slug="acme" showQuickActions />));
}

const row = (accountId: string) => within(screen.getByTestId(`trust-account-row-${accountId}`));

/** A row's lines, as "term amount". */
function lines(accountId: string): string[] {
  return row(accountId)
    .getAllByRole("term")
    .map((term) => `${term.textContent} ${term.nextElementSibling?.textContent}`)
    .map((line) => line.replace(/\s/g, " "));
}

const ACTIONS = ["Record Deposit", "Record Payment", "Fee Transfer"];
function expectNoActions() {
  for (const name of ACTIONS) {
    expect(screen.queryByRole("button", { name })).toBeNull();
  }
}

beforeEach(() => {
  resetCardReads();
  cardReads.answers.accounts = [A, B, I];
  cardReads.answers.ledger = LEDGER;
});
afterEach(() => {
  cleanup();
  vi.unstubAllEnvs();
});

describe("TrustBalanceCard: a client across accounts (681A)", () => {
  it("the headline is everything held, with a row per account", () => {
    show(clientRow(A, 42000, 100000, "2026-11-20"), clientRow(B, 7500, 0, "2026-11-27"));

    const figure = screen.getByTestId("trust-balance-primary");
    expect(figure).toHaveTextContent(rand(149500));
    expect(figure.previousElementSibling).toHaveTextContent(/^Total held in trust$/);
    expect(screen.getByText("Funds Held")).toBeInTheDocument();

    expect(row("acc-a").getByText("Main Trust · ••••7890")).toBeInTheDocument();
    expect(lines("acc-a")).toEqual([
      `General balance ${rand(42000)}`,
      `Invested (section 86(4)) ${rand(100000)}`,
      `Total held in trust ${rand(142000)}`,
    ]);
    expect(row("acc-b").getByText("Second Trust · ••••2222")).toBeInTheDocument();
    expect(lines("acc-b")).toEqual([
      `General balance ${rand(7500)}`,
      `Total held in trust ${rand(7500)}`,
    ]);
    expect(screen.getByTestId("trust-account-rows").children).toHaveLength(2);
    // The client is the page's: no row repeats it
    expect(screen.queryByText(CLIENT.name)).toBeNull();
  });

  it("View ledger opens the client's ledger on that row's account", () => {
    show(clientRow(A, 42000), clientRow(B, 7500));

    const link = row("acc-b").getByRole("link", {
      name: "View ledger, Second Trust · ••••2222",
    });
    expect(link).toHaveTextContent(/^View ledger$/);
    expect(link).toHaveAttribute(
      "href",
      "/org/acme/trust-accounting/client-ledgers/client-1?account=acc-b"
    );
    expect(row("acc-a").getByRole("link")).toHaveAttribute(
      "href",
      "/org/acme/trust-accounting/client-ledgers/client-1?account=acc-a"
    );
  });

  it("a closed account's row says Closed and still counts", () => {
    show(clientRow(A, 10), clientRow(X, 0));

    expect(row("acc-x").getByText("Closed")).toBeInTheDocument();
    expect(row("acc-a").queryByText("Closed")).toBeNull();
    expect(lines("acc-x")).toEqual([
      `General balance ${rand(0)}`,
      `Total held in trust ${rand(0)}`,
    ]);
  });

  it("money on an investment account itself is listed, without a ledger link (A-8)", () => {
    show(clientRow(A, 10), clientRow(I, 5));

    expect(lines("acc-i")).toContain(`Total held in trust ${rand(5)}`);
    expect(row("acc-i").queryByRole("link")).toBeNull();
  });

  it("no full account number reaches the page", () => {
    const { container } = show(clientRow(A, 42000), clientRow(B, 7500), clientRow(X, 0));

    for (const account of [A, B, I, X]) {
      expect(container.innerHTML).not.toContain(account.accountNumber);
    }
  });

  it("one account: its ledger card's totals stay (G89-F13)", () => {
    show(clientRow(B, 100));

    expect(screen.getByTestId("ledger-totals-breakdown")).toBeInTheDocument();
    expect(requestedKeys()).toContain("trust-ledger-acme-acc-b-client-1");
  });

  it("one account: a failed card read drops only the totals", () => {
    cardReads.failing = ["ledger"];
    show(clientRow(B, 100));

    expect(screen.queryByTestId("ledger-totals-breakdown")).toBeNull();
    expect(screen.getByTestId("trust-balance-primary")).toHaveTextContent(rand(100));
    expect(screen.getByRole("button", { name: "Record Deposit" })).toBeInTheDocument();
  });

  it("two accounts: no account's totals are shown, and no card is read", () => {
    show(clientRow(A, 100), clientRow(B, 0));

    expect(screen.queryByTestId("ledger-totals-breakdown")).toBeNull();
    expect(requestedKeys()).toEqual(["trust-accounts-acme", "client-trust-balances-acme-client-1"]);
  });

  it("Last transaction is the latest of the rows", () => {
    show(
      clientRow(A, 1, 0, "2026-11-20"),
      clientRow(B, 1, 0, "2026-11-27"),
      clientRow(X, 0, 0, null)
    );

    expect(screen.getByText(/Last transaction/)).toHaveTextContent(
      new Date("2026-11-27").toLocaleDateString("en-ZA")
    );
  });

  it("Last transaction is the stored date west of UTC too", () => {
    inZone("America/New_York");
    show(clientRow(A, 1, 0, "2026-11-27"));

    expect(screen.getByText(/Last transaction/)).toHaveTextContent(
      /^Last transaction: 2026\/11\/27$/
    );
  });

  it("nothing held: R 0,00, No Funds, no rows, and posting is offered", () => {
    show();

    expect(screen.getByTestId("trust-balance-primary")).toHaveTextContent(rand(0));
    expect(screen.getByText("No Funds")).toBeInTheDocument();
    expect(screen.queryByTestId("trust-account-rows")).toBeNull();
    expect(screen.queryByText(/Last transaction/)).toBeNull();
    expect(screen.getByRole("button", { name: "Record Deposit" })).toBeInTheDocument();
  });

  it("overdrawn", () => {
    show(clientRow(A, -5));

    expect(screen.getByText("Overdrawn")).toBeInTheDocument();
  });

  it("no open account and nothing ever held: the firm has no trust account", () => {
    cardReads.answers.accounts = [];
    show();

    expect(screen.getByText(/No trust account configured/)).toBeInTheDocument();
    expect(screen.queryByTestId("trust-balance-primary")).toBeNull();
  });

  it("every account closed: the rows stay, nothing is offered", () => {
    cardReads.answers.accounts = [];
    show(clientRow(X, 0));

    expect(screen.queryByText(/No trust account configured/)).toBeNull();
    expect(row("acc-x").getByText("Closed")).toBeInTheDocument();
    expectNoActions();
  });

  it.each(["absent", "error"])("the read answers %s: unable to load, no actions", (state) => {
    cardReads.answers.balances = { [CLIENT.id]: { state } };
    renderCard();

    expect(screen.getByText("Unable to load trust balance")).toBeInTheDocument();
    expect(screen.queryByTestId("trust-balance-primary")).toBeNull();
    expectNoActions();
  });

  it("the read throws: unable to load, no actions", () => {
    cardReads.failing = ["balances"];
    renderCard();

    expect(screen.getByText("Unable to load trust balance")).toBeInTheDocument();
    expectNoActions();
  });

  it("the accounts read fails: the balance stays, nothing is offered", () => {
    cardReads.failing = ["accounts"];
    show(clientRow(A, 42));

    expect(screen.getByTestId("trust-balance-primary")).toHaveTextContent(rand(42));
    expectNoActions();
  });

  it("the accounts read fails with nothing held: no claim that the firm has no account", () => {
    cardReads.failing = ["accounts"];
    show();

    expect(screen.queryByText(/No trust account configured/)).toBeNull();
    expect(screen.getByTestId("trust-balance-primary")).toHaveTextContent(rand(0));
  });

  it("waits for the balances before it shows a figure", () => {
    cardReads.loading = ["balances"];
    renderCard();

    expect(screen.getByText("Loading trust balance...")).toBeInTheDocument();
    expect(screen.queryByText("No Funds")).toBeNull();
  });

  it("an account whose number is too short to mask is named alone", () => {
    const short = trustAccount("acc-short", { accountName: "Short", accountNumberLast4: null });
    cardReads.answers.accounts = [A, short];
    show(clientRow(A, 1), clientRow(short, 1));

    expect(row("acc-short").getByText("Short")).toBeInTheDocument();
    expect(row("acc-short").getByRole("link", { name: "View ledger, Short" })).toBeVisible();
  });
});
