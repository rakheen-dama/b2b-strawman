// RG-a2 OBS: a bank line recorded from the statement of a CLOSED trust account, inside its
// final-reconciliation window, in the browser, on the E2E mock-auth stack (http://localhost:3001)
// of this worktree, fresh. UI only (no SQL, no REST writes; the mock IDP hands out the session
// tokens, as every e2e suite does). Built on qa_cycle/evidence/rg-a/obs/obs.mjs (#1947).
//
//   node qa_cycle/evidence/rg-a2/obs/obs.mjs
//
// The stack's clock is real (no clock override in the e2e profile), so the account closes today and
// its closing month (the current one) cannot be reconciled before its last day. The run therefore
// uses last month, which is inside the window: an account opened on the 1st of last month, money in
// and out last month, closed today; last month's statement also carries a R12,50 service fee on its
// last day that Kazi had not recorded. In the final-reconciliation wizard the fee is recorded from
// its line (Bank charge), unmatched (reversed) and recorded again; the month balances, completes and
// locks; the firm-wide list for last month is stored. A charge dated after the close date in the
// closing month is covered by ClosedAccountBankLinesIntegrationTest (fixed clock).
// Exit code 1 on any failed check. `finally` closes every browser context (the data stays: the
// stack is a throwaway one, torn down after the run).
import { createRequire } from "node:module";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath, pathToFileURL } from "node:url";

const DIR = path.dirname(fileURLToPath(import.meta.url));
const OUT = DIR;
const FE = "http://localhost:3001";
const IDP = "http://localhost:8090";
const BASE = `${FE}/org/e2e-test-org`;
const req = createRequire(path.resolve(DIR, "../../../../frontend/package.json"));
const pw = await import(pathToFileURL(req.resolve("@playwright/test")).href);
const chromium = pw.chromium ?? pw.default.chromium;
const expect = pw.expect ?? pw.default.expect;

const logFile = path.join(OUT, "obs.txt");
fs.writeFileSync(logFile, "");
const note = (s) => {
  console.log(s);
  fs.appendFileSync(logFile, s + "\n");
};
const results = [];
async function check(id, label, fn) {
  try {
    const observed = await fn();
    results.push(true);
    note(`PASS [${id}] ${label}${observed === undefined ? "" : " :: " + observed}`);
  } catch (e) {
    results.push(false);
    note(`FAIL [${id}] ${label} :: ${String(e.message ?? e).split("\n").slice(0, 6).join(" | ")}`);
  }
}

// ── Dates (SA calendar) ───────────────────────────────────────────────────────────────────────
const MONTHS = ["January", "February", "March", "April", "May", "June", "July", "August",
  "September", "October", "November", "December"];
const today = new Intl.DateTimeFormat("en-CA", { timeZone: "Africa/Johannesburg" }).format(new Date());
const [ty, tm, td] = today.split("-").map(Number);
if (td === new Date(Date.UTC(ty, tm, 0)).getUTCDate()) {
  throw new Error("Run on any day but a month's last day (the current month would be reconcilable)");
}
const pad = (n) => String(n).padStart(2, "0");
const prevY = tm === 1 ? ty - 1 : ty;
const prevM = tm === 1 ? 12 : tm - 1;
const prev = (d) => `${prevY}-${pad(prevM)}-${pad(d)}`;
const prevEnd = prev(new Date(Date.UTC(prevY, prevM, 0)).getUTCDate());
const prevName = `${MONTHS[prevM - 1]} ${prevY}`;

const ACCOUNT = { name: "RG-a2 Bank Line Account", bank: "Standard Bank", branch: "051001", number: "6200008888" };
const LABEL = `${ACCOUNT.name} · ••••8888`;
const CLIENT = "Acme Corp";
const MATTER = "Website Redesign";
const FEE = "MONTHLY SERVICE FEE";
note(`RG-a2 OBS ${new Date().toISOString()} — today ${today}; last month ${prevName} (ends ${prevEnd}), inside the window`);

