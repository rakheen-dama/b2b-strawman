"use client";

import { createContext, useContext, useMemo } from "react";

// ---- Capability Constants ----
// Must stay in sync with backend Capability enum (io.b2mash.b2b.b2bstrawman.orgrole.Capability)

export const CAPABILITIES = {
  FINANCIAL_VISIBILITY: "FINANCIAL_VISIBILITY",
  INVOICING: "INVOICING",
  PROJECT_MANAGEMENT: "PROJECT_MANAGEMENT",
  TEAM_OVERSIGHT: "TEAM_OVERSIGHT",
  CUSTOMER_MANAGEMENT: "CUSTOMER_MANAGEMENT",
  AUTOMATIONS: "AUTOMATIONS",
  VIEW_TRUST: "VIEW_TRUST",
  AI_MANAGE: "AI_MANAGE",
  AI_EXECUTE: "AI_EXECUTE",
  AI_REVIEW: "AI_REVIEW",
  MCP_ACCESS: "MCP_ACCESS",
  MCP_WRITE: "MCP_WRITE",
  MANAGE_TAKE_ON: "MANAGE_TAKE_ON",
} as const;

/** Capability metadata — single source of truth for labels, descriptions, and enum values. */
export const CAPABILITY_META = [
  {
    value: CAPABILITIES.FINANCIAL_VISIBILITY,
    label: "Financial Visibility",
    description: "View financial data including rates, fee estimates, and profitability reports",
  },
  {
    value: CAPABILITIES.INVOICING,
    label: "Billing",
    description: "Create, edit, and send fee notes to clients",
  },
  {
    value: CAPABILITIES.PROJECT_MANAGEMENT,
    label: "Matter Management",
    description: "Create and manage matters, tasks, and documents",
  },
  {
    value: CAPABILITIES.TEAM_OVERSIGHT,
    label: "Team Oversight",
    description: "View team members' work, time entries, and assignments",
  },
  {
    value: CAPABILITIES.CUSTOMER_MANAGEMENT,
    label: "Client Management",
    description: "Create and manage client records and relationships",
  },
  {
    value: CAPABILITIES.AUTOMATIONS,
    label: "Automations",
    description: "Configure workflow automations and scheduling rules",
  },
  {
    value: CAPABILITIES.VIEW_TRUST,
    label: "View Trust",
    description: "View trust account balances, transactions, and client ledgers",
  },
  {
    value: CAPABILITIES.AI_MANAGE,
    label: "AI Management",
    description: "Configure AI profile, model preference, and budget settings",
  },
  {
    value: CAPABILITIES.AI_EXECUTE,
    label: "AI Execute",
    description: "Invoke AI skills on entities (FICA verification, matter intake)",
  },
  {
    value: CAPABILITIES.AI_REVIEW,
    label: "AI Review",
    description: "Review and approve or reject AI-proposed actions",
  },
  // Every MCP tool call and resource read needs MCP_ACCESS; MCP writes also need MCP_WRITE. Owner
  // and admin hold both; the default Member role holds neither (ADR-304, Phase 95 follow-up 8b).
  // The backend checks them independently — no coupling here; the description says it.
  {
    value: CAPABILITIES.MCP_ACCESS,
    label: "MCP access",
    description:
      "Connect the firm's Claude (MCP connector) and read Kazi data, limited by this member's other permissions",
  },
  {
    value: CAPABILITIES.MCP_WRITE,
    label: "MCP write",
    description:
      "From Claude (MCP connector): file correspondence, attach documents and propose tasks. Needs MCP access.",
  },
  {
    value: CAPABILITIES.MANAGE_TAKE_ON,
    label: "Manage take-on",
    description: "Move clients, matters, trust balances and debtors from the previous system",
  },
  // Kept out of CAPABILITIES: the system Admin role card lists Object.values(CAPABILITIES), and
  // admins do not hold owner-only capabilities (Phase 93 653A, decision D-12). Custom roles may
  // still grant it, so it carries a label here.
  {
    value: "SIGN_OFF_TRUST_TAKE_ON",
    label: "Sign off trust take-on",
    description: "Sign off a trust opening position as a partner or director (Rule 54.19)",
  },
] as const;

/**
 * Labels for capabilities a role may hold that are not offered as grantable rows in CAPABILITY_META
 * (role dialog checkboxes, capability reference, team screens) — display only (K-104, Phase 91
 * 665A). Adding them to CAPABILITY_META would make them grantable in the UI, a behaviour change.
 */
