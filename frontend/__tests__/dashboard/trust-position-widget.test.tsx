import { describe, it, expect, vi, afterEach } from "vitest";
import { cleanup, render, screen } from "@testing-library/react";
import { TrustPositionWidget } from "@/components/dashboard/trust-position-widget";
import type { TrustAccountRef, TrustPositionResponse } from "@/lib/dashboard-types";

vi.mock("next/link", () => ({
  default: ({
    href,
    children,
    ...props
  }: {
    href: string;
    children: React.ReactNode;
    [key: string]: unknown;
  }) => (
    <a href={href} {...props}>
      {children}
    </a>
  ),
}));

const BALANCED: TrustPositionResponse = {
  trustAccountId: "ta1",
  accountName: "Trust account",
  bankName: "Standard Bank",
  cashbookBalance: 150000,
  clientLedgerTotal: 150000,
  creditorBreakdown: {
    clientLedgers: 150000,
    investmentCreditors: 0,
    fundInterestAndCharges: 0,
    unidentifiedDeposits: 0,
    otherNonClient: 0,
    interAccount: 0,
    total: 150000,
  },
  difference: 0,
  lastReconciliationPeriodEnd: "2026-09-30",
  lastReconciliationStatus: "COMPLETED",
  lastReconciliationBalanced: true,
  daysSinceReconciliation: 21,
  pendingApprovalCount: 2,
  accounts: [
    {
      id: "ta1",
      accountName: "Trust account",
      isPrimary: true,
      isDefault: true,
      accountType: "GENERAL",
      status: "ACTIVE",
      accountNumberLast4: "1234",
    },
  ],
  integrity: { balanced: true, flags: [] },
};

const SECOND: TrustAccountRef = {
  id: "ta2",
  accountName: "Second trust",
  isPrimary: false,
  isDefault: false,
  accountType: "SECTION_86",
  status: "ACTIVE",
  accountNumberLast4: "5678",
};

const INVESTMENT: TrustAccountRef = {
  ...SECOND,
  id: "ta3",
  accountName: "Investment trust",
  accountType: "INVESTMENT",
};

