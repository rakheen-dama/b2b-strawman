import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";

// 678A (ADR-404): moving the primary flag sends the primary the user was looking at; a stale page is
// refused with the server's sentence, and the list is re-read. Closed rows and the toggle too.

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
  useRouter: () => ({ refresh: mockRefresh, push: vi.fn() }),
}));
vi.mock("sonner", () => ({ toast: { success: vi.fn(), error: vi.fn() } }));

import { fetchTrustAccounts } from "@/app/(app)/org/[slug]/trust-accounting/actions";
import { TrustAccountsList } from "@/components/trust/TrustAccountsList";
import type { TrustAccount } from "@/lib/types/trust";

function account(overrides: Partial<TrustAccount>): TrustAccount {
  return {
    id: "a",
    accountName: "Trust A",
    bankName: "Standard Bank",
    branchCode: "051001",
    accountNumber: "0000001111",
    accountType: "GENERAL",
    investmentBasis: null,
    section: "S86_2",
    isPrimary: false,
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
    isDefault: false,
    ...overrides,
  };
}

const A = account({ isPrimary: true, isDefault: true });
const B = account({
  id: "b",
  accountName: "Trust B",
  accountNumber: "0000004821",
  accountNumberLast4: "4821",
  accountType: "SECTION_86",
});
const INVESTMENT = account({
  id: "i",
  accountName: "Call account",
  accountNumber: "0000007777",
  accountNumberLast4: "7777",
  accountType: "INVESTMENT",
  investmentBasis: "FIRM_DISCRETION",
  section: "S86_3",
});
const CLOSED = account({
  id: "c",
  accountName: "Old trust",
  accountNumber: "0000009999",
  accountNumberLast4: "9999",
  status: "CLOSED",
  closedDate: "2026-10-31",
});

beforeEach(() => {
  mockGet.mockReset();
  mockPost.mockReset();
  mockPut.mockReset();
  mockRefresh.mockReset();
  window.sessionStorage.clear();
});
afterEach(() => cleanup());

describe("TrustAccountsList (678A)", () => {
  it("labels rows, and offers each action only where it applies", () => {
    render(<TrustAccountsList accounts={[A, B, INVESTMENT, CLOSED]} canManage />);

    const rowA = within(screen.getByTestId("trust-account-row-a"));
    expect(rowA.getByText("Trust A · ••••1111")).toBeInTheDocument();
    expect(rowA.getByText("Primary")).toBeInTheDocument();
    expect(rowA.getAllByRole("button").map((b) => b.getAttribute("aria-label"))).toEqual([
      "Edit Trust A · ••••1111",
      "Close Trust A · ••••1111",
    ]);

    const rowB = within(screen.getByTestId("trust-account-row-b"));
    expect(rowB.queryByText("Primary")).toBeNull();
    expect(rowB.getAllByRole("button").map((b) => b.getAttribute("aria-label"))).toEqual([
      "Edit Trust B · ••••4821",
      "Make primary Trust B · ••••4821",
      "Close Trust B · ••••4821",
    ]);

    const rowI = within(screen.getByTestId("trust-account-row-i"));
    expect(rowI.getAllByRole("button").map((b) => b.textContent)).toEqual(["Edit", "Close"]);
  });

  it("without MANAGE_TRUST there are no actions", () => {
    render(<TrustAccountsList accounts={[A, B, CLOSED]} canManage={false} />);
    expect(screen.queryByRole("button")).toBeNull();
    expect(screen.getByRole("switch", { name: "Show closed accounts" })).toBeInTheDocument();
  });

  it("hides closed accounts until the toggle; they show their closed date and no actions", async () => {
    const user = userEvent.setup();
    render(<TrustAccountsList accounts={[A, CLOSED]} canManage />);
    expect(screen.queryByTestId("trust-account-row-c")).toBeNull();

    await user.click(screen.getByRole("switch", { name: "Show closed accounts" }));

    const row = within(screen.getByTestId("trust-account-row-c"));
    expect(row.getByText("Closed")).toHaveAttribute("data-variant", "neutral");
    expect(row.getByText("Closed on 31 Oct 2026")).toBeInTheDocument();
    expect(row.queryByRole("button")).toBeNull();
    expect(screen.getByTestId("trust-accounts-list").textContent).not.toMatch(/\bCLOSED\b/);
  });

  it("the toggle exists only when an account is closed", () => {
    render(<TrustAccountsList accounts={[A, B]} canManage />);
    expect(screen.queryByRole("switch")).toBeNull();
  });

  it("only closed accounts: the empty sentence and the toggle", () => {
    render(<TrustAccountsList accounts={[CLOSED]} canManage />);
    expect(
      screen.getByText(
        "No trust accounts configured. Add a trust account to start tracking client funds."
      )
    ).toBeInTheDocument();
    expect(screen.getByRole("switch", { name: "Show closed accounts" })).toBeInTheDocument();
  });
});

