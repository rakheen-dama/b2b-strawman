import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";

// 678A (§20.3.1.5): the close dialog asks the server what stops the close; a stale "all clear" is
// refused by the close itself and the returned blockers are shown.

vi.mock("server-only", () => ({}));

const { mockGet, mockPost, mockRefresh, mockToast } = vi.hoisted(() => ({
  mockGet: vi.fn(),
  mockPost: vi.fn(),
  mockRefresh: vi.fn(),
  mockToast: vi.fn(),
}));

vi.mock("@/lib/api", () => ({
  api: {
    get: (...args: unknown[]) => mockGet(...args),
    post: (...args: unknown[]) => mockPost(...args),
    put: vi.fn(),
  },
}));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ refresh: mockRefresh, push: vi.fn() }),
}));
vi.mock("sonner", () => ({
  toast: { success: (...args: unknown[]) => mockToast(...args), error: vi.fn() },
}));

import { CloseTrustAccountDialog } from "@/components/trust/CloseTrustAccountDialog";
import type { TrustAccount, TrustAccountCloseBlocker, TrustAccountCloseCheck } from "@/lib/types";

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
  openedDate: "2026-01-01",
  closedDate: null,
  notes: null,
  createdAt: "2026-01-01T00:00:00Z",
  updatedAt: "2026-01-01T00:00:00Z",
  lockedThrough: null,
  takeOnCutoverDate: null,
  accountNumberLast4: "1111",
  isDefault: true,
};
// A section 86(4) investment account: rule 54.16.1 speaks of trust banking accounts only (RG-e D-1)
const INVESTMENT: TrustAccount = {
  ...ACCOUNT,
  id: "i",
  accountName: "Invest I",
  accountType: "INVESTMENT",
  investmentBasis: "CLIENT_INSTRUCTION",
  section: "S86_4",
  isPrimary: false,
  isDefault: false,
  accountNumberLast4: "7777",
};
// RG-d: drafted for the founder's ruling (#1948 review) — the closing month's last bank lines
const FINAL_MONTH_REMINDER =
  "After the close, record the refund of any bank charge, and any payment to the Fund, before you lock the final month. Once that month is locked they cannot be recorded on this account; explain any balance left on it to your auditor.";
// RG-d: the attorney pack's text (RG-2 §1), for a trust banking account only
const BANK_REMINDER =
  "Tell the Legal Practice Council if this changes the banks where you keep trust accounts (rule 54.16.1), and keep the bank's nil-balance confirmation.";
const B: TrustAccount = {
  ...ACCOUNT,
  id: "b",
  accountName: "Trust B",
  accountNumberLast4: "4821",
};

const CLIENTS: TrustAccountCloseBlocker = {
  kind: "CLIENT_BALANCES",
  count: 1,
  sample: ["N. Khumalo"],
  message:
    "1 client still holds money on this account: N. Khumalo. Each client ledger must be zero.",
};
const APPROVALS: TrustAccountCloseBlocker = {
  kind: "PENDING_APPROVALS",
  count: 2,
  sample: [],
  message: "2 transactions on this account are awaiting approval. Approve or reject them first.",
};
// RG-a rule (c): the server's wording since 2026-12-05 (the dialog shows it as given)
const WARNING =
  "2 months are not reconciled: November 2026 and December 2026. You can still reconcile them after the account closes, December 2026 from 31 December 2026.";

function check(overrides: Partial<TrustAccountCloseCheck> = {}): TrustAccountCloseCheck {
  return {
    canClose: true,
    wasPrimary: false,
    successor: { required: false, activeBankingAccounts: 0, promotes: null },
    blockers: [],
    warnings: [],
    ...overrides,
  };
}

function problem(status: number, detail: string, extra: Record<string, unknown> = {}) {
  return Object.assign(new Error(detail), { status, detail: { status, detail, ...extra } });
}

/** The server's answers: the close check, then (after the close) the account list. */
function serve(checkAnswer: TrustAccountCloseCheck, accounts: TrustAccount[] = []) {
  mockGet.mockImplementation((path: string) =>
    Promise.resolve(path === "/api/trust-accounts" ? accounts : checkAnswer)
  );
}

