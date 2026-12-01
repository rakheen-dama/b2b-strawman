import { describe, expect, it } from "vitest";
import { accountSwitchHref, closedToggleHref, trustHref } from "@/lib/trust/trust-href";

describe("trustHref (679A, §20.6.3)", () => {
  it.each([
    ["", "acc-a", "/org/acme/trust-accounting?account=acc-a"],
    [
      "client-ledgers/c%2F1",
      "acc-a",
      "/org/acme/trust-accounting/client-ledgers/c%2F1?account=acc-a",
    ],
    ["reconciliation", null, "/org/acme/trust-accounting/reconciliation"],
    ["investments", "all", "/org/acme/trust-accounting/investments?account=all"],
  ])("%s on %s", (path, account, href) => {
    expect(trustHref("acme", path, account)).toBe(href);
  });

  it("merges params, drops empty ones and never lets a param replace the account", () => {
    expect(
      trustHref("acme", "transactions", "acc-a", {
        type: "DEPOSIT",
        search: "",
        status: undefined,
        account: "acc-z",
      })
    ).toBe("/org/acme/trust-accounting/transactions?account=acc-a&type=DEPOSIT");
    expect(trustHref("acme", "transactions", null, { account: "acc-z" })).toBe(
      "/org/acme/trust-accounting/transactions"
    );
  });
});

describe("accountSwitchHref", () => {
  it("keeps the filters, drops what belongs to the account left behind and sets the new one", () => {
    const current = new URLSearchParams(
      "account=acc-a&closed=1&dateFrom=2026-01-01&type=DEPOSIT&page=3&statementId=s&reconciliationId=r&investmentId=i"
    );
    expect(accountSwitchHref("/p", current, "acc-b")).toBe(
      "/p?account=acc-b&closed=1&dateFrom=2026-01-01&type=DEPOSIT"
    );
    // The params passed in are untouched
    expect(current.get("account")).toBe("acc-a");
  });

  it("drops a custom list instead of the default one", () => {
    expect(accountSwitchHref("/p", new URLSearchParams("page=3&step=2"), "acc-b", ["step"])).toBe(
      "/p?page=3&account=acc-b"
    );
  });
});

describe("closedToggleHref", () => {
  it("turns closed accounts on and off and changes nothing else", () => {
    expect(closedToggleHref("/p", new URLSearchParams("account=acc-a&page=2"), true)).toBe(
      "/p?account=acc-a&page=2&closed=1"
    );
    expect(closedToggleHref("/p", new URLSearchParams("account=acc-a&closed=1"), false)).toBe(
      "/p?account=acc-a"
    );
    expect(closedToggleHref("/p", new URLSearchParams("closed=1"), false)).toBe("/p");
  });
});
