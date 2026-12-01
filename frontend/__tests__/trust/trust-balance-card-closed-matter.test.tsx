import React from "react";
import { describe, it, expect, vi, afterEach, beforeEach } from "vitest";
import { cleanup, render, screen, within } from "@testing-library/react";

// --- Mocks (before component imports) ---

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
  usePathname: () => "/org/acme/matters/proj-1",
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
import type { MatterStatus } from "@/lib/types";
import { A, B, trustAccount } from "../helpers/trust-accounts";
import { balancesOf, clientBalances, matterBalance } from "../helpers/trust-balances";

afterEach(() => cleanup());
beforeEach(() => vi.clearAllMocks());

function mockSwr(accounts = [trustAccount("acc-1", { isPrimary: true, isDefault: true })]) {
  vi.mocked(useSWR).mockImplementation(((key: string | null) => {
    const ok = (data: unknown) => ({
      data,
      error: undefined,
      isLoading: false,
      mutate: vi.fn(),
      isValidating: false,
    });
    if (key && key.startsWith("trust-accounts-")) {
      return ok(accounts);
    }
    if (key && key.startsWith("client-trust-balances-")) {
      return ok(balancesOf(clientBalances("cust-1")));
    }
    if (key && key.startsWith("matter-trust-balance-")) {
      return ok(matterBalance("proj-1", []));
    }
    return ok(undefined);
  }) as typeof useSWR);
}

function renderCard(projectStatus: MatterStatus | undefined, showQuickActions = true) {
  return render(
    <OrgProfileProvider
      verticalProfile="legal-za"
      enabledModules={["trust_accounting"]}
      terminologyNamespace={null}
    >
      <TrustBalanceCard
        clients={[{ id: "cust-1", name: "Moroka Holdings" }]}
        projectId="proj-1"
        slug="acme"
        showQuickActions={showQuickActions}
        projectStatus={projectStatus}
      />
    </OrgProfileProvider>
  );
}

const QUICK_ACTIONS = ["Record Deposit", "Record Payment", "Fee Transfer"];

describe("TrustBalanceCard — a closed matter takes no trust money (founder ruling 2026-11-29)", () => {
  it("CLOSED: no quick actions, a note says how to unlock it, the balance still shows", () => {
    mockSwr();
    renderCard("CLOSED");

    for (const action of QUICK_ACTIONS) {
      expect(screen.queryByRole("button", { name: action })).toBeNull();
    }
    const note = screen.getByTestId("trust-matter-closed-note");
    expect(
      within(note).getByText("This matter is closed. Reopen it to post trust money to it.")
    ).toBeInTheDocument();
    expect(screen.getByTestId("trust-balance-primary")).toBeInTheDocument();
  });

  it("ARCHIVED: no quick actions, the note says to restore it", () => {
    mockSwr();
    renderCard("ARCHIVED");

    for (const action of QUICK_ACTIONS) {
      expect(screen.queryByRole("button", { name: action })).toBeNull();
    }
    expect(
      within(screen.getByTestId("trust-matter-closed-note")).getByText(
        "This matter is archived. Restore it to post trust money to it."
      )
    ).toBeInTheDocument();
  });

  it.each<MatterStatus>(["CLOSED", "ARCHIVED"])(
    "%s: with two open accounts no account is asked for either (681A)",
    (status) => {
      mockSwr([A, B]);
      renderCard(status);

      expect(screen.getByTestId("trust-matter-closed-note")).toBeInTheDocument();
      expect(screen.queryByTestId("trust-tab-account-chooser")).toBeNull();
      cleanup();
      // ... and it is on the same matter while it is open
      renderCard("ACTIVE");
      expect(screen.getByTestId("trust-tab-account-chooser")).toBeInTheDocument();
    }
  );

  it("the note shows to a member without the quick actions too", () => {
    mockSwr();
    renderCard("CLOSED", false);

    expect(screen.getByTestId("trust-matter-closed-note")).toBeInTheDocument();
  });

  it.each<MatterStatus | undefined>(["ACTIVE", "COMPLETED", undefined])(
    "%s: the quick actions show and there is no note",
    (status) => {
      mockSwr();
      renderCard(status);

      for (const action of QUICK_ACTIONS) {
        expect(screen.getByRole("button", { name: action })).toBeInTheDocument();
      }
      expect(screen.queryByTestId("trust-matter-closed-note")).toBeNull();
    }
  );
});
