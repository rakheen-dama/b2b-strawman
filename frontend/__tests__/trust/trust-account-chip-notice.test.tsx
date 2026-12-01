import { afterEach, describe, expect, it } from "vitest";
import { cleanup, render, screen } from "@testing-library/react";
import { AccountNotice } from "@/components/trust/AccountNotice";
import { NoBankingAccountEmptyState } from "@/components/trust/NoBankingAccountEmptyState";
import { TrustAccountChip } from "@/components/trust/TrustAccountChip";
import { A, X } from "../helpers/trust-accounts";

afterEach(() => cleanup());

describe("TrustAccountChip (679A)", () => {
  it("names the account", () => {
    render(<TrustAccountChip account={A} />);
    expect(screen.getByTestId("trust-account-chip")).toHaveTextContent(/^Main Trust · ••••7890$/);
  });

  it("names it without digits when the number is too short to mask", () => {
    render(<TrustAccountChip account={{ ...A, accountNumberLast4: null }} />);
    expect(screen.getByTestId("trust-account-chip")).toHaveTextContent(/^Main Trust$/);
  });

  it("reads All banking accounts without one", () => {
    render(<TrustAccountChip account={null} />);
    expect(screen.getByTestId("trust-account-chip")).toHaveTextContent(/^All banking accounts$/);
  });

  it("says when the account is closed", () => {
    render(<TrustAccountChip account={X} readOnly />);
    expect(screen.getByTestId("trust-account-chip")).toHaveTextContent("Old Trust · ••••5555");
    expect(screen.getByText("Closed")).toBeInTheDocument();
  });

  // F-679A-14: a 70-character unbroken name wraps, so the last four stay in view at 390 px
  it("wraps an unbroken name", () => {
    render(<TrustAccountChip account={{ ...A, accountName: "T".repeat(70) }} />);
    expect(screen.getByText(/••••7890$/)).toHaveClass("wrap-anywhere", "whitespace-normal");
  });
});

describe("AccountNotice (679A)", () => {
  it("says the requested account is not available", () => {
    render(<AccountNotice notice={{ kind: "unavailable", requestedId: "x" }} account={A} />);
    expect(screen.getByRole("status")).toHaveTextContent(
      /^That trust account isn't available here\. Showing Main Trust · ••••7890\.$/
    );
  });

  it("says the account is closed", () => {
    render(<AccountNotice notice={{ kind: "closed" }} account={X} />);
    expect(screen.getByRole("status")).toHaveTextContent(
      /^Old Trust · ••••5555 is closed\. Its history is read-only\.$/
    );
  });

  it("renders nothing without a notice or an account", () => {
    const { container, rerender } = render(<AccountNotice notice={null} account={A} />);
    expect(container).toBeEmptyDOMElement();
    rerender(<AccountNotice notice={{ kind: "closed" }} account={null} />);
    expect(container).toBeEmptyDOMElement();
  });
});

describe("NoBankingAccountEmptyState (679A, X3)", () => {
  it("says so, links to the settings and holds the action", () => {
    render(
      <NoBankingAccountEmptyState slug="acme">
        <button>Add Account</button>
      </NoBankingAccountEmptyState>
    );
    expect(
      screen.getByRole("heading", { name: "No open trust banking account" })
    ).toBeInTheDocument();
    const link = screen.getByRole("link", { name: "Settings → Fees & trust → Trust accounting" });
    expect(link).toHaveAttribute("href", "/org/acme/settings/fees?tab=trust-accounting");
    expect(link.closest("p")).toHaveTextContent(
      /^Add one in Settings → Fees & trust → Trust accounting\.$/
    );
    expect(screen.getByRole("button", { name: "Add Account" })).toBeInTheDocument();
  });
});
