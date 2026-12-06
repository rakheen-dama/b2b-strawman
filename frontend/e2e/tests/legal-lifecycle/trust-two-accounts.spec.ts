/**
 * Phase 95 exit gate — a balanced month with two trust banking accounts (slice 684A, task 684.2;
 * requirements E7; architecture §20.11 684A).
 *
 * One firm, two open banking accounts — A (the seeded primary) and B — and one section 86(4)
 * investment account I, all driven in the browser on a fresh stack:
 *  - deposits on A and on B for the same client (A from Transactions?account=A; B from the client's
 *    Trust tab, the chooser defaulting to A and switched to B);
 *  - a payment on B approved by Bob from Awaiting approval (the firm-wide list);
 *  - a fee transfer from the client's Trust tab into the chosen account (B);
 *  - an s86(4) placement funded from B (Investments → All banking accounts → B);
 *  - an unidentified deposit on B, recorded from B's statement in the wizard;
 *  - B, A and I reconciled and locked separately; "Trust creditors, all accounts" ties and the
 *    firm list is stored;
 *  - the client's Trust tab, SoA and CTS show both accounts and the total;
 *  - B made primary; A's close refused while the client holds money there, accepted at zero; A then
 *    visible read-only; foreign / wrong-type `?account=` ids show the default (B) with the notice;
 *  - Carol (member) sees all of it read-only.
 *
 * Every figure is worked out by hand before the run (qa_cycle/evidence/phase95-exit/fixture.md) and
 * asserted literally: a mismatch is a product defect to report (found.md), never a spec edit.
 *
 * Order (P-1 (a), 683B): every entry dated in the month is posted BEFORE the first lock — B is
 * reconciled first because its unidentified deposit is recorded inside its reconciliation — and I is
 * locked too (the firm list is stored only when every account open in the month is locked). The
 * payment that empties A is dated today (after the month), so it is never a late entry; every
 * posting dialog asserts it shows no locked-month warning.
 *
 * Fixture (684.1, D-232): created here in the browser, not seeded — `TWO_ACCOUNTS` in
 * helpers/seed.ts; the client, matter, task and rate are API set-up (628F R-5, exit-month
 * precedent); every money, account, approval, reconciliation and close action is in the browser.
 *
 * Own Playwright project `two-accounts` (P-16), single-shot per stack — fresh stack only; after
 * this spec `e2e-reseed.sh` is unsupported (A is closed, B primary: the seed's trust step fails,
 * D-245), so tear the stack down and bring it up again:
 *   bash compose/scripts/e2e-down.sh && bash compose/scripts/e2e-up.sh
 *   PLAYWRIGHT_BASE_URL=http://localhost:3001 EXIT_MONTH_EVIDENCE_DIR=<dir> pnpm test:e2e:two-accounts
 * Evidence (CSVs as generated, screenshots) goes to EXIT_MONTH_EVIDENCE_DIR (helpers/trust-balanced-month.ts).
 */
import { randomUUID } from "node:crypto";
import path from "node:path";
import { test, expect, type BrowserContext, type Locator, type Page } from "@playwright/test";
import { todayInSA } from "@b2mash/shared/date";
import {
  apiOk,
  createActiveClient,
  createMatter,
  createMatterRate,
  createTask,
  memberNamed,
} from "../../helpers/api";
import {
  BASE,
  escapeRegExp,
  isoDate,
  openGroupedTab,
  openMatter,
} from "../../helpers/legal-depth-ii";
import {
  feeNoteTotalsRow,
  generateFeeNoteDraft,
  logTimeOnTask,
  openClientFeeNotes,
  openFeeNote,
  randPattern,
} from "../../helpers/legal-lifecycle";
import { TWO_ACCOUNTS } from "../../helpers/seed";
import {
  bankLine,
  csvFile,
  ddFor,
  evidenceDir,
  evidenceShot,
  exitMonth,
  type ExitMonth,
  firmSession,
  idFromTestId,
  randExact,
  randIn,
  statCardValue,
  txRowByRef,
} from "../../helpers/trust-balanced-month";

// ── The month (once per run, in beforeAll — before any write; refuses near SA midnight) ───────
let M: ExitMonth;
/** The SA business date of the run (the payment that empties A is dated today, after the month). */
let TODAY: string;

const A = TWO_ACCOUNTS.a;
const B = TWO_ACCOUNTS.b;
const I = TWO_ACCOUNTS.investment;
const CLIENT = TWO_ACCOUNTS.client;
const MATTER = TWO_ACCOUNTS.matter;
const TASK = TWO_ACCOUNTS.task;

// ── The worked figures (fixture.md; asserted literally) ──────────────────────────────────────
interface ReconFigures {
  bank: string;
  cashbook: string;
  trustCreditors: string;
  clientLedgers: string;
  /** null = the row is not shown (zero). */
  investmentCreditors: string | null;
  fund: string;
  unidentified: string;
}

const FIG = {
  /** D-7 precedent: 4 h × R 2 000,00 + 15 % VAT. */
  feeNoteTotal: "9 200,00",
  feeNoteBalanceAfterTransfer: "4 200,00",
  /** B: 60 000 − 10 000 − 5 000 − 20 000 + 1 500 (unidentified) = 26 500 = 25 000 + 1 500. */
  b: {
    bank: "26 500,00",
    cashbook: "26 500,00",
    trustCreditors: "26 500,00",
    clientLedgers: "25 000,00",
    investmentCreditors: null,
    fund: "0,00",
    unidentified: "1 500,00",
  } satisfies ReconFigures,
  /** A: the one deposit. */
  a: {
    bank: "100 000,00",
    cashbook: "100 000,00",
    trustCreditors: "100 000,00",
    clientLedgers: "100 000,00",
    investmentCreditors: null,
    fund: "0,00",
    unidentified: "0,00",
  } satisfies ReconFigures,
  /** I: the s86(4) placement funded from B. */
  i: {
    bank: "20 000,00",
    cashbook: "20 000,00",
    trustCreditors: "20 000,00",
    clientLedgers: "0,00",
    investmentCreditors: "20 000,00",
    fund: "0,00",
    unidentified: "0,00",
  } satisfies ReconFigures,
  /** Trust creditors, all accounts: 100 000 + 25 000 + 20 000 + 1 500 = 126 500 + 20 000. */
  firm: {
    creditors: "146 500,00",
    banking: "126 500,00",
    investment: "20 000,00",
    difference: "0,00",
  },
  /** The client: A 100 000; B general 25 000 + invested 20 000 = 45 000; total 145 000. */
  client: {
    total: "145 000,00",
    a: { general: "100 000,00", total: "100 000,00" },
    b: { general: "25 000,00", invested: "20 000,00", total: "45 000,00" },
  },
} as const;

// ── Run state (ids and references captured along the way) ────────────────────────────────────
interface RunState {
  aId: string;
  bId: string;
  iId: string;
  clientId: string;
  matterId: string;
  feeNoteId: string;
  investmentId: string;
  invRef: string;
}
const state: Partial<RunState> = {};
function need<K extends keyof RunState>(key: K): RunState[K] {
  const value = state[key];
  if (value === undefined)
    throw new Error(`run state "${key}" was not recorded by an earlier step`);
  return value as RunState[K];
}
const acctA = () => ({ id: need("aId"), label: A.label });
const acctB = () => ({ id: need("bId"), label: B.label });
type Acct = { id: string; label: string };

// ── Sessions: Alice (owner) records and reconciles; Bob (admin) approves; Carol (member) reads ─
let aliceCtx: BrowserContext;
let bobCtx: BrowserContext;
let carolCtx: BrowserContext | undefined;
let alice: Page;
let bob: Page;
let carol: Page | undefined;

interface TrustAccountRow {
  id: string;
  accountName: string;
  accountType: string;
  investmentBasis: string | null;
  isPrimary: boolean;
  isDefault: boolean;
  status: string;
  openedDate: string;
}

function accountsByName(rows: TrustAccountRow[], name: string): TrustAccountRow {
  const hit = rows.filter((r) => r.accountName === name);
  expect(hit, `exactly one trust account "${name}"`).toHaveLength(1);
  return hit[0];
}