async function session(browser, user) {
  const users = {
    alice: { userId: "user_e2e_alice", orgId: "org_e2e_test", orgSlug: "e2e-test-org", orgRole: "org:owner" },
    bob: { userId: "user_e2e_bob", orgId: "org_e2e_test", orgSlug: "e2e-test-org", orgRole: "org:admin" },
  };
  const res = await fetch(`${IDP}/token`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(users[user]),
  });
  if (!res.ok) throw new Error(`token for ${user}: ${res.status}`);
  const { access_token } = await res.json();
  const context = await browser.newContext({
    baseURL: FE, timezoneId: "Africa/Johannesburg", locale: "en-ZA", viewport: { width: 1440, height: 900 },
  });
  await context.addCookies([{ name: "mock-auth-token", value: access_token, domain: "localhost", path: "/", httpOnly: false, sameSite: "Lax" }]);
  return context;
}
const shot = (page, name) => page.screenshot({ path: path.join(OUT, name), fullPage: true });

async function openTransactions(page, accountId, date) {
  await page.goto(`${BASE}/trust-accounting/transactions?account=${accountId}&dateFrom=${date}&dateTo=${date}`);
  await expect(page.getByRole("heading", { level: 1, name: "Transactions" })).toBeVisible({ timeout: 30_000 });
}
async function record(page, accountId, kind, amount, reference, date) {
  await openTransactions(page, accountId, date);
  await page.getByTestId("record-transaction-button").click();
  await page.getByRole("menuitem", { name: `Record ${kind}`, exact: true }).click();
  const dialog = page.getByRole("dialog", { name: `Record ${kind}` });
  await expect(dialog).toBeVisible();
  await expect(dialog.getByTestId("dialog-account-line")).toHaveText(`${kind === "Deposit" ? "Into" : "From"}: ${LABEL}`);
  const k = kind.toLowerCase();
  await dialog.getByTestId(`trust-${k}-customer-trigger`).click();
  await page.getByRole("option", { name: new RegExp(`^${CLIENT}(\\s|$)`) }).click();
  const matter = dialog.getByTestId(`trust-${k}-matter-trigger`);
  await expect(matter).toBeEnabled({ timeout: 15_000 });
  await matter.click();
  await page.getByRole("option", { name: new RegExp(MATTER) }).click();
  await dialog.getByLabel("Amount", { exact: true }).fill(amount);
  await dialog.getByLabel("Reference", { exact: true }).fill(reference);
  await dialog.getByLabel("Transaction Date").fill(date);
  await dialog.getByRole("button", { name: `Record ${kind}`, exact: true }).click();
  await expect(dialog).toBeHidden({ timeout: 20_000 });
}

/** A wizard statement line by its exact description (as e2e/helpers/trust-balanced-month.ts). */
const bankLine = (page, description) =>
  page.locator('[data-testid^="bank-line-"]').filter({ has: page.locator("p", { hasText: new RegExp(`^${description}$`) }) });

/** Records the fee line as a non-recoverable bank charge with R1,63 VAT; returns the line id. */
async function recordFee(page) {
  const line = bankLine(page, FEE);
  await expect(line).toHaveCount(1);
  await expect(line).toContainText("Unmatched");
  const lineId = (await line.getAttribute("data-testid")).replace("bank-line-", "");
  await line.click();
  await page.getByTestId(`record-btn-${lineId}`).click();
  const dialog = page.getByTestId("record-from-statement-dialog");
  await expect(dialog).toBeVisible();
  await expect(dialog.getByTestId("dialog-account-line")).toHaveText(`On: ${LABEL}`);
  await dialog.locator('label[for="classification-BANK_CHARGE"]').click();
  await expect(dialog.locator("#classification-BANK_CHARGE")).toBeChecked();
  await dialog.locator('label[for="charge-recoverable-no"]').click();
  await dialog.getByTestId("charge-vat-input").fill("1.63");
  await dialog.getByTestId("record-submit").click();
  await expect(dialog).toBeHidden({ timeout: 30_000 });
  await expect(page.getByTestId(`recorded-badge-${lineId}`)).toHaveText("Recorded: Bank charge", { timeout: 30_000 });
  await expect(page.getByTestId(`unmatch-btn-${lineId}`)).toBeEnabled({ timeout: 30_000 });
  return lineId;
}

