/**
 * Shared run state + helpers for the `legal-lifecycle` Playwright suite (Phase 88 628E, OD-5).
 *
 * The lifecycle spec files run serially (workers: 1) as one chain: Day 0 sets up the firm, Days 1–3
 * open the four clients and their matters, Days 7–14 log work and fund trust, and Days 30–90 bill,
 * reconcile and report on those same records. Playwright restarts the worker after a failure
 * (re-evaluating module-level constants), and every file is its own module, so a file-local
 * `RUN_ID` cannot name another file's records. The run id and the ids the later days need live in
 * a small JSON file in the OS temp dir instead (the same design as `legal-depth-ii.ts`).
 *
 * The first Day 0 test calls `startLifecycleRun()`, which overwrites any earlier run. Look records
 * up by their exact run-scoped name (`openMatter(page, siphoMatter())`) or recorded id — never by a
 * loose regex + `.first()`: on a reused stack that picks an older run's record (619E CodeRabbit).
 *
 * Re-running on a used stack: every name is run-scoped, Day 0's firm setup asserts-or-creates, but
 * the Day 1–3 conflict checks expect "No Conflict", which holds only on a fresh stack
 * (`e2e-down.sh && e2e-up.sh`) — earlier runs' clients and matters fuzzy-match the same names.
 *
 * NOT retry-safe, so retries are disabled: `playwright.legal-lifecycle.config.ts` sets `retries: 0`
 * (also on CI). Names are per run, not per attempt, so a retry of a serial group would re-run its
 * creates with the same names; the records would then exist twice and the "No Conflict" checks
 * and exact-name lookups would break. To enable retries, first scope names per attempt the way
 * depth-ii does (`attemptRunId()` in `legal-depth-ii.ts`).
 */