// ── Spec-local helpers (UI) ──────────────────────────────────────────────────────────────────

/** Trust → Transactions on `account` (null = no ?account=, the default), narrowed by URL filters. */
async function openTransactions(
  page: Page,
  account: Acct | null,
  filters: Record<string, string>
): Promise<void> {
  const query = new URLSearchParams({ ...(account ? { account: account.id } : {}), ...filters });
  await page.goto(`${BASE}/trust-accounting/transactions?${query}`);
  await expect(page.getByRole("heading", { level: 1, name: "Transactions" })).toBeVisible({
    timeout: 30_000,
  });
  if (account) {
    await expect(page.getByTestId("trust-account-chip")).toContainText(account.label);
  }
}

/** The single row of `reference` on `date` on `account` (page reloaded), with `status`. */
async function rowId(
  page: Page,
  account: Acct,
  reference: string,
  date: string,
  status: string
): Promise<string> {
  await openTransactions(page, account, { dateFrom: date, dateTo: date });
  const row = txRowByRef(page, reference);
  await expect(row, `one transaction "${reference}" on ${date}`).toHaveCount(1, {
    timeout: 15_000,
  });
  await expect(row).toContainText(status);
  return idFromTestId(row, "transaction-row-");
}

type ClientPosting = "Deposit" | "Payment";

/**
 * Fills an open Record Deposit / Record Payment dialog and records. The dialog names `account`
 * (Into / From) and shows no locked-month warning (P-1 (a): never a late entry in this run).
 * `clientPrefilled`: opened from the client's Trust tab, so the client is set and locked.
 */
async function fillClientPosting(
  page: Page,
  dialog: Locator,
  kind: ClientPosting,
  account: Acct,
  o: { amount: string; reference: string; date: string; clientPrefilled: boolean }
): Promise<void> {
  await expect(dialog.getByTestId("dialog-account-line")).toHaveText(
    `${kind === "Deposit" ? "Into" : "From"}: ${account.label}`
  );
  const k = kind.toLowerCase();
  if (o.clientPrefilled) {
    await expect(dialog.getByTestId(`trust-${k}-customer-trigger`)).toContainText(CLIENT.name);
  } else {
    await dialog.getByTestId(`trust-${k}-customer-trigger`).click();
    await page
      .getByRole("option", { name: new RegExp(`^${escapeRegExp(CLIENT.name)}(\\s|$)`) })
      .click();
  }
  const matterTrigger = dialog.getByTestId(`trust-${k}-matter-trigger`);
  await expect(matterTrigger).toBeEnabled({ timeout: 15_000 });
  await matterTrigger.click();
  await page.getByRole("option", { name: new RegExp(escapeRegExp(MATTER)) }).click();
  await dialog.getByLabel("Amount", { exact: true }).fill(o.amount);
  await dialog.getByLabel("Reference", { exact: true }).fill(o.reference);
  await dialog.getByLabel("Transaction Date").fill(o.date);
  await expect(dialog.getByTestId("locked-month-warning")).toHaveCount(0);
  await dialog.getByRole("button", { name: `Record ${kind}`, exact: true }).click();
  await expect(dialog).toBeHidden({ timeout: 20_000 });
}

/** Record Deposit / Payment from Trust → Transactions?account=…; returns the row id. */
async function recordClientPosting(
  page: Page,
  account: Acct,
  kind: ClientPosting,
  o: { amount: string; reference: string; date: string }
): Promise<string> {
  await openTransactions(page, account, { dateFrom: o.date, dateTo: o.date });
  await page.getByTestId("record-transaction-button").click();
  await page.getByRole("menuitem", { name: `Record ${kind}`, exact: true }).click();
  const dialog = page.getByRole("dialog", { name: `Record ${kind}` });
  await expect(dialog).toBeVisible();
  await fillClientPosting(page, dialog, kind, account, { ...o, clientPrefilled: false });
  // A deposit never waits for approval; a payment does (TrustTransactionType)
  return rowId(
    page,
    account,
    o.reference,
    o.date,
    kind === "Deposit" ? "RECORDED" : "AWAITING APPROVAL"
  );
}

/** Bob approves `txId` on its account's transactions page (filtered to its date). */
async function bobApproves(account: Acct, txId: string, date: string): Promise<void> {
  await openTransactions(bob, account, { dateFrom: date, dateTo: date });
  const row = bob.getByTestId(`transaction-row-${txId}`);
  await expect(row).toContainText("AWAITING APPROVAL");
  await bob
    .getByTestId(`approval-actions-${txId}`)
    .getByRole("button", { name: "Approve", exact: true })
    .click();
  await expect(bob.getByText("Transaction approved", { exact: true })).toBeVisible({
    timeout: 20_000,
  });
  await openTransactions(bob, account, { dateFrom: date, dateTo: date });
  await expect(row).toContainText("APPROVED");
  await expect(row).not.toContainText("AWAITING");
}

/** Trust → Awaiting approval (firm-wide, 680A). */
async function openApprovals(page: Page): Promise<void> {
  await page.goto(`${BASE}/trust-accounting/approvals`);
  await expect(page.getByTestId("approvals-page")).toBeVisible({ timeout: 30_000 });
  await expect(page.getByRole("heading", { level: 1, name: "Awaiting approval" })).toBeVisible();
}

/**
 * The client's Fees → Trust tab: the Trust Balance card, settled. `trustOnly`: a member (Carol)
 * sees no other Fees sub-tab, so the group trigger is the Trust tab itself (no sub-tab menu).
 */
async function openClientTrustTab(page: Page, trustOnly = false): Promise<Locator> {
  await page.goto(`${BASE}/clients/${need("clientId")}`);
  await expect(page.getByRole("heading", { level: 1, name: CLIENT.name })).toBeVisible({
    timeout: 30_000,
  });
  if (trustOnly) {
    await page.getByTestId("tab-group-finance").filter({ visible: true }).click();
  } else {
    await openGroupedTab(page, "finance", "trust");
  }
  const card = page.getByTestId("trust-balance-card");
  await expect(card.getByTestId("trust-balance-primary")).toBeVisible({ timeout: 30_000 });
  return card;
}

/** On the Trust card, the "Trust account" chooser: asserts what it shows, then picks `label`. */
async function chooseAccount(page: Page, card: Locator, shows: string, label: string) {
  const chooser = card.getByTestId("trust-tab-account-chooser");
  await expect(chooser).toContainText(shows, { timeout: 15_000 });
  await chooser.click();
  await page.getByRole("option", { name: label, exact: true }).click();
  await expect(chooser).toContainText(label);
}

/** Approves the open draft fee note and sends it (copied from trust-balanced-month.spec.ts). */
async function approveAndSend(page: Page): Promise<void> {
  const main = page.locator("main");
  await expect(page.getByRole("heading", { level: 1, name: "Draft fee note" })).toBeVisible();
  await main.getByRole("button", { name: "Approve", exact: true }).click();
  await expect(main.getByText("Approved", { exact: true })).toBeVisible({ timeout: 15_000 });
  await expect(page.getByRole("heading", { level: 1, name: "Draft fee note" })).toHaveCount(0);
  await main.getByRole("button", { name: "Send fee note" }).click();
  const override = page.getByTestId("send-override-dialog");
  const sent = main.getByText("Sent", { exact: true });
  // Deterministic wait for either state before branching (AUTOMATION-NOTES › Assertion rules)
  await expect(sent.or(override).first()).toBeVisible({ timeout: 15_000 });
  if (await override.isVisible()) {
    await override.getByRole("button", { name: "Send Anyway" }).click();
  }
  await expect(sent).toBeVisible({ timeout: 15_000 });
}

/** Settings → Fees & trust → Trust accounting. */
async function openTrustSettings(page: Page): Promise<Locator> {
  await page.goto(`${BASE}/settings/fees?tab=trust-accounting`);
  const section = page.getByTestId("trust-accounts-section");
  await expect(section).toBeVisible({ timeout: 30_000 });
  return section;
}