const browser = await chromium.launch();
const contexts = [];
let exitCode = 1;
try {
  const aliceCtx = await session(browser, "alice");
  const bobCtx = await session(browser, "bob");
  contexts.push(aliceCtx, bobCtx);
  const alice = await aliceCtx.newPage();
  const bob = await bobCtx.newPage();
  let accountId = null;

  await check("A1", `Settings: add "${ACCOUNT.name}", General, opened ${prev(1)}`, async () => {
    await alice.goto(`${BASE}/settings/fees?tab=trust-accounting`);
    const section = alice.getByTestId("trust-accounts-section");
    await expect(section).toBeVisible({ timeout: 30_000 });
    await alice.getByTestId("add-trust-account-button").click();
    const dialog = alice.getByTestId("create-trust-account-dialog");
    await expect(dialog).toBeVisible();
    await dialog.getByLabel("Account Name", { exact: true }).fill(ACCOUNT.name);
    await dialog.getByLabel("Bank Name", { exact: true }).fill(ACCOUNT.bank);
    await dialog.getByLabel("Branch Code", { exact: true }).fill(ACCOUNT.branch);
    await dialog.getByLabel("Account Number", { exact: true }).fill(ACCOUNT.number);
    await dialog.getByLabel("Opened Date", { exact: true }).fill(prev(1));
    await dialog.getByRole("button", { name: "Create Account", exact: true }).click();
    await expect(dialog).toBeHidden({ timeout: 20_000 });
    await alice.reload();
    const row = section.locator('[data-testid^="trust-account-row-"]').filter({ hasText: ACCOUNT.name });
    await expect(row).toHaveCount(1, { timeout: 15_000 });
    accountId = (await row.getAttribute("data-testid")).replace("trust-account-row-", "");
    return accountId;
  });
  if (!accountId) throw new Error("no account: stop");

  await check("A2", `${prevName}: R 100 in on ${prev(3)} and out on ${prev(20)} (Bob approves the payment)`, async () => {
    await record(alice, accountId, "Deposit", "100", "RGA2-DEP-001", prev(3));
    await record(alice, accountId, "Payment", "100", "RGA2-PAY-001", prev(20));
    await openTransactions(bob, accountId, prev(20));
    const row = bob.locator('[data-testid^="transaction-row-"]').filter({ hasText: "RGA2-PAY-001" });
    await expect(row).toContainText("AWAITING APPROVAL", { timeout: 15_000 });
    const txId = (await row.getAttribute("data-testid")).replace("transaction-row-", "");
    await bob.getByTestId(`approval-actions-${txId}`).getByRole("button", { name: "Approve", exact: true }).click();
    await expect(bob.getByText("Transaction approved", { exact: true })).toBeVisible({ timeout: 20_000 });
  });

  await check("B1", "Close: no blocker (Kazi's cashbook is nil); the account closes today", async () => {
    await alice.goto(`${BASE}/settings/fees?tab=trust-accounting`);
    await alice.getByTestId(`close-trust-account-${accountId}`).click();
    const dialog = alice.getByTestId("close-trust-account-dialog");
    await expect(dialog).toContainText(`Close ${LABEL}?`, { timeout: 30_000 });
    await expect(dialog.getByTestId("close-blockers")).toHaveCount(0);
    const warning = (await dialog.getByTestId("close-warning").textContent()).trim();
    if (!warning.includes("You can still reconcile them after the account closes")) throw new Error(`warning ${warning}`);
    await dialog.getByTestId("close-trust-account-confirm").click();
    await expect(dialog).toBeHidden({ timeout: 20_000 });
    return warning;
  });

  await check("C1", `Final reconciliation of ${prevName}: the statement carries the R12,50 fee of ${prevEnd}; 2 lines auto-match, the fee is left; not balanced`, async () => {
    await alice.goto(`${BASE}/trust-accounting/reconciliation?account=${accountId}`);
    await expect(alice.getByTestId("trust-account-chip")).toContainText("Closed", { timeout: 30_000 });
    await alice.getByTestId("final-reconciliation-btn").click();
    await expect(alice.getByRole("heading", { level: 1, name: "Final Reconciliation" })).toBeVisible({ timeout: 30_000 });
    await alice.getByTestId("final-month-select").selectOption(prevEnd);
    await alice.getByTestId("step-next-btn").click();
    const csv = [
      "Standard Bank Trust Account - RG-a2",
      "Date,Description,Reference,Amount,Balance",
      `${prev(1)},Opening Balance,,0.00,0.00`,
      `${prev(3)},DEPOSIT ACME CORP,RGA2-DEP-001,100.00,100.00`,
      `${prev(20)},EFT PAYMENT ACME CORP,RGA2-PAY-001,-100.00,0.00`,
      `${prevEnd},${FEE},FEE-001,-12.50,-12.50`,
    ].join("\n") + "\n";
    fs.writeFileSync(path.join(OUT, "statement.csv"), csv);
    const upload = alice.getByTestId("bank-statement-upload");
    await expect(upload).toBeVisible({ timeout: 15_000 });
    await upload.getByTestId("file-input").setInputFiles({ name: "statement.csv", mimeType: "text/csv", buffer: Buffer.from(csv) });
    await expect(alice.getByTestId("upload-result")).toContainText("Statement imported successfully", { timeout: 30_000 });
    await alice.getByTestId("step-next-btn").click();
    await alice.getByTestId("step-auto-match").getByTestId("auto-match-btn").click();
    await expect(alice.getByTestId("auto-match-result")).toContainText("Auto-matched 2 lines", { timeout: 30_000 });
    await alice.getByTestId("step-auto-match").getByTestId("step-next-btn").click();
    await expect(alice.getByTestId("reconciliation-split-pane")).toBeVisible({ timeout: 30_000 });
    await expect(alice.getByTestId("balance-summary")).toContainText("Reconciliation is not balanced", { timeout: 30_000 });
    await expect(bankLine(alice, FEE)).toContainText("Unmatched");
    await shot(alice, "01-fee-line-unmatched.png");
  });

  let feeLineId = null;
  await check("D1", "Record the fee from its line as a bank charge on the closed account: recorded (no \"Trust account is closed\")", async () => {
    feeLineId = await recordFee(alice);
    await shot(alice, "02-fee-recorded.png");
    return `Recorded: Bank charge (line ${feeLineId})`;
  });

  await check("D2", "Unmatch the recorded fee: reversed on the line's date, the line returns to Unmatched", async () => {
    await alice.getByTestId(`unmatch-btn-${feeLineId}`).click();
    const dialog = alice.getByTestId("unmatch-recorded-dialog");
    await expect(dialog).toBeVisible();
    await dialog.getByTestId("unmatch-recorded-confirm").click();
    await expect(dialog).toBeHidden({ timeout: 30_000 });
    await expect(bankLine(alice, FEE)).toContainText("Unmatched", { timeout: 30_000 });
    await expect(alice.getByTestId(`recorded-badge-${feeLineId}`)).toHaveCount(0);
    await shot(alice, "03-fee-unmatched-reversed.png");
  });

  await check("D3", `Record it again; ${prevName} balances, completes and its list locks`, async () => {
    await recordFee(alice);
    await expect(alice.getByTestId("balance-summary")).toContainText("Reconciliation is balanced", { timeout: 30_000 });
    await shot(alice, "04-balanced.png");
    const complete = alice.getByTestId("complete-reconciliation-btn");
    await expect(complete).toBeEnabled({ timeout: 30_000 });
    await complete.click();
    const locked = alice.getByTestId("step-complete").getByTestId("monthly-list-locked");
    await expect(locked).toContainText(`${prevName} list locked —`, { timeout: 30_000 });
    await shot(alice, "05-completed-list-locked.png");
    return (await locked.textContent()).trim();
  });

  await check("E1", `Trust creditors, all accounts — ${prevName}: the firm-wide list is stored`, async () => {
    await alice.goto(`${BASE}/trust-accounting/reconciliation/all-accounts?periodEnd=${prevEnd}`);
    await expect(alice.getByTestId("firm-list-stored")).toBeVisible({ timeout: 30_000 });
    await shot(alice, "06-all-accounts-stored.png");
    return (await alice.getByTestId("firm-list-stored").textContent()).trim();
  });

  await check("G1", "Other writes stay closed: the Transactions page offers no Record on the closed account", async () => {
    await openTransactions(alice, accountId, prevEnd);
    await expect(alice.getByTestId("trust-account-notice")).toHaveText(`${LABEL} is closed. Its history is read-only.`);
    await expect(alice.getByTestId("record-transaction-button")).toHaveCount(0);
    await shot(alice, "07-transactions-still-read-only.png");
  });

  const failed = results.filter((r) => !r).length;
  note(`\n${results.length - failed}/${results.length} checks passed`);
  exitCode = failed === 0 ? 0 : 1;
} catch (e) {
  note(`ABORT ${e.stack ?? e}`);
  exitCode = 1;
} finally {
  for (const c of contexts) await c.close().catch(() => {});
  await browser.close().catch(() => {});
}
process.exit(exitCode);
