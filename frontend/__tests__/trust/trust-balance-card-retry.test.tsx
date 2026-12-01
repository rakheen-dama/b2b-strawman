import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { act, cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { SWRConfig } from "swr";

// Phase 95 681A, OBS F-6: a failed balances read is an answer, not a throw, so SWR would not retry
// it. On a client's tab the card throws it; a matter keeps the lines that were read. Real SWR.

vi.mock("server-only", () => ({}));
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

import {
  fetchMatterTrustBalance,
  fetchTrustAccounts,
} from "@/app/(app)/org/[slug]/trust-accounting/actions";
import { fetchClientsTrustBalances } from "@/app/(app)/org/[slug]/trust-accounting/client-ledgers/actions";
import { TrustBalanceCard } from "@/components/trust/TrustBalanceCard";
import { A, B } from "../helpers/trust-accounts";
import {
  balancesOf,
  clientBalances,
  clientRow,
  matterBalance,
  matterRow,
  rand,
} from "../helpers/trust-balances";
import { asMember } from "../helpers/trust-card";

const DLAMINI = { id: "client-1", name: "Dlamini Holdings" };
const NKOSI = { id: "client-2", name: "Nkosi Trading" };
const UNABLE = "Unable to load trust balance";
const FAILED = { [DLAMINI.id]: { state: "error" as const } };
const HELD = balancesOf(clientBalances(DLAMINI.id, [clientRow(A, 100), clientRow(B, 50)]));

const balancesRead = vi.mocked(fetchClientsTrustBalances);

function renderCard(props: { clients?: (typeof DLAMINI)[]; projectId?: string } = {}) {
  return render(
    <SWRConfig
      value={{
        provider: () => new Map(),
        dedupingInterval: 0,
        errorRetryInterval: 5,
        focusThrottleInterval: 0,
      }}
    >
      {asMember(<TrustBalanceCard clients={[DLAMINI]} slug="acme" {...props} />)}
    </SWRConfig>
  );
}

/** Longer than the first retry takes (at most 15 ms). */
const pastTheRetry = () => act(() => new Promise((done) => setTimeout(done, 100)));

beforeEach(() => {
  balancesRead.mockReset();
  vi.mocked(fetchTrustAccounts).mockResolvedValue([A, B]);
});
afterEach(() => cleanup());

describe("TrustBalanceCard: a failed balances read (681A, OBS F-6)", () => {
  it("client tab: is read again without a focus; until then it says so", async () => {
    let answer: (held: typeof HELD) => void = () => {};
    balancesRead
      .mockResolvedValueOnce(FAILED)
      .mockReturnValueOnce(new Promise((resolve) => (answer = resolve)));
    renderCard();

    expect(await screen.findByText(UNABLE)).toBeInTheDocument();
    await waitFor(() => expect(balancesRead).toHaveBeenCalledTimes(2));
    expect(screen.getByText(UNABLE)).toBeInTheDocument();
    expect(screen.queryByText("Loading trust balance...")).toBeNull();

    await act(async () => answer(HELD));
    expect(await screen.findByTestId("trust-balance-primary")).toHaveTextContent(rand(150));
    expect(screen.queryByText(UNABLE)).toBeNull();
  });

  it("client tab: a failure after a figure shows no figure and no badge", async () => {
    balancesRead.mockResolvedValueOnce(HELD).mockReturnValue(new Promise(() => {}));
    renderCard();
    expect(await screen.findByText("Funds Held")).toBeInTheDocument();

    balancesRead
      .mockReset()
      .mockResolvedValueOnce(FAILED)
      .mockReturnValue(new Promise(() => {}));
    fireEvent.focus(window);
    expect(await screen.findByText(UNABLE)).toBeInTheDocument();
    expect(screen.queryByText("Funds Held")).toBeNull();
    expect(screen.queryByTestId("trust-balance-primary")).toBeNull();
  });

  it("client tab: a withheld read is an answer, not read again", async () => {
    balancesRead.mockResolvedValue({ [DLAMINI.id]: { state: "absent" } });
    renderCard();

    expect(await screen.findByText(UNABLE)).toBeInTheDocument();
    await pastTheRetry();
    expect(balancesRead).toHaveBeenCalledTimes(1);
  });

  it("matter tab: one client's failed read keeps the other's line", async () => {
    vi.mocked(fetchMatterTrustBalance).mockResolvedValue(
      matterBalance("matter-1", [matterRow(A, NKOSI, 5)])
    );
    balancesRead.mockResolvedValue({
      ...FAILED,
      ...balancesOf(clientBalances(NKOSI.id, [clientRow(A, 5)])),
    });
    renderCard({ clients: [DLAMINI, NKOSI], projectId: "matter-1" });

    expect(await screen.findByTestId("trust-balance-client-line")).toHaveTextContent(
      /^Nkosi Trading — /
    );
    await pastTheRetry();
    expect(screen.getAllByTestId("trust-balance-client-line")).toHaveLength(1);
    expect(screen.queryByText(UNABLE)).toBeNull();
  });
});
