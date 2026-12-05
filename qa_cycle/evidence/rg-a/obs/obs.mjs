// RG-a OBS: the final reconciliation of a closed trust account, in the browser, on the E2E mock-auth
// stack (http://localhost:3001) of this worktree, fresh. UI only (no SQL, no REST writes; the mock
// IDP hands out the session tokens, as every e2e suite does).
//
//   node qa_cycle/evidence/rg-a/obs/obs.mjs
//
// The stack's clock is real (no clock override exists in the e2e profile), so "today" is the run
// date and the account closes today: its closing month is the current month, which cannot be
// reconciled before its last day. What the run shows: an account opened on the 1st of last month,
// with money in and out last month, closed today — the close warning; the "Final reconciliation"
// entry and notice; the wizard offering only last month and the current month (the current one
// listed, not choosable); last month reconciled, completed and locked through the wizard; the
// firm-wide list for last month stored; afterwards only the current month offered. The closing
// month after it ends is covered by ClosedAccountFinalReconciliationIntegrationTest (fixed clock).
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
const curEnd = `${ty}-${pad(tm)}-${pad(new Date(Date.UTC(ty, tm, 0)).getUTCDate())}`;
const prevName = `${MONTHS[prevM - 1]} ${prevY}`;
const curName = `${MONTHS[tm - 1]} ${ty}`;
const shortDate = (iso) => {
  const [y, m, d] = iso.split("-").map(Number);
  return new Date(y, m - 1, d).toLocaleDateString("en-ZA", { year: "numeric", month: "short", day: "numeric" });
};
const longDate = (iso) => `${Number(iso.slice(8))} ${MONTHS[Number(iso.slice(5, 7)) - 1]} ${iso.slice(0, 4)}`;

