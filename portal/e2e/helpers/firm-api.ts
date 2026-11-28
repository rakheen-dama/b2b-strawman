import { expect } from "@playwright/test";
import { todayInSA } from "@b2mash/shared/date";

/**
 * Phase 88 628G — firm-side setup for the portal suites: the run-unique rows the boot seed does not
 * carry (an information request to submit, a trust deposit) plus read-only seed lookups. Phase 89
 * 633C adds a court date and a prescription tracker (Day 75) — the spec cancels / interrupts them
 * again, which deletes their portal rows, so the client's Diary dates is empty for the other specs.
 *
 * Portal-local on purpose: the portal does not import from frontend/e2e (628B R-1). Mirrors
 * frontend/e2e/helpers/{api,seed}.ts. The boot-seed rows (compose/seed/seed.sh) are READ-ONLY for
 * specs (628F R-5): helpers here CREATE run-unique rows; they never edit or consume the seed's.
 * One exception to "run-unique": ensurePartPaidAcmeFeeNote() (Phase 89 632C) finds-or-creates ONE
 * stable Acme fee note by a notes marker, so a stack gains exactly one extra fee note across re-runs
 * — it never touches the seed's INV-0001 (still SENT for Day 45).
 * Every call asserts its answer, so a refused setup step fails the test where it happened.
 */
const BACKEND_URL = process.env.BACKEND_URL || "http://localhost:8081";
const MOCK_IDP_URL = process.env.MOCK_IDP_URL || "http://localhost:8090";
const ORG_SLUG = process.env.PORTAL_ORG_SLUG || "e2e-test-org";

/**
 * The boot seed, HAND-COPIED (the portal cannot import frontend/e2e — 628B R-1). Source of truth:
 * frontend/e2e/helpers/seed.ts (the names) and the compose/seed/** scripts that create the rows
 * (compose/seed/seed.sh and the scripts it runs). A rename or new row there MUST be mirrored here.
 */
export const SEED = {
  org: "e2e-test-org",
  orgName: "E2E Test Organization",
  client: "Acme Corp",
  contactEmail: "contact@acme.example.com",
  matter: "Website Redesign",
  trustAccount: "Mathebula & Partners Trust Account",
  /** The SENT fee note on Acme / Website Redesign (the DRAFT is not in the portal read model). */
  feeNoteSentNumber: "INV-0001",
  /** Item of the SENT information request REQ-0001 (read-only for the portal suite). */
  infoRequestItem: "Certified ID copy",
  /** The shared Statement of Account (StatementService file name). */
  statementFile:
    /^statement-of-account-website-redesign-\d{4}-\d{2}-\d{2}\.pdf$/,
} as const;

/** When this worker loaded the helpers: the 90-day files run in one worker (`workers: 1`). */
export const RUN_STARTED_AT = Date.now();

/** A per-run suffix for names / references: the portal suite is re-runnable on a populated stack. */
export const RUN_ID = RUN_STARTED_AT.toString(36).slice(-5);

let alice: Promise<string> | undefined;

/** Alice (owner) bearer token from the mock IDP (it reads only userId + orgSlug). */
function aliceToken(): Promise<string> {
  alice ??= (async () => {
    const res = await fetch(`${MOCK_IDP_URL}/token`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ userId: "user_e2e_alice", orgSlug: ORG_SLUG }),
    });
    if (!res.ok) throw new Error(`mock IDP /token → ${res.status}`);
    return ((await res.json()) as { access_token: string }).access_token;
  })();
  return alice;
}

