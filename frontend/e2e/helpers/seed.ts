/**
 * The E2E boot seed (`compose/seed/seed.sh`) as seen by the default-config specs (Phase 88 628F).
 *
 * The seed rows are READ-ONLY for specs (628F R-5): the legal suites, the portal 90-day suite and
 * `scripts/regression-test.sh` read the same rows, and default-config spec files run in parallel
 * workers. A test that changes state creates its own run-unique entity; a shared setting a test
 * must change is restored in `afterAll`; never assert global counts.
 *
 * Look the seed rows up by exact name, never `find(c => c.lifecycleStatus === "ACTIVE")`: sibling
 * spec files create ACTIVE clients of their own.
 */
import { apiOk } from "./api";

export const SEED = {
  org: "e2e-test-org",
  /** ACTIVE, address 1 Long Street, Cape Town 8001 ZA; portal contact auto-provisioned. */
  client: "Acme Corp",
  contactEmail: "contact@acme.example.com",
  /** Acme Corp's matter. Carries the seeded fee notes, information request and Statement of Account. */
  matter: "Website Redesign",
  /** The seeded GENERAL trust account (primary in the default seed; the default seed stays single-account). */
  trustAccount: "Mathebula & Partners Trust Account",
  /** Fee notes on Acme Corp / Website Redesign, recognised by their notes. */
  feeNoteDraftNotes: "E2E seed fee note — draft",
  feeNoteSentNotes: "E2E seed fee note — sent",
  /** Item of the SENT information request to the Acme portal contact. */
  infoRequestItem: "Certified ID copy",
} as const;

/**
 * The Phase 95 two-account fixture (684A, task 684.1). NOT seeded: the default seed stays
 * single-account (every other suite proves a one-account firm sees no change), and
 * `tests/legal-lifecycle/trust-two-accounts.spec.ts` creates this fixture in the browser on a fresh
 * stack — B and I in Settings → Trust accounting, A's opened date moved back with Edit. The client
 * and matter are API set-up (628F R-5), as in the exit month. Labels are `trustAccountLabel`'s
 * "{name} · ••••{last4}". B's name must not contain A's: the chip and switcher assertions are
 * substring matches. Ids of a run: `qa_cycle/evidence/phase95-exit/fixture.md`.
 */
export const TWO_ACCOUNTS = {
  /** A — the seeded primary GENERAL account (`SEED.trustAccount`, no. 0123456789). */
  a: {
    name: SEED.trustAccount,
    label: "Mathebula & Partners Trust Account · ••••6789",
  },
  /** B — a second GENERAL (banking) account, not primary when created. */
  b: {
    name: "Second Banking Trust Account",
    bank: "Standard Bank",
    branch: "051001",
    number: "6200009911",
    label: "Second Banking Trust Account · ••••9911",
  },
  /** I — a section 86(4) investment account (basis: invested on a client's instruction). */
  investment: {
    name: "Section 86(4) investment — Mlambo",
    bank: "Standard Bank",
    branch: "051001",
    number: "62000000077",
    label: "Section 86(4) investment — Mlambo · ••••0077",
  },
  client: {
    name: "Mlambo Family Trust",
    email: "mlambo.family.trust@two-accounts.example.com",
  },
  matter: "Mlambo — property transfer",
  task: "Property transfer — draft the deed of transfer",
} as const;

type Named = { id: string; name: string };

async function idByName(path: string, name: string): Promise<string> {
  // Some list endpoints answer a bare array, others a Spring page ({ content: [...] })
  const body = await apiOk<Named[] | { content: Named[] }>(path);
  const list = Array.isArray(body) ? body : body.content;
  const hit = list.find((r) => r.name === name);
  if (!hit) throw new Error(`seed row "${name}" not found via GET ${path} — is the stack seeded?`);
  return hit.id;
}

/** Acme Corp's client id. */
export function acmeId(): Promise<string> {
  return idByName("/api/clients?size=200", SEED.client);
}

/** Website Redesign's matter id. */
export function websiteRedesignId(): Promise<string> {
  return idByName("/api/matters", SEED.matter);
}