/** Add Trust Account in Settings: a General account (box visible, unticked) or a s86(4) one. */
async function createAccount(
  page: Page,
  acct: { name: string; bank: string; branch: string; number: string },
  kind: "General" | "Investment"
): Promise<void> {
  const section = await openTrustSettings(page);
  await page.getByTestId("add-trust-account-button").click();
  const dialog = page.getByTestId("create-trust-account-dialog");
  await expect(dialog).toBeVisible();
  await dialog.getByLabel("Account Name", { exact: true }).fill(acct.name);
  await dialog.getByLabel("Bank Name", { exact: true }).fill(acct.bank);
  await dialog.getByLabel("Branch Code", { exact: true }).fill(acct.branch);
  await dialog.getByLabel("Account Number", { exact: true }).fill(acct.number);
  const primary = dialog.getByRole("checkbox", { name: "Set as primary trust account" });
  if (kind === "General") {
    // GENERAL is the default type; the firm has a primary (A), so the box starts unticked (678A)
    await expect(dialog.getByTestId("trust-account-type-select")).toContainText("General");
    await expect(primary).toBeVisible();
    await expect(primary).not.toBeChecked();
    await expect(
      dialog.getByText("The primary account is used by default for dashboards and reporting.", {
        exact: true,
      })
    ).toBeVisible();
  } else {
    // Type first: the basis select exists only for an investment account
    await dialog.getByTestId("trust-account-type-select").click();
    await page.getByRole("option", { name: "Investment", exact: true }).click();
    await dialog.getByTestId("trust-account-basis-select").click();
    await page
      .getByRole("option")
      .filter({ hasText: "Section 86(4) — invested on a client's instruction" })
      .click();
    // Only a banking account can be primary: no box for an investment account (678A, AC-7)
    await expect(primary).toHaveCount(0);
  }
  await dialog.getByLabel("Opened Date", { exact: true }).fill(M.d(1));
  await dialog.getByRole("button", { name: "Create Account", exact: true }).click();
  await expect(dialog).toBeHidden({ timeout: 20_000 });
  await page.reload();
  await expect(section).toContainText(acct.name, { timeout: 15_000 });
}

// ── Statements (Standard Bank CSV; the first line must contain "Standard Bank") ──────────────

const csvRow = (...cols: string[]) => cols.join(",");
const csvLines = (rows: string[]) => rows.join("\n") + "\n";
const HEADER = "Date,Description,Reference,Amount,Balance";

/** A: the one deposit. No Fund interest or bank charge, so A can be emptied and closed. */
function statementA(m: ExitMonth): string {
  return csvLines([
    "Standard Bank Trust Account - A",
    HEADER,
    csvRow(m.d(1), "Opening Balance", "", "0.00", "0.00"),
    csvRow(m.d(2), "DEPOSIT MLAMBO FAMILY TRUST", "DEP-A-001", "100000.00", "100000.00"),
  ]);
}

/** B: deposit, payment, fee transfer, the placement, and a cash deposit nobody posted. */
function statementB(m: ExitMonth, invRef: string): string {
  return csvLines([
    "Standard Bank Trust Account - B",
    HEADER,
    csvRow(m.d(1), "Opening Balance", "", "0.00", "0.00"),
    csvRow(m.d(3), "DEPOSIT MLAMBO FAMILY TRUST", "DEP-B-001", "60000.00", "60000.00"),
    csvRow(m.d(5), "EFT PAYMENT CONVEYANCER", "PAY-B-001", "-10000.00", "50000.00"),
    csvRow(m.d(6), "TRANSFER TO BUSINESS ACC", "FT-B-001", "-5000.00", "45000.00"),
    csvRow(m.d(8), "TRANSFER TO INVESTMENT MLAMBO", invRef, "-20000.00", "25000.00"),
    csvRow(m.d(20), "CASH DEPOSIT BRANCH 0099", "", "1500.00", "26500.00"),
  ]);
}

/** I: the placement arriving from B. */
function statementI(m: ExitMonth, invRef: string): string {
  return csvLines([
    "Standard Bank Trust Investment Account - Mlambo",
    HEADER,
    csvRow(m.d(1), "Opening Balance", "", "0.00", "0.00"),
    csvRow(m.d(8), "TRANSFER FROM TRUST", invRef, "20000.00", "20000.00"),
  ]);
}

// ── Reconciliation wizard ────────────────────────────────────────────────────────────────────

/**
 * Wizard steps 1–3 for `account` (opened with ?account=, never switched mid-work: a switch asks a
 * native confirm) with period end = the month's last day: upload, auto-match, open the review.
 */
async function reconcile(
  page: Page,
  o: {
    account: Acct;
    csv: { name: string; text: string };
    imported: number;
    period: [string, string];
    autoMatched: number;
    remaining: number;
  }
): Promise<void> {
  await page.goto(`${BASE}/trust-accounting/reconciliation/new?account=${o.account.id}`);
  await expect(page.getByTestId("step-select")).toBeVisible({ timeout: 30_000 });
  await expect(page.getByTestId("trust-account-chip")).toContainText(o.account.label);
  await page.getByTestId("period-end-input").fill(M.d(31));
  await page.getByTestId("step-next-btn").click();

  const upload = page.getByTestId("bank-statement-upload");
  await expect(upload).toBeVisible({ timeout: 15_000 });
  await upload.getByTestId("file-input").setInputFiles(csvFile(o.csv.name, o.csv.text));
  const result = page.getByTestId("upload-result");
  await expect(result).toContainText("Statement imported successfully", { timeout: 30_000 });
  await expect(result).toContainText(`Lines imported: ${o.imported}`);
  await expect(result).toContainText(`File: ${o.csv.name}`);
  await expect(result).toContainText(`Period: ${o.period[0]} to ${o.period[1]}`);
  await page.getByTestId("step-next-btn").click();

  const step3 = page.getByTestId("step-auto-match");
  await expect(step3).toContainText(`${o.imported} bank statement lines ready to match`);
  await step3.getByTestId("auto-match-btn").click();
  const matched = page.getByTestId("auto-match-result");
  await expect(matched).toContainText(`Auto-matched ${o.autoMatched} lines`, { timeout: 30_000 });
  await expect(matched).toContainText(`${o.remaining} lines remaining for manual review`);
  await page.getByTestId("step-auto-match").getByTestId("step-next-btn").click();
  await expect(page.getByTestId("reconciliation-split-pane")).toBeVisible({ timeout: 30_000 });
  await expect(page.getByTestId("balance-summary")).toBeVisible({ timeout: 30_000 });
  await expect(page.getByTestId("interest-investments-loading")).toHaveCount(0, {
    timeout: 30_000,
  });
  await expect(bankLine(page, "Opening Balance")).toHaveCount(0);
  await expect(page.getByTestId("match-progress")).toContainText(
    `${o.autoMatched} / ${o.imported} lines resolved`
  );
}

/**
 * Record from statement on the UNMATCHED line `description` as an unidentified deposit (no
 * suggestion); the dialog names the account reconciled ("On: …").
 */
async function recordUnidentified(page: Page, description: string, account: Acct): Promise<void> {
  const line = bankLine(page, description);
  await expect(line).toHaveCount(1);
  await expect(line).toContainText("Unmatched");
  const lineId = await idFromTestId(line, "bank-line-");
  await line.click();
  await page.getByTestId(`record-btn-${lineId}`).click();
  const dialog = page.getByTestId("record-from-statement-dialog");
  await expect(dialog).toBeVisible();
  await expect(dialog.getByTestId("dialog-account-line")).toHaveText(`On: ${account.label}`);
  await expect(dialog.getByRole("radio", { checked: true })).toHaveCount(0);
  await dialog.locator('label[for="classification-UNIDENTIFIED_DEPOSIT"]').click();
  await expect(dialog.locator("#classification-UNIDENTIFIED_DEPOSIT")).toBeChecked();
  await expect(dialog.getByTestId("locked-month-warning")).toHaveCount(0);
  await dialog.getByTestId("record-submit").click();
  await expect(dialog).toBeHidden({ timeout: 30_000 });
  await expect(page.getByTestId(`recorded-badge-${lineId}`)).toHaveText(
    "Recorded: Unidentified deposit",
    { timeout: 30_000 }
  );
  // The pane settles (Unmatch enabled) only after the wizard's recalculation returns
  await expect(page.getByTestId(`unmatch-btn-${lineId}`)).toBeEnabled({ timeout: 30_000 });
}