/** A firm API call as Alice that must answer 2xx; returns the parsed body (null when empty). */
export async function firmApiOk<T>(
  path: string,
  init: { method?: string; body?: unknown } = {},
): Promise<T> {
  const method = init.method ?? "GET";
  const res = await fetch(`${BACKEND_URL}${path}`, {
    method,
    headers: {
      "Content-Type": "application/json",
      Authorization: `Bearer ${await aliceToken()}`,
      // 648B F-11: every trust write (the deposit below) requires an Idempotency-Key
      ...(method === "GET" ? {} : { "Idempotency-Key": crypto.randomUUID() }),
    },
    body: init.body === undefined ? undefined : JSON.stringify(init.body),
  });
  const text = await res.text();
  expect(
    res.ok,
    `${init.method ?? "GET"} ${path} → ${res.status} ${text}`,
  ).toBe(true);
  return (text ? JSON.parse(text) : null) as T;
}

/** The id of the one row of `path` that `pick` selects (bare array or Spring page body). */
async function idWhere<T extends { id: string }>(
  path: string,
  pick: (row: T) => boolean,
  what: string,
): Promise<string> {
  const body = await firmApiOk<T[] | { content: T[] }>(path);
  const hit = (Array.isArray(body) ? body : body.content).find(pick);
  expect(
    hit,
    `seed row ${what} via GET ${path} — is the stack seeded?`,
  ).toBeDefined();
  return hit!.id;
}

/** Acme Corp's client id. */
export const acmeId = () =>
  idWhere<{ id: string; name: string }>(
    "/api/clients?size=200",
    (c) => c.name === SEED.client,
    SEED.client,
  );

/** Website Redesign's matter id. */
export const websiteRedesignId = () =>
  idWhere<{ id: string; name: string }>(
    "/api/matters",
    (m) => m.name === SEED.matter,
    SEED.matter,
  );

/** The firm's GENERAL trust account id. */
export const trustAccountId = () =>
  idWhere<{ id: string; accountName: string }>(
    "/api/trust-accounts",
    (a) => a.accountName === SEED.trustAccount,
    SEED.trustAccount,
  );

/** The Acme portal contact's id. */
export const acmeContactId = async () =>
  idWhere<{ id: string; email: string }>(
    `/api/clients/${await acmeId()}/portal-contacts`,
    (c) => c.email === SEED.contactEmail,
    SEED.contactEmail,
  );

/**
 * A RECORDED trust deposit for Acme on Website Redesign (no approval step). The portal read model
 * syncs after commit (TrustLedgerPortalSyncService.onTrustTransactionRecorded) and the contact is
 * emailed "<org>: Trust account activity" (no magic-link token is minted).
 */
export async function recordAcmeDeposit(
  amount: number,
  description: string,
  reference: string,
): Promise<{ id: string; status: string }> {
  return firmApiOk<{ id: string; status: string }>(
    `/api/trust-accounts/${await trustAccountId()}/transactions/deposit`,
    {
      method: "POST",
      body: {
        clientId: await acmeId(),
        matterId: await websiteRedesignId(),
        amount,
        reference,
        description,
        transactionDate: todayInSA(),
      },
    },
  );
}

/**
 * A run-unique SENT information request to the Acme contact on Website Redesign with one required
 * FILE_UPLOAD item (body as compose/seed/lib/information-requests.sh). Sending mints one magic-link
 * token for the contact (cap 3 per contact per 5 min); a capped mint is caught server-side and the
 * request is still SENT.
 */
export async function sendAcmeInfoRequest(
  itemName: string,
): Promise<{ id: string; requestNumber: string; status: string }> {
  const created = await firmApiOk<{ id: string }>("/api/information-requests", {
    method: "POST",
    body: {
      clientId: await acmeId(),
      matterId: await websiteRedesignId(),
      portalContactId: await acmeContactId(),
      items: [
        {
          name: itemName,
          description: "Upload a certified copy of your ID document",
          responseType: "FILE_UPLOAD",
          required: true,
          fileTypeHints: "PDF, JPG, PNG",
          sortOrder: 0,
        },
      ],
    },
  });
  return firmApiOk<{ id: string; requestNumber: string; status: string }>(
    `/api/information-requests/${created.id}/send`,
    { method: "POST" },
  );
}

