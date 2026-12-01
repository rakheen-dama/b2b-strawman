import React from "react";
import { vi } from "vitest";
import { CapabilityProvider } from "@/lib/capabilities";
import { OrgProfileProvider } from "@/lib/org-profile";

// Drives TrustBalanceCard (Phase 95 681A): what each of its reads answers, by SWR key prefix.
//   vi.mock("swr", async () => (await import("../helpers/trust-card")).swrMock);

const PREFIX = {
  accounts: "trust-accounts-",
  balances: "client-trust-balances-",
  matter: "matter-trust-balance-",
  ledger: "trust-ledger-",
} as const;

type Read = keyof typeof PREFIX;

export const cardReads: {
  answers: Partial<Record<Read, unknown>>;
  failing: Read[];
  loading: Read[];
  keys: (string | null)[];
  mutate: ReturnType<typeof vi.fn>;
} = { answers: {}, failing: [], loading: [], keys: [], mutate: vi.fn() };

export function resetCardReads() {
  Object.assign(cardReads, { answers: {}, failing: [], loading: [], keys: [] });
  cardReads.mutate.mockClear();
}

function readOf(key: string | null): Read | undefined {
  return (Object.keys(PREFIX) as Read[]).find((read) => key?.startsWith(PREFIX[read]));
}

export const swrMock = {
  default: (key: string | null) => {
    cardReads.keys.push(key);
    const read = readOf(key);
    const failed = read !== undefined && cardReads.failing.includes(read);
    const isLoading = read !== undefined && cardReads.loading.includes(read);
    return {
      data: read && !failed && !isLoading ? cardReads.answers[read] : undefined,
      error: failed ? new Error(`${read} failed`) : undefined,
      isLoading,
    };
  },
  useSWRConfig: () => ({ mutate: cardReads.mutate }),
};

export function requestedKeys(): string[] {
  return [...new Set(cardReads.keys)].filter((key): key is string => key !== null);
}

/** A member with these capabilities, in a firm with the trust module on. */
export function asMember(
  ui: React.ReactElement,
  capabilities: string[] = ["VIEW_TRUST", "MANAGE_TRUST"]
) {
  return (
    <CapabilityProvider capabilities={capabilities} role="member" isAdmin={false} isOwner={false}>
      <OrgProfileProvider
        verticalProfile="legal-za"
        enabledModules={["trust_accounting"]}
        terminologyNamespace={null}
      >
        {ui}
      </OrgProfileProvider>
    </CapabilityProvider>
  );
}