describe("MakePrimaryDialog (678A)", () => {
  it("confirms in words and sends the primary the user saw", async () => {
    mockPost.mockResolvedValue({ ...B, isPrimary: true });
    const user = userEvent.setup();
    render(<TrustAccountsList accounts={[A, B]} canManage />);

    await user.click(screen.getByRole("button", { name: "Make primary Trust B · ••••4821" }));
    const dialog = await screen.findByRole("alertdialog", {
      name: "Make Trust B · ••••4821 the primary account?",
    });
    expect(dialog).toHaveTextContent(
      "Trust screens open on the primary account. This doesn't change where any money is posted. Trust A · ••••1111 will no longer be primary."
    );
    await user.click(within(dialog).getByRole("button", { name: "Make primary" }));

    await waitFor(() =>
      expect(mockPost).toHaveBeenCalledWith(
        "/api/trust-accounts/b/make-primary",
        { expectedPrimaryId: "a" },
        { headers: { "Idempotency-Key": expect.any(String) } }
      )
    );
    await waitFor(() => expect(mockRefresh).toHaveBeenCalled());
    await waitFor(() => expect(screen.queryByRole("alertdialog")).toBeNull());
  });

  it("with no current primary the last sentence is left out and null is sent", async () => {
    mockPost.mockResolvedValue({ ...B, isPrimary: true });
    const user = userEvent.setup();
    render(<TrustAccountsList accounts={[B]} canManage />);

    await user.click(screen.getByTestId("make-primary-b"));
    const dialog = await screen.findByRole("alertdialog");
    expect(dialog.textContent).not.toContain("will no longer be primary");
    await user.click(screen.getByTestId("make-primary-confirm"));

    await waitFor(() =>
      expect(mockPost).toHaveBeenCalledWith(
        "/api/trust-accounts/b/make-primary",
        { expectedPrimaryId: null },
        expect.anything()
      )
    );
  });

  it("a stale page: the server's title and sentence stay in the dialog and the list is re-read", async () => {
    mockPost.mockRejectedValueOnce(
      Object.assign(
        new Error(
          "Someone else changed the primary trust account. Reload to see the current primary."
        ),
        {
          status: 409,
          detail: {
            status: 409,
            title: "The primary account has changed",
            detail:
              "Someone else changed the primary trust account. Reload to see the current primary.",
            code: "PRIMARY_CHANGED",
          },
        }
      )
    );
    const user = userEvent.setup();
    const C = account({ id: "d", accountName: "Trust D", accountNumberLast4: "2222" });
    const { rerender } = render(<TrustAccountsList accounts={[A, B, C]} canManage />);

    await user.click(screen.getByTestId("make-primary-b"));
    await user.click(await screen.findByTestId("make-primary-confirm"));

    const refusal = await screen.findByTestId("make-primary-error");
    expect(refusal).toHaveAttribute("role", "alert");
    expect(refusal).toHaveTextContent(
      /^The primary account has changed Someone else changed the primary trust account\. Reload to see the current primary\.$/
    );
    expect(mockRefresh).toHaveBeenCalled();

    // The refreshed list: the dialog names the new primary, and a second confirm sends it
    mockPost.mockResolvedValueOnce({ ...B, isPrimary: true });
    rerender(
      <TrustAccountsList
        accounts={[{ ...C, isPrimary: true }, { ...A, isPrimary: false }, B]}
        canManage
      />
    );
    expect(screen.getByRole("alertdialog")).toHaveTextContent(
      "Trust D · ••••2222 will no longer be primary."
    );
    await user.click(screen.getByTestId("make-primary-confirm"));
    await waitFor(() =>
      expect(mockPost).toHaveBeenLastCalledWith(
        "/api/trust-accounts/b/make-primary",
        { expectedPrimaryId: "d" },
        expect.anything()
      )
    );
  });

  it("any other refusal shows the server's sentence alone", async () => {
    mockPost.mockRejectedValueOnce(
      Object.assign(new Error("A closed account can't be primary."), {
        status: 400,
        detail: {
          status: 400,
          title: "A closed account can't be primary",
          detail: "A closed account can't be primary.",
        },
      })
    );
    const user = userEvent.setup();
    render(<TrustAccountsList accounts={[A, B]} canManage />);

    await user.click(screen.getByTestId("make-primary-b"));
    await user.click(await screen.findByTestId("make-primary-confirm"));

    expect(await screen.findByTestId("make-primary-error")).toHaveTextContent(
      /^A closed account can't be primary\.$/
    );
  });

  it("an unknown outcome reuses the key on the retry", async () => {
    mockPost.mockRejectedValueOnce(new Error("fetch failed"));
    mockPost.mockResolvedValueOnce({ ...B, isPrimary: true });
    const user = userEvent.setup();
    render(<TrustAccountsList accounts={[A, B]} canManage />);

    await user.click(screen.getByTestId("make-primary-b"));
    await user.click(await screen.findByTestId("make-primary-confirm"));
    expect(await screen.findByTestId("unsettled-submit-notice")).toBeInTheDocument();
    await user.click(screen.getByTestId("make-primary-confirm"));

    await waitFor(() => expect(mockPost).toHaveBeenCalledTimes(2));
    expect(mockPost.mock.calls[1][2]).toEqual(mockPost.mock.calls[0][2]);
  });
});

describe("fetchTrustAccounts", () => {
  it("asks for closed accounts only when told to", async () => {
    mockGet.mockResolvedValue([]);
    await fetchTrustAccounts();
    expect(mockGet).toHaveBeenLastCalledWith("/api/trust-accounts");
    await fetchTrustAccounts({ includeClosed: true });
    expect(mockGet).toHaveBeenLastCalledWith("/api/trust-accounts?includeClosed=true");
  });
});