async function openDialog(account: TrustAccount = ACCOUNT) {
  const user = userEvent.setup();
  render(<CloseTrustAccountDialog account={account} />);
  await user.click(
    screen.getByRole("button", {
      name: `Close ${account.accountName} · ••••${account.accountNumberLast4}`,
    })
  );
  const dialog = await screen.findByTestId("close-trust-account-dialog");
  return { user, dialog };
}

beforeEach(() => {
  mockGet.mockReset();
  mockPost.mockReset();
  mockRefresh.mockReset();
  mockToast.mockReset();
  window.sessionStorage.clear();
});
afterEach(() => cleanup());

describe("CloseTrustAccountDialog (678A)", () => {
  it("blocked: every reason the server gives, and no close button", async () => {
    serve(check({ canClose: false, blockers: [CLIENTS, APPROVALS], warnings: [WARNING] }));
    const { dialog } = await openDialog();

    expect(
      await screen.findByRole("dialog", { name: "This account can't be closed yet" })
    ).toBeInTheDocument();
    expect(mockGet).toHaveBeenCalledWith("/api/trust-accounts/a/close-check");
    const reasons = within(screen.getByTestId("close-blockers"))
      .getAllByRole("listitem")
      .map((li) => li.textContent);
    expect(reasons).toEqual([CLIENTS.message, APPROVALS.message]);
    expect(within(dialog).queryByRole("button", { name: "Close account" })).toBeNull();
  });

  it("a successor is needed: the sentence with the count, and no close button", async () => {
    serve(
      check({
        canClose: false,
        wasPrimary: true,
        successor: { required: true, activeBankingAccounts: 2, promotes: null },
      })
    );
    const { dialog } = await openDialog();

    expect(
      await screen.findByRole("dialog", { name: "Choose a new primary account first" })
    ).toBeInTheDocument();
    expect(dialog).toHaveTextContent(
      "This is the primary account and 2 other banking accounts are open. Make one of them primary, then close this one."
    );
    expect(within(dialog).queryByRole("button", { name: "Close account" })).toBeNull();
  });

  it("all clear: closes with a key and no body; a non-primary close promotes nothing", async () => {
    serve(check({ warnings: [WARNING] }));
    mockPost.mockResolvedValue({ ...ACCOUNT, status: "CLOSED" });
    const { user, dialog } = await openDialog();

    const confirm = await within(dialog).findByRole("button", { name: "Close account" });
    expect(screen.getByRole("dialog", { name: "Close Trust A · ••••1111?" })).toBeInTheDocument();
    expect(dialog).toHaveTextContent(
      "A closed account can't take new entries. Its history stays available, read-only."
    );
    expect(screen.getByTestId("close-warning")).toHaveTextContent(WARNING);
    await user.click(confirm);

    await waitFor(() =>
      expect(mockPost).toHaveBeenCalledWith("/api/trust-accounts/a/close", undefined, {
        headers: { "Idempotency-Key": expect.any(String) },
      })
    );
    await waitFor(() => expect(mockRefresh).toHaveBeenCalled());
    await waitFor(() =>
      expect(screen.queryByTestId("close-trust-account-dialog")).not.toBeInTheDocument()
    );
    expect(mockToast).not.toHaveBeenCalled();
  });

  it("all clear on a trust banking account: the final-month reminder and the rule 54.16.1 reminder", async () => {
    serve(check());
    const { dialog } = await openDialog();

    await within(dialog).findByRole("button", { name: "Close account" });
    expect(screen.getByTestId("close-reminder-final-month").textContent).toBe(FINAL_MONTH_REMINDER);
    expect(screen.getByTestId("close-reminder-bank").textContent).toBe(BANK_REMINDER);
  });

  it("all clear on an investment account: the final-month reminder, no rule 54.16.1 reminder", async () => {
    serve(check());
    const { dialog } = await openDialog(INVESTMENT);

    await within(dialog).findByRole("button", { name: "Close account" });
    expect(screen.getByTestId("close-reminder-final-month").textContent).toBe(FINAL_MONTH_REMINDER);
    expect(screen.queryByTestId("close-reminder-bank")).not.toBeInTheDocument();
    expect(dialog).not.toHaveTextContent("54.16.1");
  });

  it("blocked: no reminders — the account cannot close yet", async () => {
    serve(check({ canClose: false, blockers: [CLIENTS] }));
    await openDialog();

    await screen.findByTestId("close-blockers");
    expect(screen.queryByTestId("close-reminder-final-month")).not.toBeInTheDocument();
    expect(screen.queryByTestId("close-reminder-bank")).not.toBeInTheDocument();
  });

  it("closing the primary: the toast names the account the server promoted, not the preview's", async () => {
    serve(
      check({
        wasPrimary: true,
        successor: {
          required: false,
          activeBankingAccounts: 1,
          promotes: { id: "x", label: "Trust X · ••••0000" },
        },
      }),
      [{ ...B, isPrimary: true }]
    );
    mockPost.mockResolvedValue({ ...ACCOUNT, status: "CLOSED", isPrimary: false });
    const { user, dialog } = await openDialog();

    const confirm = await within(dialog).findByRole("button", { name: "Close account" });
    expect(dialog.textContent).not.toContain("is now the primary account");
    await user.click(confirm);

    await waitFor(() =>
      expect(mockToast).toHaveBeenCalledWith("Trust B · ••••4821 is now the primary account.")
    );
  });

  it("closing the last banking account: no primary is left and nothing is announced", async () => {
    serve(check({ wasPrimary: true }), []);
    mockPost.mockResolvedValue({ ...ACCOUNT, status: "CLOSED", isPrimary: false });
    const { user, dialog } = await openDialog();
    await user.click(await within(dialog).findByRole("button", { name: "Close account" }));

    await waitFor(() => expect(mockRefresh).toHaveBeenCalled());
    expect(mockToast).not.toHaveBeenCalled();
  });

  it("a stale all-clear: the close is refused and the returned blockers are shown", async () => {
    serve(check());
    mockPost.mockRejectedValue(
      problem(409, CLIENTS.message, { code: "CLOSE_BLOCKED", blockers: [CLIENTS] })
    );
    const { user, dialog } = await openDialog();
    await user.click(await within(dialog).findByRole("button", { name: "Close account" }));

    expect(
      await screen.findByRole("dialog", { name: "This account can't be closed yet" })
    ).toBeInTheDocument();
    expect(screen.getByTestId("close-blocker-CLIENT_BALANCES")).toHaveTextContent(CLIENTS.message);
    expect(within(dialog).queryByRole("button", { name: "Close account" })).toBeNull();
    expect(mockToast).not.toHaveBeenCalled();
  });

  it("a stale all-clear with other banking accounts opened: the successor text", async () => {
    serve(check({ wasPrimary: true }));
    mockPost.mockRejectedValue(
      problem(409, "x", { code: "PRIMARY_NEEDS_SUCCESSOR", activeBankingAccounts: 3 })
    );
    const { user, dialog } = await openDialog();
    await user.click(await within(dialog).findByRole("button", { name: "Close account" }));

    expect(
      await screen.findByRole("dialog", { name: "Choose a new primary account first" })
    ).toBeInTheDocument();
    expect(dialog).toHaveTextContent("3 other banking accounts are open");
  });

  it("the check fails to load: says so; an already closed account gives the server's reason", async () => {
    mockGet.mockRejectedValueOnce(problem(500, "boom"));
    const { user, dialog } = await openDialog();
    expect(await screen.findByTestId("close-check-error")).toHaveTextContent(
      "Couldn't check whether this account can be closed. Try again."
    );
    expect(within(dialog).queryByRole("button", { name: "Close account" })).toBeNull();

    await user.click(within(dialog).getByRole("button", { name: "Cancel" }));
    await waitFor(() => expect(mockRefresh).toHaveBeenCalled());
    mockGet.mockRejectedValueOnce(problem(400, "Account is already closed"));
    await user.click(screen.getByTestId("close-trust-account-a"));
    await waitFor(() =>
      expect(screen.getByTestId("close-check-error")).toHaveTextContent("Account is already closed")
    );
  });
});
