import "server-only";

import { api } from "@/lib/api/client";
import { matterPath } from "./paths";

// ---- Request types ----

export interface GenerateStatementRequest {
  periodStart: string; // ISO yyyy-MM-dd
  periodEnd: string; // ISO yyyy-MM-dd
  templateId?: string; // optional UUID; defaults to system statement-of-account slug
  // ADR-350: explicit client intent. Backend null → false; notifyClient implies share.
  shareWithClient?: boolean; // true → saved PORTAL (client can see it); false → INTERNAL
  notifyClient?: boolean; // true → one document-ready email is requested
}

// ---- Response types ----

export interface StatementSummary {
  totalFees: number;
  totalDisbursements: number;
  previousBalanceOwing: number;
  paymentsReceived: number;
  closingBalanceOwing: number;
  /** Null when `trustWithheld`: the trust figure is not available to this reader. */
  trustBalanceHeld: number | null;
  /**
   * The statement was generated without, or is read without, VIEW_TRUST (G89-F51): show
   * "Withheld", never a zero. Absent on older responses (treated as not withheld).
   */
  trustWithheld?: boolean;
  /**
   * FU-95-11: for a statement printing several trust accounts, the total held in trust over all of
   * them (general and section 86(4) money); `trustBalanceHeld` is then the general part of it.
   * Null for one account, for statements stored before this field, and when trust is withheld.
   */
  trustTotalHeldAllAccounts?: number | null;
}

export interface MatterRef {
  matterId: string;
  name: string;
}

export interface StatementResponse {
  id: string;
  templateId: string;
  generatedAt: string; // ISO datetime
  htmlPreview: string | null; // present only on POST 201
  pdfUrl: string;
  matter: MatterRef;
  summary: StatementSummary;
  periodStart: string | null; // ISO yyyy-MM-dd; null for a statement without a generation snapshot
  periodEnd: string | null; // ISO yyyy-MM-dd
  /** Prints trust money (G89-F52): downloadable only with VIEW_TRUST. */
  containsTrustData?: boolean;
}

export interface PaginatedStatementsResponse {
  content: StatementResponse[];
  page: {
    totalElements: number;
    totalPages: number;
    size: number;
    number: number;
  };
}

// ---- API functions ----

export async function generateStatement(
  projectId: string,
  req: GenerateStatementRequest
): Promise<StatementResponse> {
  return api.post<StatementResponse>(matterPath(projectId, "statements"), req);
}

export async function listStatements(
  projectId: string,
  page: number = 0,
  size: number = 20
): Promise<PaginatedStatementsResponse> {
  const search = new URLSearchParams();
  search.set("page", String(page));
  search.set("size", String(size));
  return api.get<PaginatedStatementsResponse>(
    `${matterPath(projectId, "statements")}?${search.toString()}`
  );
}

export async function getStatement(projectId: string, id: string): Promise<StatementResponse> {
  return api.get<StatementResponse>(matterPath(projectId, `statements/${id}`));
}