/** Wizard step 4's summary: nothing outstanding, both comparisons agree, nothing unresolved. */
async function expectRecon(page: Page, f: ReconFigures): Promise<void> {
  const bank = page.getByTestId("comparison-bank-cashbook");
  await expect(ddFor(bank, "Bank balance")).toHaveText(randExact(f.bank), { timeout: 30_000 });
  await expect(ddFor(bank, "+ Outstanding deposits")).toHaveText(randExact("0,00"));
  await expect(ddFor(bank, "− Outstanding payments")).toHaveText(randExact("0,00"));
  await expect(ddFor(bank, "= Adjusted bank balance")).toHaveText(randExact(f.bank));
  await expect(ddFor(bank, "Cashbook")).toHaveText(randExact(f.cashbook));
  await expect(page.getByTestId("bank-to-cashbook-difference")).toHaveText(randExact("0,00"));
  const books = page.getByTestId("comparison-cashbook-creditors");
  await expect(ddFor(books, "Cashbook")).toHaveText(randExact(f.cashbook));
  await expect(ddFor(books, "Trust creditors")).toHaveText(randExact(f.trustCreditors));
  await expect(page.getByTestId("cashbook-to-creditors-difference")).toHaveText(randExact("0,00"));
  const creditors = page.getByTestId("creditor-breakdown");
  await expect(ddFor(creditors, "Client ledgers")).toHaveText(randExact(f.clientLedgers));
  if (f.investmentCreditors === null) {
    await expect(ddFor(creditors, "Investment creditors (section 86(4))")).toHaveCount(0);
  } else {
    await expect(ddFor(creditors, "Investment creditors (section 86(4))")).toHaveText(
      randExact(f.investmentCreditors)
    );
  }
  await expect(
    ddFor(creditors, "Legal Practitioners' Fidelity Fund — interest and charges")
  ).toHaveText(randExact(f.fund));
  await expect(ddFor(creditors, "Unidentified deposits")).toHaveText(randExact(f.unidentified));
  await expect(ddFor(creditors, "Placed in section 86(3) investment accounts")).toHaveCount(0);
  await expect(page.getByTestId("unresolved-line-count")).toHaveText(
    "0 statement lines are neither matched, recorded nor excluded"
  );
}

/** Complete (enabled only when balanced) → the month's list for `account` locks at `total`. */
async function completeAndLock(page: Page, total: string): Promise<void> {
  await expect(page.getByTestId("balance-summary")).toContainText("Reconciliation is balanced");
  const complete = page.getByTestId("complete-reconciliation-btn");
  await expect(complete).toBeEnabled();
  await complete.click();
  const done = page.getByTestId("step-complete");
  await expect(done).toBeVisible({ timeout: 30_000 });
  const locked = done.getByTestId("monthly-list-locked");
  await expect(locked).toContainText(`${M.monthName} list locked —`);
  await expect(locked).toContainText(randIn(total));
  await expect(locked).toContainText("agrees with the cashbook and the adjusted bank balance.");
}

/**
 * A document preview's "Trust accounts" table (681B): the table with a "Total held in trust"
 * column — the activity tables below it also name each account in their rows.
 */
function trustAccountsRow(body: Locator, label: string): Locator {
  return body
    .locator('table:has(th:text-is("Total held in trust"))')
    .locator("tbody tr")
    .filter({ hasText: label });
}

/** The account notice and chip on a bank-side screen. */
async function expectNotice(page: Page, notice: string, chip: string): Promise<void> {
  await expect(page.getByTestId("trust-account-notice")).toHaveText(notice, { timeout: 30_000 });
  await expect(page.getByTestId("trust-account-chip")).toContainText(chip);
}

// ── The month ────────────────────────────────────────────────────────────────────────────────

