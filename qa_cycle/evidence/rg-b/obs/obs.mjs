// RG-b OBS: the firm-wide monthly list stored with an entry recorded between two accounts' locks,
// in the browser, on the E2E mock-auth stack (http://localhost:3001) of this worktree, fresh. UI only
// (no SQL, no REST writes; the mock IDP hands out the session tokens, as every e2e suite does).
//
//   node qa_cycle/evidence/rg-b/obs/obs.mjs
//
// Built on rg-a/obs/obs.mjs. On a fresh stack the seeded account opens on the stack date (the seed
// sends no opened date) and has nothing dated last month, so last month's firm-wide scope is the two
// accounts this run creates. Story: accounts One and Two, opened on the 1st of last month; a deposit
// on each last month; One reconciled and locked; then a late deposit on One dated last month (the
// locked-month warning shows, the entry is recorded); then Two reconciled and locked — the firm-wide
// list is stored (before RG-b: "Not stored: …"), the late entry beside it, the position with it
// counted ties, so the timing sentence (not the shortfall warning). The warning branch cannot be
// reached through the product (each posting moves money and creditors alike); it is covered by
// FirmMonthlyListLockIntegrationTest, FirmMonthlyListServiceStoreTest and the page's vitest.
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
const [ty, tm] = today.split("-").map(Number);
const pad = (n) => String(n).padStart(2, "0");
const prevY = tm === 1 ? ty - 1 : ty;
const prevM = tm === 1 ? 12 : tm - 1;
const prev = (d) => `${prevY}-${pad(prevM)}-${pad(d)}`;
const prevEnd = prev(new Date(Date.UTC(prevY, prevM, 0)).getUTCDate());
const prevName = `${MONTHS[prevM - 1]} ${prevY}`;

const ONE = { name: "RG-b Account One", bank: "Standard Bank", branch: "051001", number: "6200007711" };
const TWO = { name: "RG-b Account Two", bank: "Standard Bank", branch: "051001", number: "6200007722" };
const label = (a) => `${a.name} · ••••${a.number.slice(-4)}`;
const CLIENT = "Acme Corp";
const MATTER = "Website Redesign";
const TIMING =
  "An entry dated in or before this month was recorded after an account's list was locked. The difference shown comes from that timing, not from a shortfall. See 'Entered after a list was locked'.";
note(`RG-b OBS ${new Date().toISOString()} — today ${today}; last month ${prevName} (ends ${prevEnd})`);

