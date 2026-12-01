import { describe, expect, it } from "vitest";
import { trustAccountLabel, trustAccountTypeLabel } from "@/lib/trust/account-label";

describe("trust account labels (X3)", () => {
  it("reads name · ••••last4, or the name alone when the number is too short to mask", () => {
    expect(trustAccountLabel({ accountName: "Main Trust", accountNumberLast4: "7890" })).toBe(
      "Main Trust · ••••7890"
    );
    expect(trustAccountLabel({ accountName: "Main Trust", accountNumberLast4: null })).toBe(
      "Main Trust"
    );
  });

  it.each([
    ["GENERAL", null, "General"],
    ["SECTION_86", null, "Section 86"],
    ["INVESTMENT", "FIRM_DISCRETION", "Section 86(3) investment"],
    ["INVESTMENT", "CLIENT_INSTRUCTION", "Section 86(4) investment"],
  ] as const)("%s (%s) reads %s", (accountType, investmentBasis, label) => {
    expect(trustAccountTypeLabel({ accountType, investmentBasis })).toBe(label);
  });
});
