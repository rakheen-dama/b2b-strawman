// Dashboard API response types

import type {
  IntegrityFlagCode,
  IntegritySeverity,
  TrustAccountStatus,
  TrustAccountType,
  TrustCreditorBreakdown,
} from "@/lib/types/trust";

export interface TrendPoint {
  period: string;
  value: number;
}

// Firm KPI row (Phase 90 640A, arch §15.3.4) — mirrors backend dashboard/dto/{KpiValues,KpiResponse}.

/** KPI values for one window (`previousPeriod` = the equal-length window before `from`). */
export interface KpiValues {
  /** Point-in-time — no delta. */
  activeMatterCount: number;
  totalHoursLogged: number;
  /**
   * null when redacted (caller not admin/owner by role — current AND previous period, P1) or no
   * hours logged in the window.
   */
  billablePercent: number | null;
  /** Point-in-time — no delta. */
  overdueTaskCount: number;
  /** Always null at HEAD (R1) — never rendered. */
  averageMarginPercent: number | null;
}

/** GET /api/dashboard/kpis?from&to (yyyy-MM-dd; firm-wide for every caller). */
export interface KpiResponse extends KpiValues {
  /**
   * Hours per period ending at `to`, sparse (no row for a period with no time). A ≤ 90-day window
   * is weekly: `period` = ISO week "IYYY-Www" — zero-fill with `zeroFillTrend` (lib/kpi.ts).
   */
  trend: TrendPoint[];
  previousPeriod: KpiValues | null;
}

export interface MatterHealth {
  matterId: string;
  matterName: string;
  clientName: string | null;
  healthStatus: "HEALTHY" | "AT_RISK" | "CRITICAL" | "UNKNOWN";
  healthReasons: string[];
  tasksDone: number;
  tasksTotal: number;
  completionPercent: number;
  budgetConsumedPercent: number | null;
  hoursLogged: number;
}

export interface CrossMatterActivityItem {
  eventId: string;
  eventType: string;
  description: string;
  actorName: string;
  matterId: string;
  matterName: string;
  occurredAt: string;
}

export interface PersonalUtilization {
  totalHours: number;
  billableHours: number;
  billablePercent: number;
}

export interface PersonalMatterBreakdown {
  matterId: string;
  matterName: string;
  hours: number;
  percent: number;
}

export interface PersonalDeadline {
  taskId: string;
  taskName: string;
  matterName: string;
  dueDate: string;
}

export interface PersonalDashboardResponse {
  utilization: PersonalUtilization;
  matterBreakdown: PersonalMatterBreakdown[];
  overdueTaskCount: number;
  upcomingDeadlines: PersonalDeadline[];
  trend: TrendPoint[];
}

// Matter health detail (from GET /api/matters/{id}/health)
export interface MatterHealthDetail {
  healthStatus: "HEALTHY" | "AT_RISK" | "CRITICAL" | "UNKNOWN";
  healthReasons: string[];
  metrics: MatterHealthMetrics;
}

export interface MatterHealthMetrics {
  tasksDone: number;
  tasksInProgress: number;
  tasksTodo: number;
  tasksOverdue: number;
  totalTasks: number;
  completionPercent: number;
  budgetConsumedPercent: number | null;
  hoursThisPeriod: number;
  daysSinceLastActivity: number;
}

// Task summary (from GET /api/matters/{id}/task-summary)
export interface TaskSummaryResponse {
  todo: number;
  inProgress: number;
  done: number;
  cancelled: number;
  total: number;
  overdueCount: number;
}

// Member hours (from GET /api/matters/{id}/member-hours)
export interface MemberHoursEntry {
  memberId: string;
  memberName: string;
  totalHours: number;
  billableHours: number;
}

// Legal-native home reads (Phase 87 614A/614B, arch §12.2.6). Nulls are sent as JSON null.

/** GET /api/dashboard/unbilled-wip — one fee earner's unbilled (billable, not invoiced) time. */
export interface FeeEarnerWip {
  memberId: string;
  memberName: string;
  minutes: number;
  /** null when the response is redacted. */
  value: number | null;
  /** yyyy-MM-dd — oldest unbilled entry. */
  oldestEntryDate: string;
}