const DISPLAY_ONLY_CAPABILITY_LABELS: ReadonlyArray<readonly [string, string]> = [
  ["GENERATE_STATEMENT_OF_ACCOUNT", "Generate statement of account"],
  ["VIEW_LEGAL", "View legal registers"],
  ["MANAGE_DISBURSEMENTS", "Manage disbursements"],
];

const CAPABILITY_LABELS: ReadonlyMap<string, string> = new Map<string, string>([
  ...DISPLAY_ONLY_CAPABILITY_LABELS,
  ...CAPABILITY_META.map((cap) => [cap.value, cap.label] as const),
]);

/** Display label for a capability enum value ("INVOICING" → "Billing"); unknown values are spaced. */
export function capabilityLabel(cap: string): string {
  return CAPABILITY_LABELS.get(cap) ?? cap.replace(/_/g, " ");
}

// ---- Owner-only capabilities ----
// Must stay in sync with Capability.OWNER_ONLY (backend orgrole/Capability.java) — pinned by
// __tests__/capabilities.test.tsx, which reads Capability.java at test time (ADR-355).
// The backend gives an admin every capability EXCEPT these (OrgRoleService.resolveCapabilities);
// the client mirror must never be wider than the backend.
export const OWNER_ONLY_CAPABILITIES: ReadonlySet<string> = new Set([
  "MANAGE_COMPLIANCE_DESTRUCTIVE",
  "OVERRIDE_MATTER_CLOSURE",
  "FINANCIAL_RECONCILE",
  "SIGN_OFF_TRUST_TAKE_ON",
]);

/** Whether a role holding `capabilities` carries an owner-only capability (FR-4). */
export function holdsOwnerOnlyCapability(capabilities: readonly string[]): boolean {
  return capabilities.some((cap) => OWNER_ONLY_CAPABILITIES.has(cap));
}

/** The hint shown on an owner-only capability, or a role holding one, for a non-owner (FR-4). */
export const OWNER_ONLY_GRANT_HINT = "Only the owner can grant this";

// ---- Context Types ----

interface CapabilityContextValue {
  capabilities: Set<string>;
  role: string;
  isAdmin: boolean;
  isOwner: boolean;
  isLoading: boolean;
  hasCapability: (cap: string) => boolean;
}

// ---- Context ----

const CapabilityContext = createContext<CapabilityContextValue | null>(null);

// ---- Provider ----

interface CapabilityProviderProps {
  capabilities: string[];
  role: string;
  isAdmin: boolean;
  isOwner: boolean;
  children: React.ReactNode;
}

export function CapabilityProvider({
  capabilities,
  role,
  isAdmin,
  isOwner,
  children,
}: CapabilityProviderProps) {
  // Stabilize useMemo: capabilities is a string[] (new reference each render from server),
  // so we serialize it to avoid recomputation on every render.
  const capKey = JSON.stringify(capabilities);

  const value = useMemo<CapabilityContextValue>(() => {
    const capSet = new Set(capabilities);
    return {
      capabilities: capSet,
      role,
      isAdmin,
      isOwner,
      isLoading: false,
      // Mirrors the backend (owner = all, admin = all − OWNER_ONLY) so gated UI renders without
      // waiting on the capability set (no flicker) — but never wider than the backend: admins are
      // denied the owner-only capabilities unless explicitly granted (ADR-355).
      hasCapability: (cap: string) =>
        isOwner || (isAdmin && !OWNER_ONLY_CAPABILITIES.has(cap)) || capSet.has(cap),
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [capKey, role, isAdmin, isOwner]);

  return <CapabilityContext.Provider value={value}>{children}</CapabilityContext.Provider>;
}

// ---- Hook ----

export function useCapabilities(): CapabilityContextValue {
  const ctx = useContext(CapabilityContext);
  if (!ctx) {
    throw new Error("useCapabilities must be used within a CapabilityProvider");
  }
  return ctx;
}

/**
 * Whether the caller may grant owner-only capabilities (FR-4: the owner only — the backend refuses
 * anyone else with 403 "Owner-only capability"). Outside a provider it answers false, so a grant
 * control is never wider than the backend.
 */
export function useCanGrantOwnerOnly(): boolean {
  return useContext(CapabilityContext)?.isOwner ?? false;
}

// ---- RequiresCapability Wrapper ----

interface RequiresCapabilityProps {
  cap: string;
  fallback?: React.ReactNode;
  children: React.ReactNode;
}

export function RequiresCapability({ cap, fallback = null, children }: RequiresCapabilityProps) {
  const { hasCapability, isLoading } = useCapabilities();

  if (isLoading) {
    return null;
  }

  if (!hasCapability(cap)) {
    return <>{fallback}</>;
  }

  return <>{children}</>;
}