test.describe.serial("Phase 95 exit — a balanced month with two trust accounts (684A)", () => {
  test.beforeAll(async ({ browser }, testInfo) => {
    // The previous calendar month by the SA business date, fixed for the whole run (refuses to
    // start within 30 minutes of SA midnight at a month end)
    M = exitMonth();
    TODAY = todayInSA();
    console.log(`two-accounts month: ${M.monthName}; today ${TODAY}; evidence: ${evidenceDir()}`);
    aliceCtx = await firmSession(browser, testInfo, "alice");
    bobCtx = await firmSession(browser, testInfo, "bob");
    alice = await aliceCtx.newPage();
    bob = await bobCtx.newPage();
  });

  test.afterEach(async ({}, testInfo) => {
    // The shared pages are not the `page` fixture: capture them on failure for the report
    if (testInfo.status === testInfo.expectedStatus) return;
    for (const [name, p] of [
      ["alice", alice],
      ["bob", bob],
      ["carol", carol],
    ] as const) {
      if (!p || p.isClosed()) continue;
      await testInfo.attach(`${name}-on-failure`, {
        body: await p.screenshot({ fullPage: true }),
        contentType: "image/png",
      });
    }
  });

  test.afterAll(async () => {
    console.log(`two-accounts run state: ${JSON.stringify(state)}`);
    await aliceCtx?.close();
    await bobCtx?.close();
    await carolCtx?.close();
  });

  // ── 1. Fixture (684.1): A moved back, B and I created in Settings; client, matter, fee note ──
  test("1 · fresh stack; Settings as Alice: A opened on the 1st, B (General, not primary) and I (s86(4)) created; client, matter and a sent fee note", async () => {
    test.setTimeout(300_000);
    const freshStack =
      "trust-two-accounts runs once per fresh stack: bash compose/scripts/e2e-down.sh && bash compose/scripts/e2e-up.sh";
    // The default seed is single-account: A only, primary and the default, no entries
    const before = await apiOk<TrustAccountRow[]>("/api/trust-accounts");
    expect(
      before.map((a) => a.accountName),
      `only the seeded trust account — ${freshStack}`
    ).toEqual([A.name]);
    const a = before[0];
    expect([a.accountType, a.isPrimary, a.isDefault, a.status]).toEqual([
      "GENERAL",
      true,
      true,
      "ACTIVE",
    ]);
    state.aId = a.id;
    const aTx = await apiOk<{ page: { totalElements: number } }>(
      `/api/trust-accounts/${a.id}/transactions?page=0&size=1`
    );
    expect(aTx.page.totalElements, `${A.name} already has entries — ${freshStack}`).toBe(0);
    const clients = await apiOk<{ name: string }[]>("/api/clients?size=200");
    expect(
      clients.map((c) => c.name),
      `${CLIENT.name} exists — ${freshStack}`
    ).not.toContain(CLIENT.name);

    // A opens on the stack date (the seed sends no opened date): Edit moves it to the month's 1st
    const section = await openTrustSettings(alice);
    await section.getByTestId(`edit-trust-account-${a.id}`).click();
    const edit = alice.getByTestId("edit-trust-account-dialog");
    await expect(edit).toBeVisible();
    await expect(edit).toContainText(A.label);
    await edit.getByLabel("Opened Date", { exact: true }).fill(M.d(1));
    await edit.getByTestId("edit-trust-account-save").click();
    await expect(edit).toBeHidden({ timeout: 20_000 });

    // B: General, "Set as primary" visible and unticked (A is primary); I: s86(4), no box
    await createAccount(alice, B, "General");
    await createAccount(alice, I, "Investment");
    await evidenceShot(alice, "01-settings-three-accounts");

    const after = await apiOk<TrustAccountRow[]>("/api/trust-accounts");
    const a2 = accountsByName(after, A.name);
    const b = accountsByName(after, B.name);
    const i = accountsByName(after, I.name);
    expect([a2.isPrimary, a2.isDefault, a2.openedDate]).toEqual([true, true, M.d(1)]);
    expect([b.accountType, b.isPrimary, b.isDefault, b.status, b.openedDate]).toEqual([
      "GENERAL",
      false,
      false,
      "ACTIVE",
      M.d(1),
    ]);
    expect([i.accountType, i.investmentBasis, i.isPrimary, i.isDefault, i.openedDate]).toEqual([
      "INVESTMENT",
      "CLIENT_INSTRUCTION",
      false,
      false,
      M.d(1),
    ]);
    state.bId = b.id;
    state.iId = i.id;

    // Two banking accounts now: a bank-side screen without ?account= opens on the default (A) and
    // offers the switcher (679A)
    await openTransactions(alice, null, {});
    await expect(alice.getByTestId("trust-account-chip")).toContainText(A.label);
    await expect(alice.getByTestId("trust-account-switcher")).toBeVisible();

    // The client and matter (ACTIVE: the posting pickers list ACTIVE clients) — API set-up; a fee
    // note on the matter from 4 h at R 2 000,00 (+ 15 % VAT) = R 9 200,00, approved and sent
    state.clientId = await createActiveClient(CLIENT.name, CLIENT.email);
    state.matterId = await createMatter(MATTER, state.clientId);
    await createTask(state.matterId, TASK);
    await createMatterRate(state.matterId, (await memberNamed("Alice")).id, 2000);
    await openMatter(alice, MATTER);
    await logTimeOnTask(alice, {
      task: TASK,
      hours: 4,
      minutes: 0,
      description: "Drafted the deed of transfer and the power of attorney",
      date: isoDate(),
      rate: "2 000,00",
    });
    await openClientFeeNotes(alice, CLIENT.name);
    state.feeNoteId = await generateFeeNoteDraft(alice, { matter: MATTER, items: 1 });
    await expect(feeNoteTotalsRow(alice, "Total")).toContainText(randPattern(FIG.feeNoteTotal));
    await approveAndSend(alice);
  });

  // ── 2. Deposits on A and on B for the same client ────────────────────────────────────────
  test("2 · deposits: R 100 000,00 into A from Transactions?account=A; R 60 000,00 into B from the client's Trust tab (chooser defaults to A, switched to B)", async () => {
    test.setTimeout(240_000);
    await recordClientPosting(alice, acctA(), "Deposit", {
      amount: "100000",
      reference: "DEP-A-001",
      date: M.d(2),
    });

    // The client's Trust tab: the account holding the most for the client (A) is offered first
    const card = await openClientTrustTab(alice);
    await chooseAccount(alice, card, A.label, B.label);
    await card.getByRole("button", { name: "Record Deposit", exact: true }).click();
    const dialog = alice.getByRole("dialog", { name: "Record Deposit" });
    await expect(dialog).toBeVisible();
    await fillClientPosting(alice, dialog, "Deposit", acctB(), {
      amount: "60000",
      reference: "DEP-B-001",
      date: M.d(3),
      clientPrefilled: true,
    });
    await rowId(alice, acctB(), "DEP-B-001", M.d(3), "RECORDED");
    // Each account lists only its own entries
    await openTransactions(alice, acctB(), { dateFrom: M.d(1), dateTo: M.d(31) });
    await expect(txRowByRef(alice, "DEP-A-001")).toHaveCount(0);
    await openTransactions(alice, acctA(), { dateFrom: M.d(1), dateTo: M.d(31) });
    await expect(txRowByRef(alice, "DEP-B-001")).toHaveCount(0);
    await expect(txRowByRef(alice, "DEP-A-001")).toHaveCount(1);
  });

  // ── 3. A payment on B, approved from Awaiting approval ───────────────────────────────────
  test("3 · payment R 10 000,00 from B (From: B); on Awaiting approval with B's label; Alice may not approve her own; Bob approves from the page", async () => {
    test.setTimeout(240_000);
    const pay = await recordClientPosting(alice, acctB(), "Payment", {
      amount: "10000",
      reference: "PAY-B-001",
      date: M.d(5),
    });

    // Alice (the recorder): the row, its account, Approve disabled with the reason
    await openApprovals(alice);
    const aliceRow = alice.getByTestId(`pending-approval-row-${pay}`);
    await expect(aliceRow).toBeVisible({ timeout: 15_000 });
    await expect(aliceRow).toContainText(B.label);
    await expect(aliceRow).toContainText("PAY-B-001");
    await expect(aliceRow).toContainText(CLIENT.name);
    const aliceApprove = alice
      .getByTestId(`approval-actions-${pay}`)
      .getByRole("button", { name: "Approve", exact: true });
    await expect(aliceApprove).toBeDisabled();
    await expect(aliceApprove).toHaveAttribute(
      "title",
      "A different member must approve this transaction."
    );

    // Bob approves from the firm-wide list
    await openApprovals(bob);
    const bobRow = bob.getByTestId(`pending-approval-row-${pay}`);
    await expect(bobRow).toBeVisible({ timeout: 15_000 });
    await expect(bobRow).toContainText(B.label);
    await evidenceShot(bob, "03-awaiting-approval-payment-on-B");
    await bob
      .getByTestId(`approval-actions-${pay}`)
      .getByRole("button", { name: "Approve", exact: true })
      .click();
    await expect(bob.getByText("Transaction approved", { exact: true })).toBeVisible({
      timeout: 20_000,
    });
    await openApprovals(bob);
    await expect(bob.getByTestId(`pending-approval-row-${pay}`)).toHaveCount(0);
    await rowId(alice, acctB(), "PAY-B-001", M.d(5), "APPROVED");
  });

  // ── 4. A fee transfer into the chosen account ────────────────────────────────────────────
  test("4 · fee transfer R 5 000,00 from the client's Trust tab, account chosen B (From: B); Bob approves; the fee note owes R 4 200,00", async () => {
    test.setTimeout(240_000);
    // A holds R 100 000,00, B R 50 000,00: the chooser still offers A first
    const card = await openClientTrustTab(alice);
    await chooseAccount(alice, card, A.label, B.label);
    await card.getByRole("button", { name: "Fee Transfer", exact: true }).click();
    const fee = alice.getByRole("dialog", { name: "Record Fee Transfer" });
    await expect(fee).toBeVisible();
    await expect(fee.getByTestId("dialog-account-line")).toHaveText(`From: ${B.label}`);
    await fee.getByLabel("Client ID", { exact: true }).fill(need("clientId"));
    await fee.getByLabel("Fee note ID", { exact: true }).fill(need("feeNoteId"));
    await fee.getByLabel("Amount", { exact: true }).fill("5000");
    await fee.getByLabel("Reference", { exact: true }).fill("FT-B-001");
    await fee.getByTestId("fee-transfer-date-input").fill(M.d(6));
    await expect(fee.getByTestId("locked-month-warning")).toHaveCount(0);
    await fee.getByRole("button", { name: "Record Fee Transfer", exact: true }).click();
    await expect(fee).toBeHidden({ timeout: 20_000 });
    const ft = await rowId(alice, acctB(), "FT-B-001", M.d(6), "AWAITING APPROVAL");
    await bobApproves(acctB(), ft, M.d(6));
    await openFeeNote(alice, need("feeNoteId"));
    await expect(alice.getByTestId("invoice-balance-due")).toContainText(
      randPattern(FIG.feeNoteBalanceAfterTransfer)
    );
  });

  // ── 5. An s86(4) placement funded from B ─────────────────────────────────────────────────
  test("5 · s86(4) placement R 20 000,00 funded from B (Investments → All banking accounts → B; From: B) into I; Bob approves", async () => {
    test.setTimeout(240_000);
    await alice.goto(`${BASE}/trust-accounting/investments?account=all`);
    await expect(alice.getByTestId("investments-page")).toBeVisible({ timeout: 30_000 });
    await expect(alice.getByTestId("trust-account-chip")).toContainText("All banking accounts");
    await alice.getByTestId("place-investment-menu").click();
    await alice.getByRole("menuitem", { name: B.label, exact: true }).click();
    const dialog = alice.getByTestId("place-investment-dialog");
    await expect(dialog).toBeVisible();
    await expect(dialog.getByTestId("dialog-account-line")).toHaveText(`From: ${B.label}`);
    // Basis FIRST: changing it clears the account, client and matter (PlaceInvestmentDialog)
    await dialog
      .getByRole("radio", { name: "Section 86(4) — invested on a client's instruction" })
      .check();
    await dialog.getByTestId("investment-account-select").click();
    await alice.getByRole("option", { name: new RegExp(`^${escapeRegExp(I.name)} · `) }).click();
    await dialog.getByLabel("Client ID", { exact: true }).fill(need("clientId"));
    await dialog.getByLabel("Matter ID", { exact: true }).fill(need("matterId"));
    await dialog.getByLabel("Institution", { exact: true }).fill(I.bank);
    await dialog.getByLabel("Account Number", { exact: true }).fill(I.number);
    await dialog.getByLabel("Principal", { exact: true }).fill("20000");
    await dialog.getByLabel("Interest Rate %", { exact: true }).fill("7.5");
    await dialog.getByLabel("Deposit Date", { exact: true }).fill(M.d(8));
    await expect(dialog.getByTestId("locked-month-warning")).toHaveCount(0);
    await dialog.getByRole("button", { name: "Place Investment", exact: true }).click();
    await expect(dialog).toBeHidden({ timeout: 30_000 });

    // The investment, on B's Investments page: awaiting approval
    await alice.goto(`${BASE}/trust-accounting/investments?account=${need("bId")}`);
    await expect(alice.getByTestId("investments-page")).toBeVisible({ timeout: 30_000 });
    await expect(alice.getByTestId("trust-account-chip")).toContainText(B.label);
    const investmentRow = alice
      .locator('[data-testid^="investment-row-"]')
      .filter({ hasText: CLIENT.name });
    await expect(investmentRow).toHaveCount(1, { timeout: 15_000 });
    await expect(investmentRow).toContainText("Awaiting approval");
    state.investmentId = await idFromTestId(investmentRow, "investment-row-");

    // The placement row on B: AWAITING APPROVAL, reference INV- + the investment's first 8 hex
    await openTransactions(alice, acctB(), { dateFrom: M.d(8), dateTo: M.d(8), type: "INV_PLACE" });
    const txRow = alice.locator('[data-testid^="transaction-row-"]');
    await expect(txRow).toHaveCount(1, { timeout: 15_000 });
    await expect(txRow).toContainText("AWAITING APPROVAL");
    state.invRef = ((await txRow.locator("td").nth(1).textContent()) ?? "").trim();
    expect(state.invRef, "the generated placement reference").toBe(
      `INV-${need("investmentId").slice(0, 8).toUpperCase()}`
    );
    await bobApproves(acctB(), await idFromTestId(txRow, "transaction-row-"), M.d(8));
  });

  // ── 6–8. Reconcile B (first: its unidentified deposit is recorded inside it), A, then I ──
  test("6 · reconcile B: 5 lines, 4 auto-matched; CASH DEPOSIT BRANCH 0099 recorded as an unidentified deposit (On: B); R 26 500,00 balanced; list locked", async () => {
    test.setTimeout(300_000);
    await reconcile(alice, {
      account: acctB(),
      csv: { name: "two-accounts-B.csv", text: statementB(M, need("invRef")) },
      imported: 5,
      period: [M.d(1), M.d(20)],
      autoMatched: 4,
      remaining: 1,
    });
    for (const matched of [
      "DEPOSIT MLAMBO FAMILY TRUST",
      "EFT PAYMENT CONVEYANCER",
      "TRANSFER TO BUSINESS ACC",
      "TRANSFER TO INVESTMENT MLAMBO",
    ]) {
      await expect(bankLine(alice, matched), matched).toContainText("Auto-matched");
    }
    await expect(alice.getByTestId("complete-reconciliation-btn")).toBeDisabled();
    await recordUnidentified(alice, "CASH DEPOSIT BRANCH 0099", acctB());
    await expect(alice.getByTestId("match-progress")).toContainText("5 / 5 lines resolved");
    await expectRecon(alice, FIG.b);
    await evidenceShot(alice, "06-recon-B-balanced");
    await completeAndLock(alice, FIG.b.trustCreditors);
  });

  test("7 · reconcile A: 1 line auto-matched; R 100 000,00 balanced; list locked", async () => {
    test.setTimeout(240_000);
    await reconcile(alice, {
      account: acctA(),
      csv: { name: "two-accounts-A.csv", text: statementA(M) },
      imported: 1,
      period: [M.d(1), M.d(2)],
      autoMatched: 1,
      remaining: 0,
    });
    await expectRecon(alice, FIG.a);
    await completeAndLock(alice, FIG.a.trustCreditors);
  });

  test("8 · reconcile I: the placement auto-matched; investment creditors R 20 000,00; list locked", async () => {
    test.setTimeout(240_000);
    await reconcile(alice, {
      account: { id: need("iId"), label: I.label },
      csv: { name: "two-accounts-I.csv", text: statementI(M, need("invRef")) },
      imported: 1,
      period: [M.d(1), M.d(8)],
      autoMatched: 1,
      remaining: 0,
    });
    await expect(bankLine(alice, "TRANSFER FROM TRUST")).toContainText("Auto-matched");
    await expectRecon(alice, FIG.i);
    await completeAndLock(alice, FIG.i.trustCreditors);
  });

  // ── 9. Trust creditors, all accounts: ties, and the firm list is stored ──────────────────
  test("9 · Trust creditors, all accounts for the month: three accounts locked; 146 500,00 = 126 500,00 + 20 000,00; the firm list is stored", async () => {
    test.setTimeout(180_000);
    await alice.goto(`${BASE}/trust-accounting/reconciliation/all-accounts?periodEnd=${M.d(31)}`);
    await expect(alice.getByTestId("firm-creditor-list-page")).toBeVisible({ timeout: 30_000 });
    await expect(
      alice.getByRole("heading", { level: 1, name: "Trust creditors, all accounts" })
    ).toBeVisible();
    await expect(alice.getByTestId("firm-list-stored")).toContainText(/^\s*Locked \S/);
    await expect(alice.getByTestId("firm-list-not-stored")).toHaveCount(0);
    for (const [id, label] of [
      [need("aId"), A.label],
      [need("bId"), B.label],
      [need("iId"), I.label],
    ]) {
      const item = alice.getByTestId(`firm-creditor-account-${id}`);
      await expect(item).toContainText(label);
      await expect(item).toContainText("Reconciled and locked");
    }
    await expect(alice.locator('[data-testid^="firm-creditor-account-"]')).toHaveCount(3);
    const comparison = alice.getByTestId("firm-creditor-comparison");
    await expect(ddFor(comparison, "Trust creditors")).toHaveText(randExact(FIG.firm.creditors));
    await expect(ddFor(comparison, "Trust banking accounts")).toHaveText(
      randExact(FIG.firm.banking)
    );
    await expect(ddFor(comparison, "Investment accounts")).toHaveText(
      randExact(FIG.firm.investment)
    );
    await expect(ddFor(comparison, "Difference")).toHaveText(randExact(FIG.firm.difference));
    await expect(alice.getByTestId("firm-creditor-rows")).toContainText(CLIENT.name);
    await evidenceShot(alice, "09-trust-creditors-all-accounts");
  });

  // ── 10. The client's Trust tab, SoA and CTS: both accounts and the total ─────────────────
  test("10 · the client: Trust tab, hero tile, SoA and CTS show A and B and the total R 145 000,00; Carol sees both read-only, no chooser", async ({
    browser,
  }, testInfo) => {
    test.setTimeout(300_000);
    const card = await openClientTrustTab(alice);
    await expect(card.getByTestId("trust-balance-primary")).toHaveText(randExact(FIG.client.total));
    await expect(card.locator('[data-testid^="trust-account-row-"]')).toHaveCount(2);
    const rowA = card.getByTestId(`trust-account-row-${need("aId")}`);
    await expect(rowA).toContainText(A.label);
    await expect(ddFor(rowA, "General balance")).toHaveText(randExact(FIG.client.a.general));
    await expect(ddFor(rowA, "Invested (section 86(4))")).toHaveCount(0);
    await expect(ddFor(rowA, "Total held in trust")).toHaveText(randExact(FIG.client.a.total));
    const rowB = card.getByTestId(`trust-account-row-${need("bId")}`);
    await expect(rowB).toContainText(B.label);
    await expect(ddFor(rowB, "General balance")).toHaveText(randExact(FIG.client.b.general));
    await expect(ddFor(rowB, "Invested (section 86(4))")).toHaveText(
      randExact(FIG.client.b.invested)
    );
    await expect(ddFor(rowB, "Total held in trust")).toHaveText(randExact(FIG.client.b.total));
    // Hero tile: the total, "Across 2 accounts" and each account's figure
    await expect(statCardValue(alice, "Trust balance")).toHaveText(randExact(FIG.client.total));
    const tile = alice.getByRole("group", { name: "Trust balance", exact: true });
    await expect(tile).toContainText("Across 2 accounts");
    await expect(tile).toContainText(`${A.label}: `);
    await expect(tile).toContainText(`${B.label}: `);
    await evidenceShot(alice, "10-client-trust-tab");
    // Both banking accounts open: Alice (MANAGE_TRUST) is offered the account chooser…
    await expect(card.getByTestId("trust-tab-account-chooser")).toBeVisible();

    // …Carol (member, no MANAGE_TRUST) sees both accounts and the total, but no chooser and no
    // posting actions (TrustBalanceCard: the chooser renders only with `canPost`)
    carolCtx = await firmSession(browser, testInfo, "carol");
    carol = await carolCtx.newPage();
    const carolCard = await openClientTrustTab(carol, true);
    await expect(carolCard.getByTestId("trust-balance-primary")).toHaveText(
      randExact(FIG.client.total)
    );
    await expect(carolCard.locator('[data-testid^="trust-account-row-"]')).toHaveCount(2);
    await expect(carolCard.getByTestId(`trust-account-row-${need("aId")}`)).toContainText(A.label);
    await expect(carolCard.getByTestId(`trust-account-row-${need("bId")}`)).toContainText(B.label);
    await expect(carolCard.getByTestId("trust-tab-account-chooser")).toHaveCount(0);
    await expect(
      carolCard.getByRole("button", { name: "Record Deposit", exact: true })
    ).toHaveCount(0);
    await evidenceShot(carol, "10-carol-client-trust-tab-two-open");

    const totalLine = new RegExp(
      `Total held in trust, all accounts:[\\s\\u00a0\\u202f]*${randIn(FIG.client.total).source}`
    );

    // SoA for the month, from the matter header (preview: the per-account table and the total)
    await openMatter(alice, MATTER);
    await alice.getByTestId("generate-statement-btn").click();
    const soa = alice.getByTestId("statement-of-account-dialog");
    await expect(soa).toBeVisible();
    await soa.getByTestId("statement-period-start-input").fill(M.d(1));
    await soa.getByTestId("statement-period-end-input").fill(M.d(31));
    await soa.getByTestId("statement-generate-btn").click();
    const soaBody = soa
      .getByTestId("statement-preview-container")
      .frameLocator('iframe[title="Document Preview"]')
      .locator("body");
    await expect(soaBody).toContainText("Statement of Account", { timeout: 60_000 });
    await expect(soaBody).toContainText("Trust accounts");
    // Account · Opening general balance · General balance · Invested (section 86(4)) · Total held in trust
    await expect(trustAccountsRow(soaBody, A.label).locator("td")).toHaveText([
      A.label,
      randExact("0,00"),
      randExact(FIG.client.a.general),
      randExact("0,00"),
      randExact(FIG.client.a.total),
    ]);
    await expect(trustAccountsRow(soaBody, B.label).locator("td")).toHaveText([
      B.label,
      randExact("0,00"),
      randExact(FIG.client.b.general),
      randExact(FIG.client.b.invested),
      randExact(FIG.client.b.total),
    ]);
    await expect(soaBody).toContainText(totalLine);
    await evidenceShot(alice, "10-soa-preview");
    await soa.getByRole("button", { name: "Close", exact: true }).first().click();
    await expect(soa).toBeHidden({ timeout: 15_000 });

    // CTS from the client header's Generate Document menu (no account choice: every account, FD-16)
    await alice.goto(`${BASE}/clients/${need("clientId")}`);
    await expect(alice.getByRole("heading", { level: 1, name: CLIENT.name })).toBeVisible({
      timeout: 30_000,
    });
    await alice.getByRole("button", { name: "Generate Document", exact: true }).first().click();
    await alice.getByRole("menuitem", { name: "Client Trust Statement", exact: true }).click();
    const cts = alice.getByRole("dialog", { name: "Generate: Client Trust Statement" });
    await expect(cts).toBeVisible({ timeout: 20_000 });
    const next = cts.getByRole("button", { name: "Next: Preview", exact: true });
    const ctsFrame = cts.locator('iframe[title="Document Preview"]');
    // Deterministic wait for either state (a clause step may come first) before branching
    await expect(ctsFrame.or(next).first()).toBeVisible({ timeout: 30_000 });
    if (await next.isVisible()) await next.click();
    const ctsBody = cts.frameLocator('iframe[title="Document Preview"]').locator("body");
    await expect(ctsBody).toContainText("Client Trust Statement", { timeout: 60_000 });
    await expect(ctsBody).toContainText(CLIENT.name);
    await expect(ctsBody).toContainText("Trust accounts");
    // The same per-account table as the SoA's (681B)
    await expect(trustAccountsRow(ctsBody, A.label).locator("td")).toHaveText([
      A.label,
      randExact("0,00"),
      randExact(FIG.client.a.general),
      randExact("0,00"),
      randExact(FIG.client.a.total),
    ]);
    await expect(trustAccountsRow(ctsBody, B.label).locator("td")).toHaveText([
      B.label,
      randExact("0,00"),
      randExact(FIG.client.b.general),
      randExact(FIG.client.b.invested),
      randExact(FIG.client.b.total),
    ]);
    await expect(ctsBody).toContainText(totalLine);
    await evidenceShot(alice, "10-cts-preview");
    await alice.keyboard.press("Escape");
    await expect(cts).toBeHidden({ timeout: 15_000 });
  });

  // ── 11. B made primary; A refused while the client holds money, closed at zero ───────────
  test("11 · make B primary; close A refused (the client holds R 100 000,00 on A); paid out today (Bob approves); A closed at zero and listed read-only", async () => {
    test.setTimeout(300_000);
    let section = await openTrustSettings(alice);
    await section.getByTestId(`make-primary-${need("bId")}`).click();
    const makePrimary = alice.getByTestId("make-primary-dialog");
    await expect(makePrimary).toBeVisible();
    await expect(makePrimary).toContainText(`Make ${B.label} the primary account?`);
    await expect(makePrimary).toContainText(
      "Trust screens open on the primary account. This doesn't change where any money is posted."
    );
    await expect(makePrimary).toContainText(`${A.label} will no longer be primary.`);
    await makePrimary.getByTestId("make-primary-confirm").click();
    await expect(makePrimary).toBeHidden({ timeout: 20_000 });
    section = await openTrustSettings(alice);
    const rowA = section.getByTestId(`trust-account-row-${need("aId")}`);
    const rowB = section.getByTestId(`trust-account-row-${need("bId")}`);
    await expect(rowB.getByText("Primary", { exact: true })).toBeVisible();
    await expect(rowA.getByText("Primary", { exact: true })).toHaveCount(0);
    await expect(rowA.getByTestId(`make-primary-${need("aId")}`)).toBeVisible();
    await expect(rowB.getByTestId(`make-primary-${need("bId")}`)).toHaveCount(0);
    let accounts = await apiOk<TrustAccountRow[]>("/api/trust-accounts");
    expect(
      [accountsByName(accounts, B.name).isPrimary, accountsByName(accounts, B.name).isDefault],
      "B primary and the default"
    ).toEqual([true, true]);
    expect(accountsByName(accounts, A.name).isPrimary).toBe(false);

    // Close A: refused — the client still holds money there
    await rowA.getByTestId(`close-trust-account-${need("aId")}`).click();
    let close = alice.getByTestId("close-trust-account-dialog");
    await expect(close).toBeVisible();
    await expect(close).toContainText("This account can't be closed yet", { timeout: 30_000 });
    // Two blockers: the client's ledger and the cashbook (TrustAccountCloseGuard)
    await expect(close.locator('[data-testid^="close-blocker-"]')).toHaveCount(2);
    await expect(close.getByTestId("close-blocker-CLIENT_BALANCES")).toHaveText(
      `1 client still holds money on this account: ${CLIENT.name}. Each client ledger must be zero.`
    );
    await expect(close.getByTestId("close-blocker-CASHBOOK")).toHaveText(
      new RegExp(
        `^The cashbook still shows ${randIn(FIG.client.a.total).source}\\. It must be zero before the account closes\\.$`
      )
    );
    await expect(close.getByTestId("close-trust-account-confirm")).toHaveCount(0);
    await evidenceShot(alice, "11-close-A-refused");
    await close.getByRole("button", { name: "Cancel", exact: true }).click();
    await expect(close).toBeHidden({ timeout: 15_000 });

    // The client's money leaves A today (after the locked month: not a late entry); Bob approves
    const payOut = await recordClientPosting(alice, acctA(), "Payment", {
      amount: "100000",
      reference: "PAY-A-002",
      date: TODAY,
    });
    await bobApproves(acctA(), payOut, TODAY);

    // Close A again: ready, confirmed; no toast (A is not the primary)
    section = await openTrustSettings(alice);
    await section.getByTestId(`close-trust-account-${need("aId")}`).click();
    close = alice.getByTestId("close-trust-account-dialog");
    await expect(close).toBeVisible();
    await expect(close).toContainText(`Close ${A.label}?`, { timeout: 30_000 });
    await expect(close).toContainText(
      "A closed account can't take new entries. Its history stays available, read-only."
    );
    await expect(close.getByTestId("close-blockers")).toHaveCount(0);
    await close.getByTestId("close-trust-account-confirm").click();
    await expect(close).toBeHidden({ timeout: 20_000 });

    // A leaves the list until "Show closed accounts"; then it is read-only: "Closed on …", no action
    section = await openTrustSettings(alice);
    await expect(section.getByTestId(`trust-account-row-${need("aId")}`)).toHaveCount(0);
    await section.getByTestId("show-closed-accounts").click();
    const closedA = section.getByTestId(`trust-account-row-${need("aId")}`);
    await expect(closedA).toBeVisible({ timeout: 15_000 });
    await expect(closedA.getByText("Closed", { exact: true })).toBeVisible();
    await expect(closedA).toContainText(/Closed on \d{1,2} [A-Z][a-z]{2,4} \d{4}/);
    await expect(closedA.getByRole("button")).toHaveCount(0);
    // A plain capture: evidenceShot's scroll-to-top wait never settled on this page once the
    // closed-accounts switch had scrolled it (attempt 6, a helper wait — not a product defect)
    await alice.screenshot({
      path: path.join(evidenceDir(), "screenshots", "11-settings-A-closed.png"),
      fullPage: true,
    });
    accounts = await apiOk<TrustAccountRow[]>("/api/trust-accounts?includeClosed=true");
    const closedRow = accountsByName(accounts, A.name);
    expect([closedRow.status, closedRow.isPrimary, closedRow.isDefault]).toEqual([
      "CLOSED",
      false,
      false,
    ]);

    // A's own screens: history read-only — the closed notice, a "Closed" chip, no Record button
    await openTransactions(alice, acctA(), { dateFrom: M.d(1), dateTo: TODAY });
    await expectNotice(alice, `${A.label} is closed. Its history is read-only.`, A.label);
    await expect(alice.getByTestId("trust-account-chip")).toContainText("Closed");
    await expect(alice.getByTestId("record-transaction-button")).toHaveCount(0);
    await expect(txRowByRef(alice, "DEP-A-001")).toHaveCount(1);
    await expect(txRowByRef(alice, "PAY-A-002")).toHaveCount(1);
  });

  // ── 12. ?account= that is not a banking account here: the default (now B), with the notice ─
  test("12 · Transactions: no ?account= opens on B; a foreign id and I's id show B with \"isn't available here\"; the client's Trust tab shows A closed", async () => {
    test.setTimeout(180_000);
    await openTransactions(alice, null, {});
    await expect(alice.getByTestId("trust-account-chip")).toContainText(B.label);
    await expect(alice.getByTestId("trust-account-notice")).toHaveCount(0);
    const unavailable = `That trust account isn't available here. Showing ${B.label}.`;
    for (const id of [randomUUID(), need("iId")]) {
      await alice.goto(`${BASE}/trust-accounting/transactions?account=${id}`);
      await expect(alice.getByRole("heading", { level: 1, name: "Transactions" })).toBeVisible({
        timeout: 30_000,
      });
      await expectNotice(alice, unavailable, B.label);
    }
    // Client: A is closed (no chooser: one open banking account), B holds the R 45 000,00
    const card = await openClientTrustTab(alice);
    await expect(card.getByTestId("trust-balance-primary")).toHaveText(
      randExact(FIG.client.b.total)
    );
    await expect(card.getByTestId("trust-tab-account-chooser")).toHaveCount(0);
    await expect(card.getByTestId(`trust-account-row-${need("aId")}`)).toContainText("Closed");
  });

  // ── 13. Carol (member: VIEW_TRUST, no MANAGE_TRUST / APPROVE / FINANCIAL_VISIBILITY) ─────
  test("13 · Carol sees it read-only: Awaiting approval without actions, no Record on B, no Settings, no chooser, no trust reports; Bob then rejects the item", async ({
    browser,
  }, testInfo) => {
    test.setTimeout(240_000);
    // Something awaiting approval, dated today (after the locked month)
    const pending = await recordClientPosting(alice, acctB(), "Payment", {
      amount: "1000",
      reference: "PAY-B-002",
      date: TODAY,
    });

    // Carol's session from step 10 (both accounts open then); a new one if run on its own
    if (!carol || carol.isClosed()) {
      carolCtx = await firmSession(browser, testInfo, "carol");
      carol = await carolCtx.newPage();
    }
    await openApprovals(carol);
    const row = carol.getByTestId(`pending-approval-row-${pending}`);
    await expect(row).toBeVisible({ timeout: 15_000 });
    await expect(row).toContainText(B.label);
    await expect(
      carol.getByTestId("pending-approvals-table").getByRole("columnheader", {
        name: "Actions",
        exact: true,
      })
    ).toHaveCount(0);
    await expect(carol.getByTestId(`approval-actions-${pending}`)).toHaveCount(0);
    await evidenceShot(carol, "13-carol-awaiting-approval");

    await openTransactions(carol, acctB(), { dateFrom: TODAY, dateTo: TODAY });
    await expect(carol.getByTestId(`transaction-row-${pending}`)).toContainText(
      "AWAITING APPROVAL"
    );
    await expect(carol.getByTestId("record-transaction-button")).toHaveCount(0);
    await expect(carol.getByTestId(`approval-actions-${pending}`)).toHaveCount(0);

    // Settings: the Trust accounting tab is not offered to a member (settings-family-page)
    await carol.goto(`${BASE}/settings/fees?tab=trust-accounting`);
    await expect(
      carol.getByText("You don't have access to Trust accounting — showing Rates instead.", {
        exact: true,
      })
    ).toBeVisible({ timeout: 30_000 });
    await expect(carol.getByTestId("trust-accounts-section")).toHaveCount(0);
    await expect(carol.getByTestId("add-trust-account-button")).toHaveCount(0);

    const card = await openClientTrustTab(carol, true);
    await expect(card.getByTestId("trust-balance-primary")).toHaveText(
      randExact(FIG.client.b.total)
    );
    await expect(card.getByTestId("trust-tab-account-chooser")).toHaveCount(0);
    await expect(card.getByRole("button", { name: "Record Deposit", exact: true })).toHaveCount(0);

    await carol.goto(`${BASE}/trust-accounting/reports`);
    await expect(carol.getByTestId("trust-reports-financial-visibility-required")).toContainText(
      "Trust reports need financial visibility. Ask an owner or admin to grant it.",
      { timeout: 30_000 }
    );

    // Bob rejects it from the page, so the run leaves nothing awaiting approval
    await openApprovals(bob);
    await bob
      .getByTestId(`approval-actions-${pending}`)
      .getByRole("button", { name: "Reject", exact: true })
      .click();
    const reject = bob.getByRole("dialog", { name: "Reject Transaction" });
    await expect(reject).toBeVisible();
    await reject.getByTestId("rejection-reason-input").fill("Raised only to show the member view");
    await reject.getByTestId("confirm-reject-button").click();
    await expect(reject).toBeHidden({ timeout: 20_000 });
    await rowId(alice, acctB(), "PAY-B-002", TODAY, "REJECTED");
  });
});
