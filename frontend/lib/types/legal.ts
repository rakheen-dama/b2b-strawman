// Court date types
export type CourtDateType =
  | "HEARING"
  | "TRIAL"
  | "MOTION"
  | "MEDIATION"
  | "ARBITRATION"
  | "PRE_TRIAL"
  | "CASE_MANAGEMENT"
  | "TAXATION"
  | "OTHER";

export type CourtDateStatus = "SCHEDULED" | "POSTPONED" | "HEARD" | "CANCELLED";

export interface CourtDate {
  id: string;
  matterId: string;
  matterName: string;
  clientId: string;
  clientName: string;
  dateType: CourtDateType;
  scheduledDate: string; // ISO date "2026-03-15"
  scheduledTime: string | null; // "09:00"
  courtName: string;
  courtReference: string | null;
  judgeMagistrate: string | null;
  description: string | null;
  status: CourtDateStatus;
  outcome: string | null;
  /**
   * HEARD only: the status a reopen returns to (D-132) — SCHEDULED, or POSTPONED for a postponed
   * original. Null when unknown (an outcome recorded before it was tracked), so Reopen is not offered.
   */
  statusBeforeOutcome?: "SCHEDULED" | "POSTPONED" | null;
  reminderDays: number;
  createdBy: string;
  createdAt: string;
  updatedAt: string;
}

// Prescription types
export type PrescriptionType =
  | "GENERAL_3Y"
  | "DEBT_6Y"
  | "MORTGAGE_30Y"
  | "DELICT_3Y"
  | "CONTRACT_3Y"
  | "CUSTOM";

/** STOPPED: stopped by an override close (founder ruling 2026-11-29) — terminal, never restarted. */
export type PrescriptionStatus = "RUNNING" | "WARNED" | "INTERRUPTED" | "EXPIRED" | "STOPPED";

export interface PrescriptionTracker {
  id: string;
  matterId: string;
  matterName: string;
  clientId: string;
  clientName: string;
  causeOfActionDate: string; // ISO date
  prescriptionType: PrescriptionType;
  customYears: number | null;
  prescriptionDate: string; // ISO date — computed by backend
  interruptionDate: string | null;
  interruptionReason: string | null;
  status: PrescriptionStatus;
  notes: string | null;
  createdBy: string;
  createdAt: string;
  updatedAt: string;
}

// Conflict check types
export type ConflictCheckResult = "NO_CONFLICT" | "CONFLICT_FOUND" | "POTENTIAL_CONFLICT";

export type ConflictCheckType = "NEW_CLIENT" | "NEW_MATTER" | "PERIODIC_REVIEW";

export type ConflictResolution = "PROCEED" | "DECLINED" | "WAIVER_OBTAINED" | "REFERRED";

export interface ConflictMatch {
  // Legacy keys on purpose — ConflictCheckService.ConflictDetail is JSONB-persisted (PR #1601 Q2); do not rename until storage/wire split.
  // Nullable per match kind: client / matter-name matches carry no adverse party, and an adverse
  // party with no matter link carries no client, matter or relationship (G88-F38).
  adversePartyId: string | null;
  adversePartyName: string | null;
  projectId: string | null;
  projectName: string | null;
  customerId: string | null;
  customerName: string | null;
  relationship: string | null;
  matchType: string; // NAME_SIMILARITY, ID_NUMBER_EXACT, REGISTRATION_NUMBER_EXACT
  similarityScore: number;
  explanation: string;
}

export interface ConflictCheck {
  id: string;
  checkedName: string;
  checkedIdNumber: string | null;
  checkedRegistrationNumber: string | null;
  checkType: ConflictCheckType;
  result: ConflictCheckResult;
  conflictsFound: ConflictMatch[] | null;
  resolution: ConflictResolution | null;
  resolutionNotes: string | null;
  waiverDocumentId: string | null;
  checkedBy: string;
  resolvedBy: string | null;
  checkedAt: string;
  resolvedAt: string | null;
  clientId: string | null;
  matterId: string | null;
}

// Adverse party types
export type AdversePartyType =
  | "NATURAL_PERSON"
  | "COMPANY"
  | "TRUST"
  | "CLOSE_CORPORATION"
  | "PARTNERSHIP"
  | "GOVERNMENT"
  | "OTHER";

export interface AdverseParty {
  id: string;
  name: string;
  idNumber: string | null;
  registrationNumber: string | null;
  partyType: AdversePartyType;
  aliases: string | null;
  notes: string | null;
  linkedMatterCount: number;
  createdAt: string;
  updatedAt: string;
}

export type AdversePartyRelationship =
  | "OPPOSING_PARTY"
  | "WITNESS"
  | "CO_ACCUSED"
  | "RELATED_ENTITY"
  | "GUARANTOR";

export interface AdversePartyLink {
  id: string;
  adversePartyId: string;
  adversePartyName: string;
  matterId: string;
  matterName: string;
  clientId: string;
  clientName: string;
  relationship: AdversePartyRelationship;
  description: string | null;
  createdAt: string;
}

// Tariff types
export interface TariffSchedule {
  id: string;
  name: string;
  code: string;
  description: string | null;
  effectiveFrom: string;
  effectiveTo: string | null;
  active: boolean;
  itemCount: number;
  createdAt: string;
  updatedAt: string;
}

export interface TariffItem {
  id: string;
  scheduleId: string;
  itemNumber: string;
  description: string;
  unit: string;
  /** Amount in the base currency unit (e.g. Rands, not cents). Matches backend TariffItemResponse.amount. */
  amount: number;
  notes: string | null;
  createdAt: string;
  updatedAt: string;
}
