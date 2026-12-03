import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";

// 678A (§20.3.1.4): the edit sends only what changed; the opened date's bounds are the server's.

vi.mock("server-only", () => ({}));

const { mockGet, mockPut, mockRefresh } = vi.hoisted(() => ({
  mockGet: vi.fn(),
  mockPut: vi.fn(),
  mockRefresh: vi.fn(),
}));

vi.mock("@/lib/api", () => ({
  api: {
    get: (...args: unknown[]) => mockGet(...args),
    post: vi.fn(),
    put: (...args: unknown[]) => mockPut(...args),
  },
}));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ refresh: mockRefresh, push: vi.fn() }),
}));

import { EditTrustAccountDialog } from "@/components/trust/EditTrustAccountDialog";
import type { TrustAccount } from "@/lib/types";

const ACCOUNT: TrustAccount = {
  id: "a",
  accountName: "Trust A",
  bankName: "Standard Bank",
  branchCode: "051001",
  accountType: "GENERAL",
  investmentBasis: null,
  section: "S86_2",
  isPrimary: true,
  requireDualApproval: false,
  paymentApprovalThreshold: null,
  status: "ACTIVE",
  openedDate: "2026-03-01",
  closedDate: null,
  notes: "Old note",
  createdAt: "2026-01-01T00:00:00Z",
  updatedAt: "2026-01-01T00:00:00Z",
  lockedThrough: null,
  takeOnCutoverDate: null,
  accountNumberLast4: "1111",
  isDefault: true,
};
const OTHER: TrustAccount = {
  ...ACCOUNT,
  id: "b",
  accountName: "Trust B",
  accountNumberLast4: "4821",
  isPrimary: false,
};

async function openDialog() {
  const user = userEvent.setup();
  render(<EditTrustAccountDialog account={ACCOUNT} accounts={[ACCOUNT, OTHER]} />);
  await user.click(screen.getByRole("button", { name: "Edit Trust A · ••••1111" }));
  await screen.findByRole("dialog", { name: "Edit trust account" });
  // FU-95-7: the full number is read from its own endpoint; the form is editable once it is
  await waitFor(() => expect(screen.getByLabelText("Account Number")).toHaveValue("0000001111"));
  return user;
}

beforeEach(() => {
  mockGet.mockReset();
  mockGet.mockResolvedValue({ id: "a", accountNumber: "0000001111" });
  mockPut.mockReset();
  mockRefresh.mockReset();
  window.sessionStorage.clear();
});
afterEach(() => cleanup());

describe("EditTrustAccountDialog (678A)", () => {
  it("opens with the account's values and has no type, primary or approval fields", async () => {
    await openDialog();
    expect(screen.getByLabelText("Account Name")).toHaveValue("Trust A");
    expect(screen.getByLabelText("Bank Name")).toHaveValue("Standard Bank");
    expect(screen.getByLabelText("Branch Code")).toHaveValue("051001");
    expect(screen.getByLabelText("Account Number")).toHaveValue("0000001111");
    expect(screen.getByLabelText("Opened Date")).toHaveValue("2026-03-01");
    expect(screen.getByLabelText("Notes (Optional)")).toHaveValue("Old note");
    expect(screen.queryByRole("checkbox")).toBeNull();
    expect(screen.queryByTestId("trust-account-type-select")).toBeNull();
  });

  it("sends only what changed, with a key, then closes and refreshes", async () => {
    mockPut.mockResolvedValue(ACCOUNT);
    const user = await openDialog();
    fireEvent.change(screen.getByLabelText("Opened Date"), { target: { value: "2026-02-01" } });
    await user.clear(screen.getByLabelText("Notes (Optional)"));
    await user.click(screen.getByRole("button", { name: "Save changes" }));

    await waitFor(() =>
      expect(mockPut).toHaveBeenCalledWith(
        "/api/trust-accounts/a",
        { openedDate: "2026-02-01", notes: "" },
        { headers: { "Idempotency-Key": expect.any(String) } }
      )
    );
    await waitFor(() => expect(mockRefresh).toHaveBeenCalled());
    await waitFor(() => expect(screen.queryByRole("dialog")).toBeNull());
  });

  it("nothing changed: nothing is sent", async () => {
    const user = await openDialog();
    await user.click(screen.getByRole("button", { name: "Save changes" }));
    await waitFor(() => expect(screen.queryByRole("dialog")).toBeNull());
    expect(mockPut).not.toHaveBeenCalled();
  });

  it("a refused opened date shows the server's sentence and keeps the dialog open", async () => {
    const sentence =
      "The account has entries from 1 March 2026. The opened date can't be after the first entry.";
    mockPut.mockRejectedValue(
      Object.assign(new Error(sentence), { status: 400, detail: { status: 400, detail: sentence } })
    );
    const user = await openDialog();
    fireEvent.change(screen.getByLabelText("Opened Date"), { target: { value: "2026-03-15" } });
    await user.click(screen.getByRole("button", { name: "Save changes" }));

    expect(await screen.findByRole("alert")).toHaveTextContent(sentence);
    expect(screen.getByRole("dialog")).toBeInTheDocument();
    expect(mockRefresh).not.toHaveBeenCalled();
  });

  it("an empty name is refused before any request", async () => {
    const user = await openDialog();
    await user.clear(screen.getByLabelText("Account Name"));
    await user.click(screen.getByRole("button", { name: "Save changes" }));
    expect(await screen.findByText("Account name is required")).toBeInTheDocument();
    expect(mockPut).not.toHaveBeenCalled();
  });

  it("warns (never blocks) when name and last four match another account, not its own", async () => {
    mockPut.mockResolvedValue(ACCOUNT);
    const user = await openDialog();
    expect(screen.queryByTestId("duplicate-trust-account-warning")).toBeNull();
    await user.clear(screen.getByLabelText("Account Name"));
    await user.type(screen.getByLabelText("Account Name"), "trust b");
    await user.clear(screen.getByLabelText("Account Number"));
    await user.type(screen.getByLabelText("Account Number"), "5554821");

    expect(screen.getByRole("status")).toHaveTextContent(
      "Another trust account has this name and the same last four digits."
    );
    await user.click(screen.getByRole("button", { name: "Save changes" }));
    await waitFor(() => expect(mockPut).toHaveBeenCalled());
  });

  it("the dialog scrolls within the viewport", async () => {
    await openDialog();
    const panel = screen.getByTestId("edit-trust-account-dialog").firstElementChild;
    expect(panel).toHaveClass("max-h-[90vh]");
    expect(panel).toHaveClass("overflow-y-auto");
  });
});