const ACCOUNT = { name: "RG-a Final Account", bank: "Standard Bank", branch: "051001", number: "6200009999" };
const LABEL = `${ACCOUNT.name} · ••••9999`;
const CLIENT = "Acme Corp";
const MATTER = "Website Redesign";
note(`RG-a OBS ${new Date().toISOString()} — today ${today}; last month ${prevName} (ends ${prevEnd}); closing month ${curName} (ends ${curEnd})`);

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
    await record(alice, accountId, "Deposit", "100", "RGA-DEP-001", prev(3));
    await record(alice, accountId, "Payment", "100", "RGA-PAY-001", prev(20));
    await openTransactions(bob, accountId, prev(20));
    const row = bob.locator('[data-testid^="transaction-row-"]').filter({ hasText: "RGA-PAY-001" });
    await expect(row).toContainText("AWAITING APPROVAL", { timeout: 15_000 });
    const txId = (await row.getAttribute("data-testid")).replace("transaction-row-", "");
    await bob.getByTestId(`approval-actions-${txId}`).getByRole("button", { name: "Approve", exact: true }).click();
    await expect(bob.getByText("Transaction approved", { exact: true })).toBeVisible({ timeout: 20_000 });
  });

  const warning = `2 months are not reconciled: ${prevName} and ${curName}. You can still reconcile them after the account closes, ${curName} from ${longDate(curEnd)}.`;
  await check("B1", "Close dialog: no blocker; the warning names both months and says they can follow the close", async () => {
    await alice.goto(`${BASE}/settings/fees?tab=trust-accounting`);
    await alice.getByTestId(`close-trust-account-${accountId}`).click();
    const dialog = alice.getByTestId("close-trust-account-dialog");
    await expect(dialog).toContainText(`Close ${LABEL}?`, { timeout: 30_000 });
    await expect(dialog.getByTestId("close-blockers")).toHaveCount(0);
    await expect(dialog.getByTestId("close-warning")).toHaveText(warning);
    await shot(alice, "01-close-dialog-warning.png");
    await dialog.getByTestId("close-trust-account-confirm").click();
    await expect(dialog).toBeHidden({ timeout: 20_000 });
    return warning;
  });

  const recon = `${BASE}/trust-accounting/reconciliation?account=${accountId}`;
  await check("C1", "Reconciliation (closed account): \"Final reconciliation\" entry and notice; no New Reconciliation", async () => {
    await alice.goto(recon);
    await expect(alice.getByRole("heading", { level: 1, name: "Reconciliation" })).toBeVisible({ timeout: 30_000 });
    await expect(alice.getByTestId("trust-account-chip")).toContainText("Closed");
    await expect(alice.getByTestId("final-reconciliation-btn")).toHaveText("Final reconciliation");
    await expect(alice.getByTestId("new-reconciliation-btn")).toHaveCount(0);
    await expect(alice.getByTestId("trust-account-notice")).toHaveCount(0);
    const text = `${LABEL} is closed. Its history is read-only, apart from its final reconciliation: ${prevName} and ${curName} are not locked yet. ${curName} can be reconciled from ${shortDate(curEnd)}.`;
    await expect(alice.getByTestId("final-reconciliation-notice")).toHaveText(text);
    await shot(alice, "02-reconciliation-final-entry.png");
    return text;
  });

  await check("D1", `Wizard: "Final Reconciliation", only ${prevName} and ${curName}; ${curName} not choosable yet`, async () => {
    await alice.getByTestId("final-reconciliation-btn").click();
    await expect(alice.getByRole("heading", { level: 1, name: "Final Reconciliation" })).toBeVisible({ timeout: 30_000 });
    const select = alice.getByTestId("final-month-select");
    await expect(select).toBeVisible();
    await expect(alice.getByTestId("period-end-input")).toHaveCount(0);
    const options = await select.locator("option").evaluateAll((os) => os.map((o) => [o.value, o.textContent, o.disabled]));
    const want = [["", "Choose a month", false], [prevEnd, prevName, false], [curEnd, `${curName} — from ${shortDate(curEnd)}`, true]];
    if (JSON.stringify(options) !== JSON.stringify(want)) throw new Error(`options ${JSON.stringify(options)}`);
    await shot(alice, "03-wizard-months.png");
    return JSON.stringify(options);
  });

  await check("D2", `${prevName}: statement imported, auto-matched, balanced, completed — the list locks`, async () => {
    await alice.getByTestId("final-month-select").selectOption(prevEnd);
    await alice.getByTestId("step-next-btn").click();
    const csv = [
      "Standard Bank Trust Account - RG-a",
      "Date,Description,Reference,Amount,Balance",
      `${prev(1)},Opening Balance,,0.00,0.00`,
      `${prev(3)},DEPOSIT ACME CORP,RGA-DEP-001,100.00,100.00`,
      `${prev(20)},EFT PAYMENT ACME CORP,RGA-PAY-001,-100.00,0.00`,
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
    await expect(alice.getByTestId("balance-summary")).toContainText("Reconciliation is balanced", { timeout: 30_000 });
    await shot(alice, "04-wizard-balanced.png");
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

  await check("F1", `Afterwards: the entry stays for ${curName} only; the wizard offers only ${curName}`, async () => {
    await alice.goto(recon);
    const text = `${LABEL} is closed. Its history is read-only, apart from its final reconciliation: ${curName} is not locked yet. ${curName} can be reconciled from ${shortDate(curEnd)}.`;
    await expect(alice.getByTestId("final-reconciliation-notice")).toHaveText(text, { timeout: 30_000 });
    await expect(alice.getByTestId("final-reconciliation-btn")).toBeVisible();
    await alice.getByTestId("final-reconciliation-btn").click();
    const select = alice.getByTestId("final-month-select");
    await expect(select).toBeVisible({ timeout: 30_000 });
    const options = await select.locator("option").evaluateAll((os) => os.map((o) => [o.value, o.disabled]));
    if (JSON.stringify(options) !== JSON.stringify([["", false], [curEnd, true]])) throw new Error(`options ${JSON.stringify(options)}`);
    await shot(alice, "07-after-only-closing-month.png");
    return JSON.stringify(options);
  });

  await check("G1", "Other writes stay closed: the Transactions page offers no Record on the closed account", async () => {
    await openTransactions(alice, accountId, prev(3));
    await expect(alice.getByTestId("trust-account-notice")).toHaveText(`${LABEL} is closed. Its history is read-only.`);
    await expect(alice.getByTestId("record-transaction-button")).toHaveCount(0);
    await shot(alice, "08-transactions-still-read-only.png");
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