import { expect, type Locator, type Page } from "@playwright/test";
import { randomBytes } from "node:crypto";
import { existsSync, readFileSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import path from "node:path";
import { openGroupedTab } from "./grouped-tabs";
import { BASE, clickThrough, escapeRegExp, openClient, selectNativeOption } from "./legal-depth-ii";

const RUN_FILE = path.join(tmpdir(), "kazi-legal-lifecycle-run.json");

/** The four lifecycle clients. */
export type LifecycleClient = "sipho" | "apex" | "moroka" | "qc";
/** Lifecycle matters recorded in run state (Days 30–90 may add their own keys). */
export type LifecycleMatter = "sipho" | "apex" | "moroka" | "qc" | (string & {});

interface LifecycleRunState {
  runId: string;
  /** Client UUIDs by key (from `/clients/{uuid}`), recorded when each client is created. */
  clients: Partial<Record<LifecycleClient, string>>;
  /** Matter UUIDs by key (from `/matters/{uuid}`), recorded when each matter is created. */
  matters: Record<string, string>;
  /** Values a later day needs (fee-note / transaction UUIDs, references …). */
  values: Partial<Record<LifecycleValueKey, string>>;
}

/**
 * Keys of the run-state values one lifecycle day records for a later one: Day 14 deposit
 * references, fee-note UUIDs (Day 30; Sipho's second on Day 60) and trust-transaction UUIDs
 * (Moroka's fee transfer on Day 30, Sipho's pending transfer on Day 90).
 */
export type LifecycleValueKey =
  | "morokaDepositRef"
  | "qcDepositRef"
  | "siphoFeeNote"
  | "apexFeeNote"
  | "morokaFeeNote"
  | "qcFeeNote"
  | "siphoFeeNote2"
  | "morokaFeeTransfer"
  | "siphoPendingTransfer";

function readRunState(): LifecycleRunState {
  if (!existsSync(RUN_FILE)) {
    throw new Error(
      `No legal-lifecycle run state at ${RUN_FILE} — run day-00-firm-setup.spec.ts first`
    );
  }
  return JSON.parse(readFileSync(RUN_FILE, "utf-8")) as LifecycleRunState;
}

function writeRunState(state: LifecycleRunState): void {
  writeFileSync(RUN_FILE, JSON.stringify(state, null, 2));
}

/**
 * Starts a new lifecycle run (called by the first Day 0 test) and returns its id — the single
 * source of the run id for every lifecycle spec. Millisecond time plus 16 random bits, so ids
 * never collide across runs on a reused stack.
 */
export function startLifecycleRun(): string {
  const runId = `${Date.now().toString(36)}${randomBytes(2).toString("hex")}`;
  writeRunState({ runId, clients: {}, matters: {}, values: {} });
  return runId;
}

/** The id of the lifecycle run started by Day 0 (throws if Day 0 has not run). */
export function currentLifecycleRun(): string {
  return readRunState().runId;
}

// ── Name builders (exact, run-scoped) ────────────────────────────────────────────────────────
/** Sipho Ndlovu — individual litigation client (Day 1). */
export const siphoClient = () => `Sipho Ndlovu ${currentLifecycleRun()}`;
/** Apex Holdings — company client (Day 2). */
export const apexClient = () => `Apex Holdings ${currentLifecycleRun()}`;
/** Moroka Family Trust — the deceased-estate client (Day 2). */
export const morokaClient = () => `Moroka Family Trust ${currentLifecycleRun()}`;
/** QuickCollect Services — collections client (Day 3). */
export const qcClient = () => `QuickCollect Services ${currentLifecycleRun()}`;

/** Sipho's litigation matter (Litigation (Personal Injury / General) template, Day 1). */
export const siphoMatter = () => `Ndlovu v RAF ${currentLifecycleRun()}`;
/** Apex's commercial matter (Commercial (Corporate & Contract) template, Day 2). */
export const apexMatter = () => `Apex Shareholder Agreement ${currentLifecycleRun()}`;
/** Moroka's estate matter (Deceased Estate Administration template, Day 2). */
export const morokaMatter = () => `Estate Late Peter Moroka ${currentLifecycleRun()}`;
/** QuickCollect's first collections matter (Collections (Debt Recovery) template, Day 3). */
export const qcMatter = () => `QC Debt Recovery #1 ${currentLifecycleRun()}`;
/** Sipho's second matter (Day 75 — its conflict check finds his Day 1 matter). */
export const siphoPropertyMatter = () => `Ndlovu Property Dispute ${currentLifecycleRun()}`;
/** Apex's second matter (Day 75). */
export const apexAnnualReturns = () => `Apex Annual Returns ${currentLifecycleRun()}`;

const CLIENT_NAMES: Record<LifecycleClient, () => string> = {
  sipho: siphoClient,
  apex: apexClient,
  moroka: morokaClient,
  qc: qcClient,
};

/** Exact run-scoped client name for a key. */
export function lifecycleClientName(key: LifecycleClient): string {
  return CLIENT_NAMES[key]();
}

// ── Record setters / getters ─────────────────────────────────────────────────────────────────
/** Records a client's UUID (from `/clients/{uuid}`) for the later days. */
export function recordClientId(key: LifecycleClient, id: string): void {
  const state = readRunState();
  writeRunState({ ...state, clients: { ...state.clients, [key]: id } });
}

/** Client UUID recorded when the client was created (throws if it was not). */
export function clientId(key: LifecycleClient): string {
  const id = readRunState().clients[key];
  if (!id) throw new Error(`Client "${key}" was not recorded — run day-01-03-onboarding first`);
  return id;
}

/** Records a matter's UUID (from `/matters/{uuid}`) for the later days. */
export function recordMatterId(key: LifecycleMatter, id: string): void {
  const state = readRunState();
  writeRunState({ ...state, matters: { ...state.matters, [key]: id } });
}

/** Matter UUID recorded when the matter was created (throws if it was not). */
export function matterId(key: LifecycleMatter): string {
  const id = readRunState().matters[key];
  if (!id) throw new Error(`Matter "${key}" was not recorded by an earlier lifecycle day`);
  return id;
}

/** Records a value a later day needs (e.g. a fee-note UUID for a raw-UUID dialog field). */
export function recordValue(key: LifecycleValueKey, value: string): void {
  const state = readRunState();
  writeRunState({ ...state, values: { ...state.values, [key]: value } });
}

/** A value recorded by an earlier lifecycle day (throws if it was not). */
export function recordedValue(key: LifecycleValueKey): string {
  const value = readRunState().values[key];
  if (value === undefined) throw new Error(`Run-state value "${key}" was not recorded`);
  return value;
}

// ── Small shared helpers ─────────────────────────────────────────────────────────────────────
const UUID = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";

/** The UUID after `/<segment>/` in the current URL (e.g. `idFromUrl(page, "clients")`). */
export function idFromUrl(page: Page, segment: string): string {
  const match = new URL(page.url()).pathname.match(new RegExp(`/${segment}/(${UUID})`));
  if (!match) throw new Error(`No /${segment}/<uuid> in ${page.url()}`);
  return match[1];
}

/** Group separators `formatCurrency` (en-ZA) may render: space, NBSP, narrow NBSP. */
const GROUP_SEP = "[\\s\\u00a0\\u202f]";

/**
 * A `Rand` amount as rendered by `formatCurrency` (en-ZA: NBSP/narrow-NBSP group separator),
 * left-anchored so it never matches the tail of a larger number: "125,00" does not match
 * "8 125,00" (neither a digit nor a digit + group separator may precede it) and "2 500,00" does
 * not match "12 500,00". A preceding "R " is fine. Not right-anchored: the cents are always two
 * digits, and a row's text runs straight into the next cell ("R 200 000,008.50%").
 */
export function randPattern(amount: string): RegExp {
  // "250 000,00" → /(?<!\d)(?<!\d[\s\u00a0\u202f])250[\s\u00a0\u202f]?000,00/
  const [whole, cents = "00"] = amount.split(",");
  const groups = whole.split(/[\s\u00a0\u202f]/).map(escapeRegExp);
  return new RegExp(
    `(?<!\\d)(?<!\\d${GROUP_SEP})${groups.join(`${GROUP_SEP}?`)},${escapeRegExp(cents)}`
  );
}

/**
 * Opens a new matter from a template, linked to `client`, and returns its UUID. Leaves the browser
 * on the new matter's page. The client must not be a PROSPECT (CustomerLifecycleGuard).
 */
export async function createTemplateMatter(
  page: Page,
  { template, name, client }: { template: RegExp; name: string; client: string }
): Promise<string> {
  await page.goto(`${BASE}/matters`);
  await page.getByRole("button", { name: "New from Template" }).click();
  const dialog = page.getByRole("dialog", { name: /New from Template/ });
  await expect(dialog).toBeVisible();
  await dialog.getByRole("option", { name: template }).click();
  await dialog.getByRole("button", { name: "Next" }).click();
  await dialog.getByLabel(/Matter name/).fill(name);
  await selectNativeOption(dialog.getByLabel(/^Client/), client);
  await dialog.getByRole("button", { name: "Create Matter" }).click();
  await page.waitForURL(/\/matters\/[0-9a-f-]{36}/, { timeout: 15_000 });
  await expect(page.getByRole("heading", { level: 1, name })).toBeVisible({ timeout: 15_000 });
  await expect(page.locator("main")).toContainText(client);
  return idFromUrl(page, "matters");
}

/**
 * Logs time on one task of the open matter (Work → Tasks → row "Log Time"). Time is logged per
 * task; there is no matter-level Log Time. `rate` (e.g. "2 500,00") asserts the billing-rate
 * preview, i.e. that the Day 0 rate card applies to this member.
 */
export async function logTimeOnTask(
  page: Page,
  opts: {
    task: string;
    hours: number;
    minutes: number;
    description: string;
    date: string;
    rate?: string;
  }
): Promise<void> {
  await openGroupedTab(page, "work", "tasks");
  const taskRow = page
    .getByRole("tabpanel")
    .getByRole("row")
    .filter({ has: page.getByRole("button", { name: `Open task detail for ${opts.task}` }) });
  await expect(taskRow, `task "${opts.task}" should be listed`).toHaveCount(1, {
    timeout: 15_000,
  });
  await taskRow.getByRole("button", { name: "Log Time" }).click();

  const dialog = page.getByRole("dialog", { name: "Log Time" });
  await expect(dialog).toBeVisible();
  // Hours / minutes have no accessible name (the "Duration" label has no htmlFor) — product
  // follow-up: label them (components/tasks/log-time-dialog.tsx:180-205); ids until then
  await dialog.locator("#time-hours").fill(String(opts.hours));
  await dialog.locator("#time-minutes").fill(String(opts.minutes));
  await dialog.getByLabel("Date", { exact: true }).fill(opts.date);
  await dialog.getByRole("textbox", { name: /^Description/ }).fill(opts.description);
  await expect(dialog.getByRole("checkbox", { name: "Billable" })).toBeChecked();
  if (opts.rate) {
    await expect(dialog.getByTestId("rate-preview")).toContainText(
      new RegExp(`Billing rate: R[\\s\\u00a0\\u202f]?${randPattern(opts.rate).source}/hr`),
      { timeout: 15_000 }
    );
  }
  await dialog.getByRole("button", { name: "Log Time" }).click();
  await expect(dialog).toBeHidden({ timeout: 15_000 });
}

/**
 * Runs a conflict check from `/conflict-check` and returns the result panel (its heading is the
 * verdict: "No Conflict" | "Potential Conflict" | "Conflict Found").
 */
export async function runConflictCheck(page: Page, name: string): Promise<Locator> {
  await page.goto(`${BASE}/conflict-check`);
  await expect(page.getByRole("heading", { level: 1, name: "Conflict Check" })).toBeVisible({
    timeout: 15_000,
  });
  const form = page.getByTestId("conflict-check-form");
  await form.getByLabel(/Name to Check/).fill(name);
  await form.getByRole("button", { name: "Run Conflict Check" }).click();
  const result = page.getByTestId("conflict-check-result");
  await expect(result).toBeVisible({ timeout: 15_000 });
  await expect(result).toContainText(`Checked "${name}"`);
  return result;
}

/** The firm's trust account (scenario 0.62; the 628F seed uses the identical name and bank). */
export const TRUST_ACCOUNT = {
  name: "Mathebula & Partners Trust Account",
  bank: "Standard Bank",
  branchCode: "051001",
  accountNumber: "0123456789",
} as const;

/**
 * Creates the firm's trust account if the firm has none (since Phase 95 678A one primary among ACTIVE
 * banking accounts is enforced by `uq_trust_accounts_one_primary`; the create dialog pre-ticks "Set
 * as primary" only when the firm has none). Deterministic: waits for either state before branching.
 */
export async function ensureTrustAccount(page: Page): Promise<void> {
  await page.goto(`${BASE}/trust-accounting`);
  await expect(page.getByRole("heading", { level: 1, name: "Trust Accounting" })).toBeVisible({
    timeout: 15_000,
  });
  const addAccount = page.getByRole("button", { name: "Add Account" });
  const recordTransaction = page.getByRole("link", { name: "Record Transaction" });
  await expect(addAccount.or(recordTransaction).first()).toBeVisible({ timeout: 15_000 });
  if (await addAccount.isVisible()) {
    await addAccount.click();
    const dialog = page.getByRole("dialog", { name: "Add Trust Account" });
    await expect(dialog).toBeVisible();
    await dialog.getByLabel("Account Name").fill(TRUST_ACCOUNT.name);
    await dialog.getByLabel("Bank Name").fill(TRUST_ACCOUNT.bank);
    await dialog.getByLabel("Branch Code").fill(TRUST_ACCOUNT.branchCode);
    await dialog.getByLabel("Account Number").fill(TRUST_ACCOUNT.accountNumber);
    await dialog.getByRole("button", { name: "Create Account" }).click();
    await expect(dialog).toBeHidden({ timeout: 15_000 });
  }
  await expect(recordTransaction).toBeVisible({ timeout: 15_000 });
}

/** Opens Trust → Transactions. */
export async function openTrustTransactions(page: Page): Promise<void> {
  await page.goto(`${BASE}/trust-accounting/transactions`);
  await expect(page.getByRole("heading", { level: 1, name: "Transactions" })).toBeVisible({
    timeout: 15_000,
  });
}

/**
 * Switches the trust account in view (Phase 95 679B) and waits until the screen is that account's —
 * the wizard starts again on a switch, so nothing may be typed before the chip names the account.
 * Choosing the account already in view changes nothing.
 */
export async function switchTrustAccount(page: Page, accountName: string): Promise<void> {
  const option = page.getByRole("option", { name: new RegExp(`^${escapeRegExp(accountName)} · `) });
  // Before hydration a click opens nothing
  await expect(async () => {
    if (!(await option.isVisible())) await page.getByTestId("trust-account-switcher").click();
    await expect(option).toBeVisible({ timeout: 2_000 });
  }).toPass({ timeout: 30_000 });
  await option.click();
  await expect(page.getByTestId("trust-account-chip")).toContainText(accountName, {
    timeout: 15_000,
  });
}

/** The Trust → Transactions row holding `reference`. */
export function trustTransactionRow(page: Page, reference: string): Locator {
  return page.locator("main tbody tr", { hasText: reference });
}

/**
 * Records a client trust deposit on the client's matter (Record Transaction → Record Deposit; the
 * matter is required since G89-F28) and asserts its row lands
 * RECORDED — deposits never wait for approval; the approval path is the fee transfer (Day 30).
 */
export async function recordTrustDeposit(
  page: Page,
  opts: { client: string; matter: string; amount: string; reference: string; description: string }
): Promise<void> {
  await openTrustTransactions(page);
  await page.getByTestId("record-transaction-button").click();
  await page.getByRole("menuitem", { name: "Record Deposit" }).click();
  const dialog = page.getByRole("dialog", { name: "Record Deposit" });
  await expect(dialog).toBeVisible();
  await dialog.getByTestId("trust-deposit-customer-trigger").click();
  await page
    .getByRole("option", { name: new RegExp(`^${escapeRegExp(opts.client)}(\\s|$)`) })
    .click();
  // G89-F28: a client deposit always names the client's matter (the portal trust view is per matter)
  await dialog.getByTestId("trust-deposit-matter-trigger").click();
  await page.getByRole("option", { name: new RegExp(escapeRegExp(opts.matter)) }).click();
  await dialog.getByLabel("Amount").fill(opts.amount);
  await dialog.getByLabel("Reference").fill(opts.reference);
  await dialog.getByLabel(/Description/).fill(opts.description);
  await dialog.getByRole("button", { name: "Record Deposit" }).click();
  await expect(dialog).toBeHidden({ timeout: 15_000 });
  await expect(trustTransactionRow(page, opts.reference)).toContainText("RECORDED", {
    timeout: 15_000,
  });
}

/**
 * Records a trust FEE_TRANSFER (Record Transaction → Record Fee Transfer) from a client's trust
 * balance to a fee note, asserts its single row lands AWAITING APPROVAL, and returns the
 * transaction UUID (from the row's `transaction-row-<uuid>` test id). The dialog takes raw UUIDs
 * (UX follow-up: client / fee-note pickers, components/trust/RecordFeeTransferDialog.tsx).
 */
export async function recordFeeTransfer(
  page: Page,
  opts: { clientId: string; feeNoteId: string; amount: string; reference: string }
): Promise<string> {
  await openTrustTransactions(page);
  await page.getByTestId("record-transaction-button").click();
  await page.getByRole("menuitem", { name: "Record Fee Transfer" }).click();
  const dialog = page.getByRole("dialog", { name: "Record Fee Transfer" });
  await expect(dialog).toBeVisible();
  await dialog.getByLabel("Client ID").fill(opts.clientId);
  await dialog.getByLabel("Fee note ID").fill(opts.feeNoteId);
  await dialog.getByLabel("Amount").fill(opts.amount);
  await dialog.getByLabel("Reference").fill(opts.reference);
  await dialog.getByRole("button", { name: "Record Fee Transfer" }).click();
  await expect(dialog).toBeHidden({ timeout: 15_000 });

  const row = trustTransactionRow(page, opts.reference);
  await expect(row).toHaveCount(1, { timeout: 15_000 });
  await expect(row).toContainText("AWAITING APPROVAL");
  const id = (await row.getAttribute("data-testid"))?.replace(/^transaction-row-/, "");
  if (!id) throw new Error(`Fee transfer row "${opts.reference}" has no transaction-row-<id>`);
  return id;
}

// ── Fee notes (Days 30–90) ───────────────────────────────────────────────────────────────────

/** Opens a client's Fees → Fee notes tab. */
export async function openClientFeeNotes(page: Page, client: string): Promise<void> {
  await openClient(page, client);
  await openGroupedTab(page, "finance", "invoices");
}

/**
 * On a client's Fee notes tab: New fee note → Fetch Unbilled Time → Validate & Create Draft →
 * Create Draft, for the unbilled items of `matter` (`items` = how many the dialog must select).
 * Opens the created draft (the one fee-note link that was not listed before) and returns its UUID.
 */
export async function generateFeeNoteDraft(
  page: Page,
  { matter, items }: { matter: string; items: number }
): Promise<string> {
  const panel = page.getByRole("tabpanel");
  const newFeeNote = panel.getByRole("button", { name: "New fee note" });
  await expect(newFeeNote).toBeEnabled({ timeout: 15_000 });
  const feeNoteLinks = () =>
    panel
      .locator('a[href*="/invoices/"]')
      .evaluateAll((els) => els.map((e) => e.getAttribute("href")!));
  const before = new Set(await feeNoteLinks());

  await newFeeNote.click();
  const generate = page.getByRole("dialog", { name: /Generate fee note|Select Unbilled Items/ });
  await expect(generate).toBeVisible({ timeout: 15_000 });
  await generate.getByRole("button", { name: "Fetch Unbilled Time" }).click();
  // Step 2: the matter's unbilled items, all pre-selected and all rated (Day 0 rate cards)
  await expect(
    generate.getByRole("checkbox", { name: `Select all entries for ${matter}` })
  ).toBeChecked({ timeout: 15_000 });
  // (the dialog always says "items": "1 items selected for …")
  await expect(generate).toContainText(`${items} items selected for`);
  await expect(generate.getByTestId("null-rate-warning")).toHaveCount(0);
  await generate.getByRole("button", { name: "Validate & Create Draft" }).click();
  await generate.getByRole("button", { name: /^Create Draft/ }).click();
  await expect(generate).toBeHidden({ timeout: 15_000 });

  await expect
    .poll(async () => (await feeNoteLinks()).filter((href) => !before.has(href)), {
      timeout: 15_000,
    })
    .toHaveLength(1);
  const created = (await feeNoteLinks()).find((href) => !before.has(href))!;
  expect(created).toMatch(/\/invoices\/[0-9a-f-]{36}$/);
  const createdRow = panel.getByRole("row").filter({ has: page.locator(`a[href="${created}"]`) });
  await expect(createdRow).toContainText("Draft");
  await clickThrough(
    createdRow.locator(`a[href="${created}"]`).first(),
    page.getByRole("heading", { level: 1, name: "Draft fee note" })
  );
  await expect(page.locator("main")).toContainText(matter);
  return idFromUrl(page, "invoices");
}

/** Opens a fee note by its UUID and waits for its header. */
export async function openFeeNote(page: Page, id: string): Promise<void> {
  await page.goto(`${BASE}/invoices/${id}`);
  await expect(page.getByRole("heading", { level: 1 })).toBeVisible({ timeout: 15_000 });
  await expect(page.locator("main").getByText(/^Client: /)).toBeVisible();
}

/** Adds a manual line (Add Line → Add Line Item) to the open draft fee note, at the default tax rate. */
export async function addFeeNoteLine(
  page: Page,
  { description, quantity, unitPrice }: { description: string; quantity: string; unitPrice: string }
): Promise<void> {
  const main = page.locator("main");
  await main.getByRole("button", { name: "Add Line" }).click();
  // The editor has no role / test id and its labels have no htmlFor — product follow-up: a
  // data-testid + labelled inputs (components/invoices/invoice-line-editor.tsx:45-81). Until then:
  // the innermost div holding the "Add Line Item" heading, and its two number inputs by position.
  const form = main.locator("div").filter({
    has: page.getByRole("heading", { level: 3, name: "Add Line Item" }),
  });
  const editor = form.last();
  await expect(editor).toBeVisible();
  await editor.getByPlaceholder("Line item description").fill(description);
  // Quantity and Unit Price are the editor's two (unlabelled) number inputs, in that order
  const numbers = editor.locator('input[type="number"]');
  await numbers.nth(0).fill(quantity);
  await numbers.nth(1).fill(unitPrice);
  await editor.getByRole("button", { name: "Add", exact: true }).click();
  await expect(page.getByRole("heading", { level: 3, name: "Add Line Item" })).toBeHidden({
    timeout: 15_000,
  });
  await expect(main.getByRole("row").filter({ hasText: description })).toHaveCount(1, {
    timeout: 15_000,
  });
}

/**
 * A row of the open fee note's totals block ("Subtotal", "VAT — Standard (15%)", "Total" …): the
 * row whose text starts with `label` (so "Total" does not match "Subtotal"). The block has no role
 * or test id — product follow-up: a `data-testid` on the block and per row
 * (components/invoices/invoice-totals-section.tsx:12-48); until then it is found from "Subtotal"
 * by DOM position (`xpath=../..`).
 */
export function feeNoteTotalsRow(page: Page, label: string): Locator {
  const totals = page.locator("main").getByText("Subtotal", { exact: true }).locator("xpath=../..");
  return totals.locator(":scope > div").filter({ hasText: new RegExp(`^${escapeRegExp(label)}`) });
}
