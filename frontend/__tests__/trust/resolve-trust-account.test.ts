import { describe, expect, it } from "vitest";
import {
  isBankingAccount,
  resolveTrustAccount,
  type ResolvedTrustAccount,
} from "@/lib/trust/resolve-trust-account";
import { A, B, I, S, X, trustAccount } from "../helpers/trust-accounts";

// The server's order: the primary first, banking before investment, closed last
const ACCOUNTS = [A, B, S, I, X];
const UNKNOWN = "00000000-0000-4000-8000-000000000000";

const view = (r: ResolvedTrustAccount) => [r.scope, r.account?.id ?? null, r.readOnly, r.notice];
const ids = (r: ResolvedTrustAccount) => r.eligible.map((a) => a.id);

describe("isBankingAccount (679B)", () => {
  it("is every account but an investment one", () => {
    expect(ACCOUNTS.filter(isBankingAccount).map((a) => a.id)).toEqual([
      "acc-a",
      "acc-b",
      "acc-s",
      "acc-x",
    ]);
  });
});

describe("resolveTrustAccount (679A, §20.6.2)", () => {
  it.each([["banking"], ["investment-funding"]] as const)(
    "rule 1: %s lists the open banking accounts only",
    (kind) => {
      expect(ids(resolveTrustAccount(ACCOUNTS, {}, { kind }))).toEqual(["acc-a", "acc-b", "acc-s"]);
    }
  );

  it("rule 1: any lists every type", () => {
    expect(ids(resolveTrustAccount(ACCOUNTS, {}, { kind: "any" }))).toEqual([
      "acc-a",
      "acc-b",
      "acc-s",
      "acc-i",
    ]);
  });

  it("rule 2: all is every banking account, on investment-funding", () => {
    const r = resolveTrustAccount(ACCOUNTS, { account: "all" }, { kind: "investment-funding" });
    expect(view(r)).toEqual(["all", null, false, null]);
    expect(ids(r)).toEqual(["acc-a", "acc-b", "acc-s"]);
  });

  it("rule 2: all holds with no open banking account", () => {
    const r = resolveTrustAccount([I, X], { account: "all" }, { kind: "investment-funding" });
    expect(view(r)).toEqual(["all", null, false, null]);
  });

  it.each([["banking"], ["any"]] as const)("rule 2: all is an unknown id on %s", (kind) => {
    expect(view(resolveTrustAccount(ACCOUNTS, { account: "all" }, { kind }))).toEqual([
      "account",
      "acc-a",
      false,
      { kind: "unavailable", requestedId: "all" },
    ]);
  });

  it("rule 3: the requested account", () => {
    expect(view(resolveTrustAccount(ACCOUNTS, { account: "acc-b" }, { kind: "banking" }))).toEqual([
      "account",
      "acc-b",
      false,
      null,
    ]);
    expect(view(resolveTrustAccount(ACCOUNTS, { account: "acc-i" }, { kind: "any" }))).toEqual([
      "account",
      "acc-i",
      false,
      null,
    ]);
  });

  it("rule 3: a closed account is read-only, with a notice, and listed while in view", () => {
    const r = resolveTrustAccount(ACCOUNTS, { account: "acc-x" }, { kind: "banking" });
    expect(view(r)).toEqual(["account", "acc-x", true, { kind: "closed" }]);
    expect(ids(r)).toEqual(["acc-a", "acc-b", "acc-s", "acc-x"]);
    expect(r.showClosed).toBe(false);
  });

  it.each([
    ["banking", UNKNOWN],
    ["banking", "acc-i"],
    ["investment-funding", "acc-i"],
    ["any", UNKNOWN],
  ] as const)("rule 4: on %s, %s opens the default with a notice", (kind, requested) => {
    expect(view(resolveTrustAccount(ACCOUNTS, { account: requested }, { kind }))).toEqual([
      "account",
      "acc-a",
      false,
      { kind: "unavailable", requestedId: requested },
    ]);
  });

  it("rule 4: with nothing to fall back on there is no account and no notice", () => {
    const r = resolveTrustAccount([I], { account: UNKNOWN }, { kind: "banking" });
    expect(view(r)).toEqual(["none", null, false, null]);
  });

  it("rule 5: the server's default, also when it is a section 86 account listed later", () => {
    const list = [
      { ...A, isPrimary: false, isDefault: false },
      { ...S, isDefault: true },
    ];
    expect(view(resolveTrustAccount(list, {}, { kind: "banking" }))).toEqual([
      "account",
      "acc-s",
      false,
      null,
    ]);
  });

  it("rule 5: never an account the server did not mark as default, even if primary", () => {
    const list = [{ ...A, isDefault: false }, B];
    expect(view(resolveTrustAccount(list, {}, { kind: "banking" }))).toEqual([
      "none",
      null,
      false,
      null,
    ]);
  });

  it("rule 5: any with no banking account open takes the first open account of the list", () => {
    const second = trustAccount("acc-i2", {
      accountType: "INVESTMENT",
      investmentBasis: "FIRM_DISCRETION",
    });
    expect(view(resolveTrustAccount([I, second, X], {}, { kind: "any" }))).toEqual([
      "account",
      "acc-i",
      false,
      null,
    ]);
    expect(view(resolveTrustAccount([I, X], {}, { kind: "banking" }))[0]).toBe("none");
  });

  it("rule 5: nothing open and nothing asked for", () => {
    expect(view(resolveTrustAccount([], {}, { kind: "any" }))).toEqual(["none", null, false, null]);
    expect(view(resolveTrustAccount([X], {}, { kind: "any" }))).toEqual([
      "none",
      null,
      false,
      null,
    ]);
  });

  it("reads the first of repeated params; an empty one is no id", () => {
    const r = resolveTrustAccount(
      ACCOUNTS,
      { account: ["acc-b", "acc-s"], closed: ["1", "0"] },
      { kind: "banking" }
    );
    expect(r.account?.id).toBe("acc-b");
    expect(r.showClosed).toBe(true);
    expect(view(resolveTrustAccount(ACCOUNTS, { account: "" }, { kind: "banking" }))).toEqual([
      "account",
      "acc-a",
      false,
      null,
    ]);
  });

  it("closed=1 adds the closed accounts of the kind, in the server's order", () => {
    const closedInvestment = trustAccount("acc-ix", {
      accountType: "INVESTMENT",
      investmentBasis: "FIRM_DISCRETION",
      status: "CLOSED",
    });
    const list = [...ACCOUNTS, closedInvestment];
    const r = resolveTrustAccount(list, { closed: "1" }, { kind: "banking" });
    expect(ids(r)).toEqual(["acc-a", "acc-b", "acc-s", "acc-x"]);
    expect([r.hasClosed, r.showClosed, r.account?.id]).toEqual([true, true, "acc-a"]);
    expect(resolveTrustAccount(list, { closed: "0" }, { kind: "banking" }).showClosed).toBe(false);
    // Only another kind's closed account: nothing to show
    expect(resolveTrustAccount([A, closedInvestment], {}, { kind: "banking" }).hasClosed).toBe(
      false
    );
  });

  it("never hands the full account number to the client", () => {
    const r = resolveTrustAccount(ACCOUNTS, { closed: "1" }, { kind: "any" });
    expect(r.eligible).toHaveLength(5);
    for (const a of [r.account, ...r.eligible]) {
      expect(Object.keys(a ?? {}).sort()).toEqual([
        "accountName",
        "accountNumberLast4",
        "accountType",
        "id",
        "investmentBasis",
        "isDefault",
        "isPrimary",
        "status",
      ]);
    }
  });
});
