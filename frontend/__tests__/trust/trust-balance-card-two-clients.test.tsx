import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { cleanup, fireEvent, render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";

// Phase 95 681A (§20.5.2, HB-9): a matter's Trust tab covers every client on the matter; its rows
// are account × client and sum to the matter balance. HB-13: a closed matter offers nothing.

vi.mock("server-only", () => ({}));
vi.mock("swr", async () => (await import("../helpers/trust-card")).swrMock);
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
vi.mock("@/app/(app)/org/[slug]/trust-accounting/transactions/actions", () => ({
  recordDeposit: vi.fn(),
  recordPayment: vi.fn(),
  recordFeeTransfer: vi.fn(),
}));
vi.mock("@/app/(app)/org/[slug]/clients/[id]/actions", () => ({
  fetchCustomerProjects: vi.fn().mockResolvedValue([]),
}));

import { TrustBalanceCard } from "@/components/trust/TrustBalanceCard";
import { A, B, S } from "../helpers/trust-accounts";
import {
  balancesOf,
  clientBalances,
  clientRow,
  matterBalance,
  matterRow,
  rand,
} from "../helpers/trust-balances";
import { asMember, cardReads, requestedKeys, resetCardReads } from "../helpers/trust-card";
import type { MatterAccountBalance, MatterStatus } from "@/lib/types";

const DLAMINI = { id: "client-1", name: "Dlamini Holdings" };
const NKOSI = { id: "client-2", name: "Nkosi Trading" };
const FORMER = { id: "client-9", name: "Former Client" };

function renderMatter({
  clients = [DLAMINI, NKOSI],
  projectStatus = "ACTIVE" as MatterStatus,
  rows = [matterRow(A, DLAMINI, 100), matterRow(A, NKOSI, 5), matterRow(B, NKOSI, 30, 10)],
}: {
  clients?: { id: string; name: string }[];
  projectStatus?: MatterStatus;
  rows?: MatterAccountBalance[];
} = {}) {
  cardReads.answers.matter = matterBalance("matter-1", rows);
  return render(
    asMember(
      <TrustBalanceCard
        clients={clients}
        projectId="matter-1"
        slug="acme"
        showQuickActions
        projectStatus={projectStatus}
      />
    )
  );
}

const row = (account: string, client: string) =>
  within(screen.getByTestId(`trust-account-row-${account}-${client}`));

async function pick(testId: string, option: string) {
  const user = userEvent.setup();
  await user.click(screen.getByTestId(testId));
  await user.click(await screen.findByRole("option", { name: new RegExp(option) }));
}

beforeEach(() => {
  resetCardReads();
  cardReads.answers.accounts = [A, B, S];
  cardReads.answers.balances = balancesOf(
    clientBalances(DLAMINI.id, [clientRow(A, 900)]),
    clientBalances(NKOSI.id, [clientRow(A, 5), clientRow(B, 60, 10)])
  );
});
afterEach(() => {
  cleanup();
  vi.clearAllMocks();
});

describe("TrustBalanceCard: a matter with two clients (681A)", () => {
  it("lists account × client with names; the rows sum to the headline", () => {
    renderMatter();

    // 100 + 5 + (30 + 10)
    expect(screen.getByTestId("trust-balance-primary")).toHaveTextContent(rand(145));
    expect(screen.getByTestId("trust-account-rows").children).toHaveLength(3);
    const nkosiOnB = row("acc-b", "client-2");
    expect(nkosiOnB.getByText("Second Trust · ••••2222")).toBeInTheDocument();
    expect(nkosiOnB.getByText("Nkosi Trading")).toBeInTheDocument();
    for (const amount of [30, 10, 40]) {
      expect(nkosiOnB.getByText(rand(amount))).toBeInTheDocument();
    }
    expect(row("acc-a", "client-1").getByText("Dlamini Holdings")).toBeInTheDocument();
  });

  it("a row's ledger link is that client's, on that account", () => {
    renderMatter();

    expect(
      screen.getByRole("link", { name: "View ledger, Nkosi Trading, Main Trust · ••••7890" })
    ).toHaveAttribute("href", "/org/acme/trust-accounting/client-ledgers/client-2?account=acc-a");
  });

  it("a line per client: everything held for that client, across all matters", () => {
    renderMatter();

    const texts = screen
      .getAllByTestId("trust-balance-client-line")
      .map((line) => line.textContent?.replace(/\s/g, " "));
    expect(texts).toEqual([
      `Dlamini Holdings — trust balance across all matters: ${rand(900)}`,
      `Nkosi Trading — trust balance across all matters: ${rand(75)}`,
    ]);
  });

  it("both clients are read in one call, and no ledger card is", () => {
    renderMatter();

    expect(requestedKeys().sort()).toEqual([
      "client-trust-balances-acme-client-1,client-2",
      "matter-trust-balance-acme-matter-1",
      "trust-accounts-acme",
    ]);
  });

  it.each(["absent", "error"])("one client's read is %s: only its line is missing", (state) => {
    cardReads.answers.balances = {
      ...(cardReads.answers.balances as object),
      [DLAMINI.id]: { state },
    };
    renderMatter();

    expect(screen.getByTestId("trust-balance-client-line")).toHaveTextContent("Nkosi Trading");
    expect(screen.getByTestId("trust-balance-primary")).toHaveTextContent(rand(145));
    expect(screen.getByRole("button", { name: "Record Deposit" })).toBeInTheDocument();
  });

  it("does not wait for the clients' lines", () => {
    cardReads.loading = ["balances"];
    renderMatter();

    expect(screen.getByTestId("trust-balance-primary")).toHaveTextContent(rand(145));
    expect(screen.queryByTestId("trust-balance-client-line")).toBeNull();
  });

  it("the client chosen is the dialog's, and its own accounts decide the default", async () => {
    renderMatter();

    const label = screen.getByLabelText("Client");
    expect(label).toBe(screen.getByTestId("trust-tab-client-chooser"));
    expect(label).toHaveTextContent("Dlamini Holdings");
    expect(screen.getByTestId("trust-tab-account-chooser")).toHaveTextContent("Main Trust");

    await pick("trust-tab-client-chooser", "Nkosi Trading");
    expect(screen.getByTestId("trust-tab-account-chooser")).toHaveTextContent("Second Trust");
    fireEvent.click(screen.getByRole("button", { name: "Record Deposit" }));
    const dialog = await screen.findByRole("dialog");
    expect(dialog).toHaveTextContent("Into: Second Trust · ••••2222");
    expect(dialog).toHaveTextContent("Nkosi Trading");
    expect(dialog).not.toHaveTextContent("Dlamini Holdings");
  });

  it("the client chosen is the dialog's on the same account too", async () => {
    renderMatter({ rows: [matterRow(A, DLAMINI, 100), matterRow(A, NKOSI, 5)] });

    await pick("trust-tab-client-chooser", "Nkosi Trading");
    fireEvent.click(screen.getByRole("button", { name: "Record Payment" }));
    const dialog = await screen.findByRole("dialog");
    expect(dialog).toHaveTextContent("From: Main Trust · ••••7890");
    expect(dialog).toHaveTextContent("Nkosi Trading");
  });

  it("another client drops the account chosen for the one before", async () => {
    renderMatter();
    await pick("trust-tab-account-chooser", "Section Trust");
    expect(screen.getByTestId("trust-tab-account-chooser")).toHaveTextContent("Section Trust");

    await pick("trust-tab-client-chooser", "Nkosi Trading");
    expect(screen.getByTestId("trust-tab-account-chooser")).toHaveTextContent("Second Trust");
    await pick("trust-tab-client-chooser", "Dlamini Holdings");
    expect(screen.getByTestId("trust-tab-account-chooser")).toHaveTextContent("Main Trust");
  });

  it("one client: no client chooser, and the rows do not repeat the client", () => {
    renderMatter({ clients: [DLAMINI], rows: [matterRow(A, DLAMINI, 100)] });

    expect(screen.queryByTestId("trust-tab-client-chooser")).toBeNull();
    expect(row("acc-a", "client-1").queryByText("Dlamini Holdings")).toBeNull();
    expect(
      screen.getByRole("link", { name: "View ledger, Main Trust · ••••7890" })
    ).toBeInTheDocument();
  });

  it("money of a client no longer on the matter is listed by name and not offered", async () => {
    renderMatter({ rows: [matterRow(A, DLAMINI, 100), matterRow(A, FORMER, 7)] });
    expect(row("acc-a", "client-9").getByText("Former Client")).toBeInTheDocument();

    const user = userEvent.setup();
    await user.click(screen.getByTestId("trust-tab-client-chooser"));
    const options = (await screen.findAllByRole("option")).map((o) => o.textContent);
    expect(options).toEqual(["Dlamini Holdings", "Nkosi Trading"]);
  });

  it("a former client's money is named on a matter with one client too", () => {
    renderMatter({ clients: [DLAMINI], rows: [matterRow(A, FORMER, 7)] });
    expect(row("acc-a", "client-9").getByText("Former Client")).toBeInTheDocument();
  });

  it.each<[MatterStatus, RegExp]>([
    ["CLOSED", /This matter is closed\. Reopen it/],
    ["ARCHIVED", /This matter is archived\. Restore it/],
  ])("%s: the rows and the note, no chooser, no buttons (HB-13)", (projectStatus, note) => {
    renderMatter({ projectStatus });

    expect(screen.getByTestId("trust-account-rows").children).toHaveLength(3);
    expect(screen.getByTestId("trust-matter-closed-note")).toHaveTextContent(note);
    expect(screen.queryByTestId("trust-tab-client-chooser")).toBeNull();
    expect(screen.queryByTestId("trust-tab-account-chooser")).toBeNull();
    for (const name of ["Record Deposit", "Record Payment", "Fee Transfer"]) {
      expect(screen.queryByRole("button", { name })).toBeNull();
    }
  });
});