async function session(browser, user) {
  const users = {
    alice: { userId: "user_e2e_alice", orgId: "org_e2e_test", orgSlug: "e2e-test-org", orgRole: "org:owner" },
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
/** The amount beside `term` in a <dl> inside `scope`, digits and sign only ("R 1 234,50" -> "1234,50"). */
const dd = async (scope, term) =>
  (await scope.locator(`dt:text-is("${term}") + dd`).textContent()).replace(/[^\d,-]/g, "");

async function createAccount(page, a) {
  await page.goto(`${BASE}/settings/fees?tab=trust-accounting`);
  const section = page.getByTestId("trust-accounts-section");
  await expect(section).toBeVisible({ timeout: 30_000 });
  await page.getByTestId("add-trust-account-button").click();
  const dialog = page.getByTestId("create-trust-account-dialog");
  await expect(dialog).toBeVisible();
  await dialog.getByLabel("Account Name", { exact: true }).fill(a.name);
  await dialog.getByLabel("Bank Name", { exact: true }).fill(a.bank);
  await dialog.getByLabel("Branch Code", { exact: true }).fill(a.branch);
  await dialog.getByLabel("Account Number", { exact: true }).fill(a.number);
  await dialog.getByLabel("Opened Date", { exact: true }).fill(prev(1));
  await dialog.getByRole("button", { name: "Create Account", exact: true }).click();
  await expect(dialog).toBeHidden({ timeout: 20_000 });
  await page.reload();
  const row = section.locator('[data-testid^="trust-account-row-"]').filter({ hasText: a.name });
  await expect(row).toHaveCount(1, { timeout: 15_000 });
  return (await row.getAttribute("data-testid")).replace("trust-account-row-", "");
}

async function deposit(page, a, accountId, amount, reference, date, lockedWarning) {
  await page.goto(`${BASE}/trust-accounting/transactions?account=${accountId}&dateFrom=${date}&dateTo=${date}`);
  await expect(page.getByRole("heading", { level: 1, name: "Transactions" })).toBeVisible({ timeout: 30_000 });
  await page.getByTestId("record-transaction-button").click();
  await page.getByRole("menuitem", { name: "Record Deposit", exact: true }).click();
  const dialog = page.getByRole("dialog", { name: "Record Deposit" });
  await expect(dialog).toBeVisible();
  await expect(dialog.getByTestId("dialog-account-line")).toHaveText(`Into: ${label(a)}`);
  await dialog.getByTestId("trust-deposit-customer-trigger").click();
  await page.getByRole("option", { name: new RegExp(`^${CLIENT}(\\s|$)`) }).click();
  const matter = dialog.getByTestId("trust-deposit-matter-trigger");
  await expect(matter).toBeEnabled({ timeout: 15_000 });
  await matter.click();
  await page.getByRole("option", { name: new RegExp(MATTER) }).click();
  await dialog.getByLabel("Amount", { exact: true }).fill(amount);
  await dialog.getByLabel("Reference", { exact: true }).fill(reference);
  await dialog.getByLabel("Transaction Date").fill(date);
  await expect(dialog.getByTestId("locked-month-warning")).toHaveCount(lockedWarning ? 1 : 0);
  const warning = lockedWarning ? (await dialog.getByTestId("locked-month-warning").textContent()).trim() : null;
  if (lockedWarning) await shot(page, "03-late-deposit-locked-month-warning.png");
  await dialog.getByRole("button", { name: "Record Deposit", exact: true }).click();
  await expect(dialog).toBeHidden({ timeout: 20_000 });
  return warning;
}

async function reconcileAndLock(page, a, accountId, amount, reference, date, screenshot) {
  await page.goto(`${BASE}/trust-accounting/reconciliation/new?account=${accountId}`);
  await expect(page.getByTestId("step-select")).toBeVisible({ timeout: 30_000 });
  await expect(page.getByTestId("trust-account-chip")).toContainText(label(a));
  await page.getByTestId("period-end-input").fill(prevEnd);
  await page.getByTestId("step-next-btn").click();
  const csv = [
    `Standard Bank Trust Account - ${a.name}`,
    "Date,Description,Reference,Amount,Balance",
    `${prev(1)},Opening Balance,,0.00,0.00`,
    `${date},DEPOSIT ACME CORP,${reference},${amount}.00,${amount}.00`,
  ].join("\n") + "\n";
  const csvName = `statement-${a.number.slice(-4)}.csv`;
  fs.writeFileSync(path.join(OUT, csvName), csv);
  const upload = page.getByTestId("bank-statement-upload");
  await expect(upload).toBeVisible({ timeout: 15_000 });
  await upload.getByTestId("file-input").setInputFiles({ name: csvName, mimeType: "text/csv", buffer: Buffer.from(csv) });
  await expect(page.getByTestId("upload-result")).toContainText("Statement imported successfully", { timeout: 30_000 });
  await page.getByTestId("step-next-btn").click();
  await page.getByTestId("step-auto-match").getByTestId("auto-match-btn").click();
  await expect(page.getByTestId("auto-match-result")).toContainText("Auto-matched 1 line", { timeout: 30_000 });
  await page.getByTestId("step-auto-match").getByTestId("step-next-btn").click();
  await expect(page.getByTestId("balance-summary")).toContainText("Reconciliation is balanced", { timeout: 30_000 });
  const complete = page.getByTestId("complete-reconciliation-btn");
  await expect(complete).toBeEnabled({ timeout: 30_000 });
  await complete.click();
  const locked = page.getByTestId("step-complete").getByTestId("monthly-list-locked");
  await expect(locked).toContainText(`${prevName} list locked —`, { timeout: 30_000 });
  await shot(page, screenshot);
  return (await locked.textContent()).trim();
}

const browser = await chromium.launch();
const contexts = [];
let exitCode = 1;
try {
  const aliceCtx = await session(browser, "alice");
  contexts.push(aliceCtx);
  const alice = await aliceCtx.newPage();
  const ids = {};
  const allAccounts = `${BASE}/trust-accounting/reconciliation/all-accounts?periodEnd=${prevEnd}`;

  await check("A1", `Settings: add "${ONE.name}" and "${TWO.name}", General, opened ${prev(1)}`, async () => {
    ids.one = await createAccount(alice, ONE);
    ids.two = await createAccount(alice, TWO);
    return JSON.stringify(ids);
  });
  if (!ids.one || !ids.two) throw new Error("no accounts: stop");

  await check("A2", `${prevName}: R 100 into One on ${prev(3)}, R 200 into Two on ${prev(4)} (no locked-month warning)`, async () => {
    await deposit(alice, ONE, ids.one, "100", "RGB-DEP-ONE", prev(3), false);
    await deposit(alice, TWO, ids.two, "200", "RGB-DEP-TWO", prev(4), false);
  });

  await check("B1", `One's ${prevName} reconciled and locked through the wizard`, async () =>
    reconcileAndLock(alice, ONE, ids.one, "100", "RGB-DEP-ONE", prev(3), "01-one-locked.png"));

  await check("B2", `All accounts, ${prevName}: One locked, Two not locked, nothing stored yet`, async () => {
    await alice.goto(allAccounts);
    await expect(alice.getByTestId("firm-creditor-list-page")).toBeVisible({ timeout: 30_000 });
    await expect(alice.getByTestId(`firm-creditor-account-${ids.one}`)).toContainText("Reconciled and locked");
    await expect(alice.getByTestId(`firm-creditor-account-${ids.two}`)).toContainText("Not locked");
    await expect(alice.getByTestId("firm-list-stored")).toHaveCount(0);
    await shot(alice, "02-all-accounts-one-locked.png");
  });

  await check("C1", `A late R 50 deposit into One dated ${prev(10)}: the locked-month warning shows; recorded`, async () =>
    deposit(alice, ONE, ids.one, "50", "RGB-LATE-ONE", prev(10), true));

  await check("D1", `Two's ${prevName} reconciled and locked — the completion succeeds (HB-12)`, async () =>
    reconcileAndLock(alice, TWO, ids.two, "200", "RGB-DEP-TWO", prev(4), "04-two-locked.png"));

  await check("E1", `All accounts, ${prevName}: the firm-wide list is stored (no "Not stored" line)`, async () => {
    await alice.goto(allAccounts);
    await expect(alice.getByTestId("firm-list-stored")).toBeVisible({ timeout: 30_000 });
    await expect(alice.getByTestId("firm-list-not-stored")).toHaveCount(0);
    return (await alice.getByTestId("firm-list-stored").textContent()).trim();
  });

  await check("E2", "The locked figures: trust creditors R 300,00 against banking R 300,00, difference R 0,00", async () => {
    const c = alice.getByTestId("firm-creditor-comparison");
    const got = [await dd(c, "Trust creditors"), await dd(c, "Trust banking accounts"), await dd(c, "Difference")];
    if (JSON.stringify(got) !== JSON.stringify(["300,00", "300,00", "0,00"])) throw new Error(`locked ${JSON.stringify(got)}`);
    return JSON.stringify(got);
  });

  await check("E3", "Beside them, with the late entry counted: R 350,00 against R 350,00, difference R 0,00", async () => {
    const p = alice.getByTestId("firm-list-late-position");
    await expect(p).toContainText("With the late entries counted");
    const got = [await dd(p, "Trust creditors"), await dd(p, "Trust banking accounts"), await dd(p, "Difference")];
    if (JSON.stringify(got) !== JSON.stringify(["350,00", "350,00", "0,00"])) throw new Error(`counted ${JSON.stringify(got)}`);
    return JSON.stringify(got);
  });

  await check("E4", "The sentence: the timing effect, not a shortfall (no warning shown)", async () => {
    const n = alice.getByTestId("firm-list-late-note");
    await expect(n).toHaveText(TIMING);
    // scoped to the page: Next.js adds its own role="alert" route announcer to every page
    await expect(alice.getByTestId("firm-creditor-list-page").getByRole("alert")).toHaveCount(0);
    return (await n.textContent()).trim();
  });

  await check("E5", "Entered after a list was locked: the R 50 deposit, marked \"Stored with the list\"", async () => {
    const card = alice.getByTestId("firm-creditor-after-lock-card");
    await expect(card).toContainText("Entered after a list was locked");
    await expect(card.getByRole("columnheader", { name: "Stored with the list" })).toBeVisible();
    const row = card.locator('[data-testid^="firm-after-lock-entry-"]').filter({ hasText: "RGB-LATE-ONE" });
    await expect(row).toHaveCount(1);
    await expect(row).toContainText("Yes");
    await expect(row).toContainText(label(ONE));
    await shot(alice, "05-all-accounts-stored-with-late-entry.png");
    return (await row.textContent()).replace(/\s+/g, " ").trim();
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
