import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { cleanup, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";

// 678A (ADR-404 §20.3.1.2): "Set as primary" starts ticked only when the firm has no primary, is
// hidden for investment accounts (which send false), and FD-12's duplicate warning never blocks.

vi.mock("server-only", () => ({}));

const { mockCreate, mockPost } = vi.hoisted(() => ({ mockCreate: vi.fn(), mockPost: vi.fn() }));

vi.mock("@/lib/api", () => ({ api: { post: (...args: unknown[]) => mockPost(...args) } }));

vi.mock("@/app/(app)/org/[slug]/trust-accounting/actions", () => ({
  createTrustAccount: (...args: unknown[]) => mockCreate(...args),
}));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ refresh: vi.fn(), push: vi.fn() }),
}));

import { AddTrustAccountButton } from "@/components/trust/AddTrustAccountButton";
import { isDuplicateTrustAccount, maskedLast4, trustAccountLabel } from "@/lib/trust/account-label";
import type { TrustAccount } from "@/lib/types";

const PRIMARY = {
  id: "a",
  accountName: "Trust A",
  accountNumberLast4: "1111",
  isPrimary: true,
  status: "ACTIVE",
} as TrustAccount;
const CLOSED = { ...PRIMARY, id: "c", isPrimary: false, status: "CLOSED" } as TrustAccount;

const NO_PRIMARY_HELP =
  "This firm has no primary trust account. This account will become the primary.";
const HELP = "The primary account is used by default for dashboards and reporting.";

const primaryBox = () => screen.queryByRole("checkbox", { name: "Set as primary trust account" });

async function openForm(accounts?: TrustAccount[]) {
  const user = userEvent.setup();
  const view = render(<AddTrustAccountButton accounts={accounts} />);
  await user.click(screen.getByTestId("add-trust-account-button"));
  await screen.findByTestId("create-trust-account-form");
  return { user, ...view };
}

async function fill(user: ReturnType<typeof userEvent.setup>, name: string, number: string) {
  await user.type(screen.getByLabelText("Account Name"), name);
  await user.type(screen.getByLabelText("Bank Name"), "Standard Bank");
  await user.type(screen.getByLabelText("Branch Code"), "051001");
  await user.type(screen.getByLabelText("Account Number"), number);
}

async function chooseType(user: ReturnType<typeof userEvent.setup>, name: string) {
  await user.click(screen.getByTestId("trust-account-type-select"));
  await user.click(screen.getByRole("option", { name }));
}

beforeEach(() => {
  mockCreate.mockReset();
  mockPost.mockReset();
  mockCreate.mockResolvedValue({ success: true, account: { id: "new" } });
  window.sessionStorage.clear();
});
afterEach(() => cleanup());

