import "server-only";

import { createElement, type ReactNode } from "react";
import { Clock, ShieldAlert, ShieldCheck, type LucideIcon } from "lucide-react";
import type { HeroTile } from "@/components/shared/detail-hero";
import { getClientFicaStatus } from "@/lib/api/clients";
import { getDebtorDetail, type DebtorDetailResponse } from "@/lib/api/collections";
import { listMatterRows } from "@/lib/api/matters";
import { FICA_STATUS_LABEL } from "@/lib/clients-list";
import { hasCapability, type HomeCaps, type WidgetResult } from "@/lib/dashboard-home";
import { formatCurrency, formatDateInSA } from "@/lib/format";
import { overdueHint, tileFrom } from "@/lib/hero-tiles";
import { settle } from "@/lib/settle";
import { trustAccountLabel } from "@/lib/trust/account-label";
import { fetchTrustAccounts } from "@/app/(app)/org/[slug]/trust-accounting/actions";
import { fetchClientTrustBalances } from "@/app/(app)/org/[slug]/trust-accounting/client-ledgers/actions";
import type { ClientTrustBalances, FicaOnboardingStatus, FicaStatus } from "@/lib/types";
import { ficaReviewReasonLabels } from "@/lib/types/fica";

// Client hero tiles (Phase 90 642B, arch §15.3.5, ADR-373) — the 641B matter shape. Server-only,
// not a server action: the client page is the only caller and passes its own capabilities.
//   loadClientHeroData   — I/O. Each read once, only under its own gate (the WidgetResult idiom,
//                          lib/settle). The debtor detail is shared with the Chase-history card
//                          (chaseHistory below).
//   buildClientHeroTiles — pure. absent → tile omitted, error → state "error", a real zero → the
//                          formatted zero.
// Tiles cross the RSC boundary into the "use client" ClientHeaderCard, so every field is a string,
// null, or (value / hint only) a pre-rendered element — never a component reference (OQ #26).

const ABSENT = { state: "absent" } as const;

export const CLIENT_HERO_TILE_LABELS = {
  openMatters: "Open matters",
  trust: "Trust balance",
  outstanding: "Outstanding",
  fica: "FICA",
} as const;

export interface ClientHeroOptions {
  /** trust_accounting enabled (from the page's single /api/settings read). */
  trustEnabled: boolean;
  /** Chase-history activities page (?chasePage=) — the debtor read is shared with that card. */
  chasePage: number;
}

export interface ClientHeroData {
  /**
   * The client's ACTIVE matters the caller can see: `GET /api/matters?customerId=&status=ACTIVE`
   * filters status server-side and by visibility (ADR-346). Not `/api/clients/{id}/matters` — that
   * list carries no status (LinkedMatterResponse).
   */
  openMatterCount: WidgetResult<number>;
  /** absent without INVOICING (admin/owner pass); shared with the Chase-history card. */
  debtor: WidgetResult<DebtorDetailResponse>;
  /**
   * Across every account (681A). absent when the module is off, without VIEW_TRUST, or when the
   * firm has no open trust account and never held money for the client.
   */
  trustBalance: WidgetResult<ClientTrustBalances>;
  /** absent without CUSTOMER_MANAGEMENT (admin/owner pass) or on a 403/404 — tile omitted. */
  ficaStatus: WidgetResult<FicaStatus>;
}

/** null = no open trust account, and the client never had money on a closed one: no tile. */
async function readTrustBalances(
  clientId: string
): Promise<WidgetResult<ClientTrustBalances | null>> {
  const result = await fetchClientTrustBalances(clientId);
  if (result.state !== "ok" || result.data.accounts.length > 0) return result;
  return settle(true, "trust accounts", async () =>
    (await fetchTrustAccounts()).length > 0 ? result.data : null
  );
}

/**
 * Open matters is never omitted (spec 642.7 / R1): every role can list matters, so a 403/404 that
 * settle() turned into "absent" is a failed read → state "error", not a dropped tile.
 */
function neverAbsent<T>(result: WidgetResult<T>): WidgetResult<T> {
  return result.state === "absent" ? { state: "error" } : result;
}

function presentOnly<T>(result: WidgetResult<T | null>): WidgetResult<T> {
  if (result.state !== "ok") return result;
  return result.data === null ? ABSENT : { state: "ok", data: result.data };
}

/** The client page's hero reads (the debtor detail is also the Chase-history card's). */
export async function loadClientHeroData(
  clientId: string,
  caps: HomeCaps,
  { trustEnabled, chasePage }: ClientHeroOptions
): Promise<ClientHeroData> {
  const [openMatterCount, debtor, trust, ficaStatus] = await Promise.all([
    settle(true, "client open matters", async () => {
      const rows = await listMatterRows({ customerId: clientId, status: "ACTIVE" });
      return rows.length;
    }),
    // 591C.2 gate, unchanged: admin ∨ owner ∨ INVOICING (hasCapability is admin/owner-inclusive).
    settle(hasCapability(caps, "INVOICING"), "client debtor detail", () =>
      getDebtorDetail(clientId, { page: chasePage })
    ),
    trustEnabled && hasCapability(caps, "VIEW_TRUST") ? readTrustBalances(clientId) : ABSENT,
    // D-152: fica-status needs CUSTOMER_MANAGEMENT (403 otherwise) — absent → tile omitted.
    settle(hasCapability(caps, "CUSTOMER_MANAGEMENT"), "client FICA status", () =>
      getClientFicaStatus(clientId)
    ),
  ]);
  return {
    openMatterCount: neverAbsent(openMatterCount),
    debtor,
    trustBalance: presentOnly(trust),
    ficaStatus,
  };
}