describe("TrustPositionWidget", () => {
  afterEach(() => cleanup());

  it("balanced: 'Balanced' badge, bank vs trust creditors, last reconciliation, pending approvals", () => {
    render(<TrustPositionWidget slug="acme" approvals={5} data={BALANCED} />);

    expect(screen.getByTestId("trust-position-widget")).toBeInTheDocument();
    expect(screen.getByText("Balanced")).toHaveAttribute("data-tone", "success");
    expect(screen.queryByText(/^Difference/)).not.toBeInTheDocument();
    expect(screen.getByText("Bank cashbook")).toBeInTheDocument();
    expect(screen.getByText("Trust creditors")).toBeInTheDocument();
    expect(screen.getByText(/Period to/)).toBeInTheDocument();
    // Every account's, not the default's (pendingApprovalCount 2)
    expect(screen.getByText("5")).toBeInTheDocument();
    expect(screen.queryByText("2")).not.toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Open reconciliation" })).toHaveAttribute(
      "href",
      `/org/acme/trust-accounting/reconciliation?account=${BALANCED.trustAccountId}`
    );
    expect(screen.queryByText(/1 of/)).not.toBeInTheDocument();
  });

  it("without its data, Open reconciliation opens on the default account (679B)", () => {
    render(<TrustPositionWidget slug="acme" approvals={5} data={null} />);
    expect(screen.getByRole("link", { name: "Open reconciliation" })).toHaveAttribute(
      "href",
      "/org/acme/trust-accounting/reconciliation"
    );
  });

  it("difference: 'Difference R x' badge carries the amount", () => {
    render(
      <TrustPositionWidget
        slug="acme"
        approvals={5}
        data={{
          ...BALANCED,
          clientLedgerTotal: 149000,
          creditorBreakdown: {
            ...BALANCED.creditorBreakdown,
            clientLedgers: 149000,
            total: 149000,
          },
          difference: 1000,
        }}
      />
    );

    const badge = screen.getByText(/^Difference/);
    expect(badge.textContent).toMatch(/R\s?1\s?000/);
    expect(badge).toHaveAttribute("data-tone", "warning");
    expect(screen.queryByText("Balanced")).not.toBeInTheDocument();
    expect(screen.getByTestId("trust-position-headline").textContent).toMatch(/1\s?000/);
  });

  it("compares the cashbook with every trust creditor (646D)", () => {
    render(
      <TrustPositionWidget
        slug="acme"
        approvals={5}
        data={{
          ...BALANCED,
          cashbookBalance: 150550,
          clientLedgerTotal: 150000,
          creditorBreakdown: {
            ...BALANCED.creditorBreakdown,
            fundInterestAndCharges: 250,
            unidentifiedDeposits: 300,
            total: 150550,
          },
          difference: 0,
        }}
      />
    );
    expect(screen.getByText("Balanced")).toBeInTheDocument();
    expect(screen.getByText("Trust creditors")).toBeInTheDocument();
    expect(screen.getByTestId("trust-position-creditors").textContent).toMatch(/150\s?550/);
    expect(screen.queryByText("Client ledgers")).not.toBeInTheDocument();
  });

  it("never reconciled: says so", () => {
    render(
      <TrustPositionWidget
        slug="acme"
        approvals={5}
        data={{
          ...BALANCED,
          lastReconciliationPeriodEnd: null,
          lastReconciliationStatus: null,
          lastReconciliationBalanced: null,
          daysSinceReconciliation: null,
        }}
      />
    );
    expect(screen.getByText("Never reconciled")).toBeInTheDocument();
  });

  it("names its account on a chip, with the bank beside it", () => {
    render(<TrustPositionWidget slug="acme" approvals={5} data={BALANCED} />);
    expect(screen.getByTestId("trust-account-chip")).toHaveTextContent(
      /^Trust account · ••••1234$/
    );
    expect(screen.getByText("Standard Bank")).toBeInTheDocument();
  });

  it("falls back to the account's name when its ref is missing", () => {
    render(<TrustPositionWidget slug="acme" approvals={5} data={{ ...BALANCED, accounts: [] }} />);
    expect(screen.getByTestId("trust-account-chip")).toHaveTextContent(/^Trust account$/);
  });

  it("more than one open banking account: counts them and links to the trust dashboard", () => {
    render(
      <TrustPositionWidget
        slug="acme"
        approvals={5}
        data={{ ...BALANCED, accounts: [...BALANCED.accounts, SECOND, INVESTMENT] }}
      />
    );
    const link = screen.getByRole("link", { name: "Open the trust dashboard to switch" });
    expect(link).toHaveAttribute("href", "/org/acme/trust-accounting?account=ta1");
    expect(link.closest("p")).toHaveTextContent(
      /^1 of 2 trust accounts · Open the trust dashboard to switch$/
    );
  });

  it("counts what awaits approval on every account and links to the list (680A, FD-8)", () => {
    render(<TrustPositionWidget slug="acme" approvals={5} data={BALANCED} />);
    const link = screen.getByRole("link", { name: "Awaiting approval (all accounts)" });
    expect(link).toHaveAttribute("href", "/org/acme/trust-accounting/approvals");
    expect(link.closest("dt")?.nextElementSibling).toHaveTextContent(/^5$/);
  });

  it.each([
    [0, "0"],
    [null, "—"],
  ])("a count of %s reads %s", (approvals, shown) => {
    render(<TrustPositionWidget slug="acme" approvals={approvals} data={BALANCED} />);
    const link = screen.getByRole("link", { name: "Awaiting approval (all accounts)" });
    expect(link.closest("dt")?.nextElementSibling).toHaveTextContent(new RegExp(`^${shown}$`));
  });

  it("one banking account beside an investment account: there is nothing to switch to", () => {
    render(
      <TrustPositionWidget
        slug="acme"
        approvals={5}
        data={{ ...BALANCED, accounts: [...BALANCED.accounts, INVESTMENT] }}
      />
    );
    expect(screen.queryByText(/trust accounts/)).not.toBeInTheDocument();
    expect(
      screen.queryByRole("link", { name: "Open the trust dashboard to switch" })
    ).not.toBeInTheDocument();
  });

  it("error: quiet error line", () => {
    render(<TrustPositionWidget slug="acme" approvals={5} data={null} />);
    expect(screen.getByText(/could not be loaded/)).toBeInTheDocument();
  });
});
