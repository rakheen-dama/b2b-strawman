import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { act, cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";

// Phase 95 681A (FD-5, HB-2, X1): with two or more open banking accounts the Trust tab asks which
// account a posting is for, and its three dialogs name and post to the one chosen.

vi.mock("server-only", () => ({}));
vi.mock("swr", async () => (await import("../helpers/trust-card")).swrMock);
vi.mock("sonner", () => ({ toast: { success: vi.fn(), error: vi.fn() } }));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: vi.fn(), refresh: vi.fn(), replace: vi.fn() }),
  usePathname: () => "/org/acme/matters/matter-1",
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
const transactions = vi.hoisted(() => ({
  recordDeposit: vi.fn(),
  recordPayment: vi.fn(),
  recordFeeTransfer: vi.fn(),
}));
vi.mock("@/app/(app)/org/[slug]/trust-accounting/transactions/actions", () => transactions);
vi.mock("@/app/(app)/org/[slug]/clients/[id]/actions", () => ({
  fetchCustomerProjects: vi.fn().mockResolvedValue([]),
}));

import { TrustBalanceCard } from "@/components/trust/TrustBalanceCard";
import { A, B, I, S, X } from "../helpers/trust-accounts";
import {
  balancesOf,
  clientBalances,
  clientRow,
  matterBalance,
  matterRow,
} from "../helpers/trust-balances";
import { asMember, cardReads, resetCardReads } from "../helpers/trust-card";
import type { ClientAccountBalance } from "@/lib/types/trust";

const CLIENT = { id: "550e8400-e29b-41d4-a716-446655440000", name: "Sipho Dlamini" };
const MATTER = "770e8400-e29b-41d4-a716-446655440002";
const FEE_NOTE = "770e8400-e29b-41d4-a716-446655440003";

const clientCard = (capabilities?: string[]) =>
  asMember(<TrustBalanceCard clients={[CLIENT]} slug="acme" showQuickActions />, capabilities);
const matterCard = () =>
  asMember(<TrustBalanceCard clients={[CLIENT]} projectId={MATTER} slug="acme" showQuickActions />);

function held(...rows: ClientAccountBalance[]) {
  cardReads.answers.balances = balancesOf(clientBalances(CLIENT.id, rows));
}

const chooser = () => screen.getByTestId("trust-tab-account-chooser");

async function choose(option: RegExp) {
  const user = userEvent.setup();
  await user.click(chooser());
  await user.click(await screen.findByRole("option", { name: option }));
}

async function open(button: string) {
  fireEvent.click(screen.getByRole("button", { name: button }));
  return screen.findByRole("dialog");
}

beforeEach(() => {
  resetCardReads();
  cardReads.answers.accounts = [A, B, S, I, X];
  held();
});
afterEach(() => {
  cleanup();
  vi.clearAllMocks();
});

describe("which accounts are offered", () => {
  it("the open banking accounts, by label: no investment account, no closed one", async () => {
    render(clientCard());
    const user = userEvent.setup();
    await user.click(chooser());

    const options = (await screen.findAllByRole("option")).map((o) => o.textContent);
    expect(options).toHaveLength(3);
    expect(options[0]).toContain("Main Trust · ••••7890");
    expect(options[1]).toContain("Second Trust · ••••2222");
    expect(options[2]).toContain("Section Trust · ••••3333");
    expect(document.body.innerHTML).not.toContain(B.accountNumber);
  });

  it("is labelled, and says what it is for", () => {
    render(clientCard());

    const trigger = screen.getByLabelText("Trust account");
    expect(trigger).toBe(chooser());
    const help = screen.getByText("Choose the account the money goes into or comes out of.");
    expect(help.id).not.toBe("");
    expect(trigger).toHaveAttribute("aria-describedby", help.id);
  });

  it("one open banking account is used without asking", async () => {
    cardReads.answers.accounts = [B, I, X].map((a) => ({ ...a, isDefault: a.id === B.id }));
    render(clientCard());

    expect(screen.queryByTestId("trust-tab-account-chooser")).toBeNull();
    expect(screen.queryByText(/Choose the account/)).toBeNull();
    expect(await open("Record Deposit")).toHaveTextContent("Into: Second Trust · ••••2222");
  });

  it("no open banking account, or no default one: nothing is offered", () => {
    for (const accounts of [
      [I, X],
      [{ ...A, isDefault: false }, B],
    ]) {
      cardReads.answers.accounts = accounts;
      render(clientCard());
      expect(screen.queryByTestId("trust-tab-account-chooser")).toBeNull();
      expect(screen.queryByRole("button", { name: "Record Deposit" })).toBeNull();
      cleanup();
    }
  });

  it("without MANAGE_TRUST: the figures, no chooser and no buttons (A-10)", () => {
    held(clientRow(A, 10), clientRow(B, 20));
    render(clientCard(["VIEW_TRUST"]));

    expect(screen.getByTestId("trust-balance-primary")).toBeInTheDocument();
    expect(screen.getByTestId("trust-account-rows")).toBeInTheDocument();
    expect(screen.queryByTestId("trust-tab-account-chooser")).toBeNull();
    for (const name of ["Record Deposit", "Record Payment", "Fee Transfer"]) {
      expect(screen.queryByRole("button", { name })).toBeNull();
    }
  });
});