/** The Chase-history card: the debtor detail, or null (hidden) when not fetched / failed (as before). */
export function chaseHistory(data: ClientHeroData): DebtorDetailResponse | null {
  return data.debtor.state === "ok" ? data.debtor.data : null;
}

function exclusionText(excluded: number): string {
  return `Excludes ${excluded} fee ${excluded === 1 ? "note" : "notes"} in other currencies`;
}

/**
 * Default-currency rows only — never a cross-currency sum (rulings §6); the rest are counted. One
 * hint line (compact tile): the exclusion caveat when any row was skipped, else the overdue count.
 */
function outstandingTile(
  detail: DebtorDetailResponse,
  currency: string
): { value: ReactNode; hint?: ReactNode } {
  const rows = detail.outstandingInvoices.filter((row) => row.currency === currency);
  const excluded = detail.outstandingInvoices.length - rows.length;
  const total = rows.reduce((sum, row) => sum + row.balanceDue, 0);
  return {
    value: formatCurrency(total, currency),
    hint:
      excluded > 0
        ? exclusionText(excluded)
        : overdueHint(rows.filter((row) => row.daysOverdue > 0).length),
  };
}

/** The one account holding money, or how many and each one's amount; nothing held → no hint. */
function trustHint(trust: ClientTrustBalances, currency: string | null): ReactNode {
  const holding = trust.accounts.filter((row) => row.totalHeld !== 0);
  if (holding.length === 0) return undefined;
  if (holding.length === 1) return trustAccountLabel(holding[0]);
  return createElement(
    "span",
    { className: "flex flex-col gap-0.5" },
    `Across ${holding.length} accounts`,
    ...holding.map((row) =>
      createElement(
        "span",
        { key: row.trustAccountId, className: "wrap-anywhere" },
        `${trustAccountLabel(row)}: ${formatCurrency(row.totalHeld, currency ?? undefined)}`
      )
    )
  );
}

const FICA_ICON: Record<FicaOnboardingStatus, { icon: LucideIcon; className: string }> = {
  DONE: { icon: ShieldCheck, className: "text-success" },
  IN_PROGRESS: { icon: Clock, className: "text-warning" },
  NOT_STARTED: { icon: ShieldAlert, className: "text-danger" },
  // Phase 93 655B (ADR-388): attested in the previous system; review due when a reason applies.
  ATTESTED: { icon: ShieldCheck, className: "text-success" },
  ATTESTED_REVIEW: { icon: ShieldAlert, className: "text-warning" },
};

/** The tile hint: the verified date for DONE, the review reasons for ATTESTED_REVIEW. */
function ficaHint(fica: FicaStatus): string | undefined {
  if (fica.status === "DONE" && fica.lastVerifiedAt) {
    // FicaStatusCard's wording (ADR-348: a checklist decision is "Completed"); SA calendar.
    return `${fica.checklistInstanceId ? "Completed" : "Verified"} ${formatDateInSA(fica.lastVerifiedAt)}`;
  }
  if (fica.status === "ATTESTED_REVIEW") {
    return ficaReviewReasonLabels(fica.reviewReasons).join(", ") || undefined;
  }
  return undefined;
}

/** No default currency (the settings read failed) → the currency rule can't apply → "error". */
function outstandingResult(
  debtor: WidgetResult<DebtorDetailResponse>,
  currency: string | null
): WidgetResult<{ value: ReactNode; hint?: ReactNode }> {
  if (debtor.state !== "ok") return debtor;
  if (currency === null) return { state: "error" };
  return { state: "ok", data: outstandingTile(debtor.data, currency) };
}

/** Label + icon, never colour alone (ADR-373 / ADR-370); the icon is decorative. */
function ficaTile(fica: FicaStatus): { value: ReactNode; hint?: ReactNode } {
  const status: FicaOnboardingStatus = fica.status in FICA_ICON ? fica.status : "NOT_STARTED";
  const { icon, className } = FICA_ICON[status];
  return {
    value: createElement(
      "span",
      { className: "inline-flex items-center gap-1.5 font-sans" },
      createElement(icon, { "aria-hidden": true, className: `size-4 shrink-0 ${className}` }),
      FICA_STATUS_LABEL[status]
    ),
    hint: ficaHint(fica),
  };
}

/**
 * Pure: Open matters, Trust balance, Outstanding, FICA — gated tiles omitted. `defaultCurrency`
 * null = the settings read failed: Outstanding cannot apply the currency rule → state "error".
 */
export function buildClientHeroTiles(
  data: ClientHeroData,
  defaultCurrency: string | null
): HeroTile[] {
  const L = CLIENT_HERO_TILE_LABELS;
  return [
    tileFrom("openMatters", L.openMatters, data.openMatterCount, (count) => ({
      value: String(count),
    })),
    tileFrom("trust", L.trust, data.trustBalance, (trust) => ({
      value: formatCurrency(trust.totalHeld, defaultCurrency ?? undefined),
      hint: trustHint(trust, defaultCurrency),
    })),
    tileFrom(
      "outstanding",
      L.outstanding,
      outstandingResult(data.debtor, defaultCurrency),
      (tile) => tile
    ),
    tileFrom("fica", L.fica, data.ficaStatus, ficaTile),
  ].filter((tile): tile is HeroTile => tile !== null);
}