export interface UnbilledWipResponse {
  /** yyyy-MM-dd (server date). */
  asOf: string;
  /** Org default currency. */
  currency: string;
  /** Redacted: the caller's own minutes, never the firm total. */
  totalMinutes: number;
  totalValue: number | null;
  /** null when redacted OR module `disbursements` off — hide the line. */
  unbilledDisbursementTotal: number | null;
  /** Value desc, minutes desc, name. Redacted: caller's own row only (may be empty). */
  byFeeEarner: FeeEarnerWip[];
  redacted: boolean;
}

/** `FicaStatusProjector.isOutstanding` (Phase 93 655B adds ATTESTED_REVIEW). */
export type FicaOutstandingStatus = "NOT_STARTED" | "IN_PROGRESS" | "ATTESTED_REVIEW";

export interface FicaOutstandingClient {
  clientId: string;
  clientName: string;
  lifecycleStatus: "ONBOARDING" | "ACTIVE";
  ficaStatus: FicaOutstandingStatus;
  /** null when FICA has not been started. */
  requestId: string | null;
  /** ISO instant — lifecycleStatusChangedAt ?? createdAt. */
  openedAt: string;
  daysOutstanding: number;
}

/** GET /api/dashboard/fica-outstanding?limit= (CUSTOMER_MANAGEMENT). */
export interface FicaOutstandingResponse {
  outstandingCount: number;
  totalActiveClients: number;
  /** Top `limit` by daysOutstanding desc, then name. */
  clients: FicaOutstandingClient[];
  limit: number;
}

/** Mirrors `TrustPositionResponse.TrustAccountRef` (pinned): an open trust account of the firm. */
export interface TrustAccountRef {
  id: string;
  accountName: string;
  isPrimary: boolean;
  /** At most one: the account screens open on (679A, ADR-405). */
  isDefault: boolean;
  accountType: TrustAccountType;
  status: TrustAccountStatus;
  /** Null when the number is too short to mask. */
  accountNumberLast4: string | null;
}

/** GET /api/dashboard/trust-position (VIEW_TRUST + module trust_accounting; 404 = no account). */
export interface TrustPositionResponse {
  trustAccountId: string;
  accountName: string;
  bankName: string;
  cashbookBalance: number;
  /** Client ledgers (general). */
  clientLedgerTotal: number;
  /** Every trust creditor as at today; `total` is the creditor side of EQ-2 (646D). */
  creditorBreakdown: TrustCreditorBreakdown;
  /** cashbookBalance − creditorBreakdown.total; 0 = balanced (EQ-2). */
  difference: number;
  lastReconciliationPeriodEnd: string | null;
  lastReconciliationStatus: "DRAFT" | "COMPLETED" | null;
  lastReconciliationBalanced: boolean | null;
  daysSinceReconciliation: number | null;
  pendingApprovalCount: number;
  accounts: TrustAccountRef[];
  /** The account's integrity check as at today (649C, ruling D-3). */
  integrity: TrustIntegritySummary;
}

/** Mirrors `TrustPositionResponse.FlagCount` — one raised flag and its number of subjects (≥ 1). */
export interface TrustIntegrityFlagCount {
  code: IntegrityFlagCode;
  severity: IntegritySeverity;
  count: number;
}

/** Mirrors `TrustPositionResponse.IntegritySummary`; `balanced` when no flag is BLOCKING. */
export interface TrustIntegritySummary {
  balanced: boolean;
  flags: TrustIntegrityFlagCount[];
}

/** One month of GET /api/dashboard/trust-balance-trend (oldest → newest). */
export interface TrustBalanceTrendPoint {
  /** "2026-06" (YearMonth). */
  month: string;
  /** yyyy-MM-dd — month end, or `asOf` for the current month. */
  periodEnd: string;
  cashbookBalance: number;
  /** Every trust creditor (646D; field name kept — shape unchanged, §16.4.4). */
  clientLedgerTotal: number;
  /** true only for the current month ("to date"). */
  partial: boolean;
}

/** GET /api/dashboard/trust-balance-trend?accountId&months (VIEW_TRUST + module; 404 = no account). */
export interface TrustBalanceTrendResponse {
  trustAccountId: string;
  accountName: string;
  /** Org default currency (trust accounts carry none). */
  currency: string;
  /** yyyy-MM-dd, SA business date. */
  asOf: string;
  openingCashbookBalance: number;
  /** Every trust creditor before the window (646D; field name kept — shape unchanged). */
  openingClientLedgerTotal: number;
  months: TrustBalanceTrendPoint[];
  accounts: TrustAccountRef[];
  /** 657D: yyyy-MM-dd cutover date of a taken-on account (months start at its month), else null. */
  takenOnAt: string | null;
}