describe("the account chosen at first (A-11)", () => {
  it.each([
    ["the one holding most", [clientRow(A, 10), clientRow(B, 20)], "Second Trust"],
    ["invested money counts", [clientRow(A, 10), clientRow(S, 0, 50)], "Section Trust"],
    ["a tie: the default", [clientRow(B, 20), clientRow(S, 20)], "Main Trust"],
    ["nothing held: the default", [], "Main Trust"],
    ["only on an account that takes no postings: the default", [clientRow(X, 9)], "Main Trust"],
  ])("%s", (_, rows, name) => {
    held(...rows);
    render(clientCard());
    expect(chooser()).toHaveTextContent(name);
  });

  it("on a matter: the one holding most for the matter, not for the client", () => {
    held(clientRow(A, 900), clientRow(B, 20));
    cardReads.answers.matter = matterBalance(MATTER, [matterRow(B, CLIENT, 20)]);
    render(matterCard());
    expect(chooser()).toHaveTextContent("Second Trust");
  });
});

describe("the account chosen is the one posted to (HB-2)", () => {
  it.each([
    ["Record Deposit", "Into", transactions.recordDeposit, "e.g. DEP/2026/001"],
    ["Record Payment", "From", transactions.recordPayment, "e.g. PAY/2026/001"],
    ["Fee Transfer", "From", transactions.recordFeeTransfer, "e.g. FEE/2026/001"],
  ])("%s", async (button, word, action, reference) => {
    action.mockResolvedValue({ success: true });
    cardReads.answers.matter = matterBalance(MATTER, [matterRow(A, CLIENT, 100)]);
    render(matterCard());
    await choose(/Second Trust/);

    const dialog = within(await open(button));
    expect(dialog.getByTestId("dialog-account-line")).toHaveTextContent(
      `${word}: Second Trust · ••••2222`
    );
    const type = (placeholder: string, value: string) =>
      fireEvent.change(dialog.getByPlaceholderText(placeholder), { target: { value } });
    if (button === "Fee Transfer") {
      type("Client UUID", CLIENT.id);
      type("Fee note UUID", FEE_NOTE);
    }
    type(reference, "REF-1");
    type("0.00", "100");
    fireEvent.submit(dialog.getByLabelText("Amount").closest("form")!);

    await waitFor(() => expect(action).toHaveBeenCalledTimes(1));
    expect(action.mock.calls[0][0]).toBe("acc-b");
    await waitFor(() => expect(cardReads.mutate).toHaveBeenCalledTimes(3));
    expect(cardReads.mutate.mock.calls.map(([key]) => key).sort()).toEqual([
      `client-trust-balances-acme-${CLIENT.id}`,
      `matter-trust-balance-acme-${MATTER}`,
      "trust-accounts-acme",
    ]);
  });

  it("a client's one ledger card is read again too", async () => {
    transactions.recordFeeTransfer.mockResolvedValue({ success: true });
    held(clientRow(A, 100));
    render(clientCard());
    const dialog = within(await open("Fee Transfer"));
    const type = (placeholder: string, value: string) =>
      fireEvent.change(dialog.getByPlaceholderText(placeholder), { target: { value } });
    type("Client UUID", CLIENT.id);
    type("Fee note UUID", FEE_NOTE);
    type("e.g. FEE/2026/001", "REF-1");
    type("0.00", "100");
    fireEvent.submit(dialog.getByLabelText("Amount").closest("form")!);

    await waitFor(() => expect(cardReads.mutate).toHaveBeenCalledTimes(3));
    expect(cardReads.mutate.mock.calls.map(([key]) => key).sort()).toEqual([
      `client-trust-balances-acme-${CLIENT.id}`,
      "trust-accounts-acme",
      `trust-ledger-acme-acc-a-${CLIENT.id}`,
    ]);
  });
});

describe("after a revalidation", () => {
  it("a default that moves closes an open dialog (D-83); one that stays keeps it", async () => {
    held(clientRow(A, 100), clientRow(B, 20));
    const { rerender } = render(clientCard());
    expect(await open("Record Deposit")).toHaveTextContent("Into: Main Trust");

    held(clientRow(A, 70), clientRow(B, 60));
    await act(async () => rerender(clientCard()));
    expect(screen.getByRole("dialog")).toHaveTextContent("Into: Main Trust");

    held(clientRow(A, 70), clientRow(B, 90));
    await act(async () => rerender(clientCard()));
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
    expect(chooser()).toHaveTextContent("Second Trust");
  });

  it("an explicit choice stands when the default moves", async () => {
    held(clientRow(A, 100));
    const { rerender } = render(clientCard());
    await choose(/Section Trust/);

    held(clientRow(A, 1), clientRow(B, 90));
    await act(async () => rerender(clientCard()));
    expect(chooser()).toHaveTextContent("Section Trust");
    expect(await open("Record Payment")).toHaveTextContent("From: Section Trust · ••••3333");
  });

  it("a chosen account that closes gives way to the default, closing its dialog", async () => {
    const { rerender } = render(clientCard());
    await choose(/Second Trust/);
    expect(await open("Record Deposit")).toHaveTextContent("Into: Second Trust");

    cardReads.answers.accounts = [A, S, { ...B, status: "CLOSED" }];
    await act(async () => rerender(clientCard()));
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
    expect(chooser()).toHaveTextContent("Main Trust");
  });
});