/** yyyy-MM-dd `days` after the yyyy-MM-dd date `iso` (zone-free UTC arithmetic). */
export function addDaysIso(iso: string, days: number): string {
  const [y, m, d] = iso.split("-").map(Number);
  return new Date(Date.UTC(y, m - 1, d + days)).toISOString().slice(0, 10);
}

/** yyyy-MM-dd `years` before `iso` (29 Feb normalises to 1 Mar — the result stays in range). */
function minusYearsIso(iso: string, years: number): string {
  const [y, m, d] = iso.split("-").map(Number);
  return new Date(Date.UTC(y - years, m - 1, d)).toISOString().slice(0, 10);
}

type FirmCourtDate = { id: string; status: string; scheduledDate: string };
type FirmPrescriptionTracker = {
  id: string;
  status: string;
  prescriptionDate: string;
};

/**
 * Phase 89 633C (§5b row 19) — a run-unique HEARING on Website Redesign (owned by Acme) carrying
 * firm-only judge / notes text the portal must never show (ADR-363 copy rule). A cancel keeps the
 * portal row, marked CANCELLED (D-130), so the caller moves a hearing it must clear out of the
 * default today..+60 window first (postponeCourtDate → cancelCourtDate on the new row), keeping
 * /deadlines empty for Day 7 and the responsive deadlines-list page; the firm rows stay (per run).
 */
export async function scheduleAcmeCourtDate(input: {
  courtName: string;
  courtReference: string;
  scheduledDate: string;
  judgeMagistrate: string;
  description: string;
}): Promise<FirmCourtDate> {
  return firmApiOk<FirmCourtDate>("/api/court-dates", {
    method: "POST",
    body: {
      matterId: await websiteRedesignId(),
      dateType: "HEARING",
      scheduledTime: "10:00:00",
      reminderDays: 7,
      ...input,
    },
  });
}

/** Cancels a court date (CANCELLED) — its portal deadline row stays, marked CANCELLED (D-130). */
export async function cancelCourtDate(
  id: string,
  reason: string,
): Promise<FirmCourtDate> {
  return firmApiOk<FirmCourtDate>(`/api/court-dates/${id}/cancel`, {
    method: "POST",
    body: { reason },
  });
}

/**
 * Postpones a court date to `newDate` (the original becomes POSTPONED — its portal row is deleted,
 * B4) and returns the NEW SCHEDULED court date, whose portal row carries `newDate`.
 */
export async function postponeCourtDate(
  id: string,
  newDate: string,
  reason: string,
): Promise<FirmCourtDate> {
  return firmApiOk<FirmCourtDate>(`/api/court-dates/${id}/postpone`, {
    method: "POST",
    body: { newDate, reason },
  });
}

/**
 * Phase 89 633C — a RUNNING GENERAL_3Y prescription on Website Redesign whose prescription date is
 * `due` (the cause of action is `due` − 3 years), with firm-only `notes`. The caller interrupts it
 * (interruptPrescription) — the portal row is deleted; the INTERRUPTED firm row stays (one per run).
 */
export async function startAcmePrescription(input: {
  due: string;
  notes: string;
}): Promise<FirmPrescriptionTracker> {
  return firmApiOk<FirmPrescriptionTracker>("/api/prescription-trackers", {
    method: "POST",
    body: {
      matterId: await websiteRedesignId(),
      causeOfActionDate: minusYearsIso(input.due, 3),
      prescriptionType: "GENERAL_3Y",
      notes: input.notes,
    },
  });
}

/** Interrupts a prescription tracker (INTERRUPTED) — its portal deadline row is deleted (B4). */
export async function interruptPrescription(
  id: string,
  interruptionDate: string,
  interruptionReason: string,
): Promise<FirmPrescriptionTracker> {
  return firmApiOk<FirmPrescriptionTracker>(
    `/api/prescription-trackers/${id}/interrupt`,
    {
      method: "POST",
      body: { interruptionDate, interruptionReason },
    },
  );
}

