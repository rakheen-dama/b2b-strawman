import type { TrustAccount } from "@/lib/types/trust";

/**
 * A trust account with every field the API sends (Phase 95), plus `accountNumber`: the full number
 * the server holds, which no response carries since FU-95-7 (XC-2). Tests keep it on the fixture
 * to assert it never reaches a page, even if something handed it on.
 */
export type TrustAccountFixture = TrustAccount & { accountNumber: string };

/** A trust account fixture (see {@link TrustAccountFixture}). Not a test file. */
export function trustAccount(
  id: string,
  overrides: Partial<TrustAccountFixture> = {}
): TrustAccountFixture {
  return {
    id,
    accountName: "Trust",
    bankName: "Standard Bank",
    branchCode: "051001",
    accountNumber: "9000000001",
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
    accountNumberLast4: "0001",
    isDefault: false,
    ...overrides,
  };
}

/** One firm's accounts (679A): A the primary and default, B, S, I an investment, X closed. */
export const A = trustAccount("acc-a", {
  accountName: "Main Trust",
  accountNumber: "1234567890",
  accountNumberLast4: "7890",
  isPrimary: true,
  isDefault: true,
});
export const B = trustAccount("acc-b", {
  accountName: "Second Trust",
  accountNumber: "5550002222",
  accountNumberLast4: "2222",
});
export const S = trustAccount("acc-s", {
  accountName: "Section Trust",
  accountType: "SECTION_86",
  accountNumber: "5550003333",
  accountNumberLast4: "3333",
});
export const I = trustAccount("acc-i", {
  accountName: "Fixed Deposit",
  accountType: "INVESTMENT",
  investmentBasis: "CLIENT_INSTRUCTION",
  section: "S86_4",
  accountNumber: "5550004444",
  accountNumberLast4: "4444",
});
export const X = trustAccount("acc-x", {
  accountName: "Old Trust",
  status: "CLOSED",
  closedDate: "2026-11-01",
  accountNumber: "5550005555",
  accountNumberLast4: "5555",
});