describe("Create trust account: the primary tick (678A)", () => {
  it("no primary: ticked, with the help text that says so", async () => {
    const { user } = await openForm([CLOSED]);
    expect(primaryBox()).toBeChecked();
    expect(screen.getByText(NO_PRIMARY_HELP)).toBeInTheDocument();
    await fill(user, "Trust N", "5550002222");
    await user.click(screen.getByRole("button", { name: "Create Account" }));
    await waitFor(() =>
      expect(mockCreate).toHaveBeenCalledWith(
        expect.objectContaining({ isPrimary: true, accountType: "GENERAL" }),
        expect.any(String)
      )
    );
  });

  it("a primary exists: unticked, with the usual help text, and false is sent", async () => {
    const { user } = await openForm([PRIMARY]);
    expect(primaryBox()).not.toBeChecked();
    expect(screen.getByText(HELP)).toBeInTheDocument();
    expect(screen.queryByText(NO_PRIMARY_HELP)).toBeNull();
    await fill(user, "Trust N", "5550002222");
    await user.click(screen.getByRole("button", { name: "Create Account" }));
    await waitFor(() =>
      expect(mockCreate).toHaveBeenCalledWith(
        expect.objectContaining({ isPrimary: false }),
        expect.any(String)
      )
    );
  });

  it("no accounts given (dashboard, Place Investment): ticked as before", async () => {
    await openForm();
    expect(primaryBox()).toBeChecked();
  });

  it("an investment account: no box, and false is sent even when the firm has no primary", async () => {
    const { user } = await openForm([]);
    await fill(user, "Call account", "7770001234");
    await chooseType(user, "Investment");
    expect(primaryBox()).toBeNull();
    await user.click(screen.getByTestId("trust-account-basis-select"));
    await user.click(
      screen.getByRole("option", { name: "Section 86(3) — the firm invests surplus trust money" })
    );
    await user.click(screen.getByRole("button", { name: "Create Account" }));
    await waitFor(() =>
      expect(mockCreate).toHaveBeenCalledWith(
        expect.objectContaining({ accountType: "INVESTMENT", isPrimary: false }),
        expect.any(String)
      )
    );
  });

  it("the box comes back for a section 86 account, which may be primary", async () => {
    const { user } = await openForm([]);
    await chooseType(user, "Investment");
    await chooseType(user, "Section 86 Trust Account");
    expect(primaryBox()).toBeChecked();
  });

  it("a duplicate primary is refused with the server's title and sentence", async () => {
    const { createTrustAccount } = await vi.importActual<
      typeof import("@/app/(app)/org/[slug]/trust-accounting/actions")
    >("@/app/(app)/org/[slug]/trust-accounting/actions");
    mockCreate.mockImplementation(createTrustAccount);
    const detail = 'Create the account without "Set as primary", then use Make primary on it.';
    mockPost.mockRejectedValueOnce(
      Object.assign(new Error(detail), {
        status: 409,
        detail: {
          status: 409,
          title: "This firm already has a primary trust account",
          detail,
          code: "PRIMARY_EXISTS",
        },
      })
    );
    const { user } = await openForm([]);
    await fill(user, "Trust N", "5550002222");
    await user.click(screen.getByRole("button", { name: "Create Account" }));

    expect(await screen.findByRole("alert")).toHaveTextContent(
      /^This firm already has a primary trust account Create the account without "Set as primary", then use Make primary on it\.$/
    );
  });

  it("after the first account is created the next form starts unticked", async () => {
    const { user, rerender } = await openForm([]);
    expect(primaryBox()).toBeChecked();
    await user.keyboard("{Escape}");
    rerender(<AddTrustAccountButton accounts={[PRIMARY]} />);
    await user.click(screen.getByTestId("add-trust-account-button"));
    await screen.findByTestId("create-trust-account-form");
    expect(primaryBox()).not.toBeChecked();
  });

  it("FD-12: same name and last four as another account, warns and still creates", async () => {
    const { user } = await openForm([PRIMARY]);
    await fill(user, "Trust A", "222221111");
    expect(screen.getByRole("status")).toHaveTextContent(
      "Another trust account has this name and the same last four digits."
    );
    await user.click(screen.getByRole("button", { name: "Create Account" }));
    await waitFor(() => expect(mockCreate).toHaveBeenCalled());
  });
});

describe("the account label (678A)", () => {
  it("is the name and the last four; the name alone when there is nothing to mask", () => {
    expect(trustAccountLabel(PRIMARY)).toBe("Trust A · ••••1111");
    expect(trustAccountLabel({ accountName: "Trust A", accountNumberLast4: null })).toBe("Trust A");
  });

  it("maskedLast4 follows the backend rule", () => {
    expect(maskedLast4(" 12345 ")).toBe("2345");
    expect(maskedLast4("1234 ")).toBeNull();
    expect(maskedLast4("")).toBeNull();
  });

  it("duplicates ignore case and spaces, the account itself, and unmaskable numbers", () => {
    const typed = { accountName: " trust a ", accountNumber: "991111" };
    expect(isDuplicateTrustAccount([PRIMARY], typed)).toBe(true);
    expect(isDuplicateTrustAccount([PRIMARY], typed, "a")).toBe(false);
    expect(isDuplicateTrustAccount([PRIMARY], { ...typed, accountNumber: "1111" })).toBe(false);
    expect(isDuplicateTrustAccount([PRIMARY], { ...typed, accountName: "Trust B" })).toBe(false);
  });
});