/** The stable notes marker of the 632C receipt fee note (find-or-create — never RUN_ID). */
export const RECEIPT_FEE_NOTE_MARKER = "Portal receipt case (632C)";
/** The payment reference of its one part payment. */
export const RECEIPT_PAYMENT_REFERENCE = "RCPT-632C";
/** Its part payment: 500.00 of a 2 000.00 fee note, so it stays PARTIALLY_PAID. */
export const RECEIPT_PART_PAYMENT = 500;

type FirmFeeNote = {
  id: string;
  invoiceNumber: string | null;
  status: string;
  notes: string | null;
  lines?: unknown[];
};

/**
 * Phase 89 632C (OQ #10, G88-F32) — the PARTIALLY_PAID Acme fee note the portal receipt case reads.
 * Find-or-create by RECEIPT_FEE_NOTE_MARKER (as compose/seed/lib/invoices.sh does for the seed's
 * fee notes): create + line if absent, then advance it from whatever state a previous run left —
 * DRAFT → approve, APPROVED → send (overrideWarnings:false), SENT → record the 500.00 EFT part
 * payment (reference RECEIPT_PAYMENT_REFERENCE). A PARTIALLY_PAID note is reused as is, so re-runs
 * add no rows. The receipt itself is written by PaymentReceiptListener after the payment commits.
 */
export async function ensurePartPaidAcmeFeeNote(): Promise<{
  id: string;
  invoiceNumber: string;
}> {
  const clientId = await acmeId();
  const existing = (
    await firmApiOk<FirmFeeNote[]>(`/api/invoices?clientId=${clientId}`)
  ).find((n) => n.notes === RECEIPT_FEE_NOTE_MARKER && n.status !== "VOID");

  let id: string;
  if (existing) {
    id = existing.id;
  } else {
    const created = await firmApiOk<FirmFeeNote>("/api/invoices", {
      method: "POST",
      body: {
        clientId,
        currency: "ZAR",
        notes: RECEIPT_FEE_NOTE_MARKER,
        paymentTerms: "Net 30",
      },
    });
    id = created.id;
  }

  let note = await firmApiOk<FirmFeeNote>(`/api/invoices/${id}`);
  if (note.status === "DRAFT" && (note.lines?.length ?? 0) === 0) {
    note = await firmApiOk<FirmFeeNote>(`/api/invoices/${id}/lines`, {
      method: "POST",
      body: {
        matterId: await websiteRedesignId(),
        description: "Consultation — portal receipt case",
        quantity: 1,
        unitPrice: 2000,
        sortOrder: 0,
      },
    });
  }
  if (note.status === "DRAFT") {
    note = await firmApiOk<FirmFeeNote>(`/api/invoices/${id}/approve`, {
      method: "POST",
    });
  }
  if (note.status === "APPROVED") {
    note = await firmApiOk<FirmFeeNote>(`/api/invoices/${id}/send`, {
      method: "POST",
      body: { overrideWarnings: false },
    });
  }
  if (note.status === "SENT") {
    note = await firmApiOk<FirmFeeNote>(`/api/invoices/${id}/payment`, {
      method: "POST",
      body: {
        amount: RECEIPT_PART_PAYMENT,
        paymentMethod: "EFT",
        paymentReference: RECEIPT_PAYMENT_REFERENCE,
      },
    });
  }
  expect(
    note.status,
    `632C receipt fee note ${note.invoiceNumber ?? id} state`,
  ).toBe("PARTIALLY_PAID");
  expect(note.invoiceNumber).toBeTruthy();
  return { id, invoiceNumber: note.invoiceNumber! };
}

/** A portal API GET as the signed-in contact (JWT from helpers/auth.ts getPortalJwt). */
export async function portalApiGet<T>(
  path: string,
  portalJwt: string,
): Promise<T> {
  const res = await fetch(`${BACKEND_URL}${path}`, {
    headers: { Authorization: `Bearer ${portalJwt}` },
  });
  expect(res.ok, `GET ${path} → ${res.status}`).toBe(true);
  return (await res.json()) as T;
}
