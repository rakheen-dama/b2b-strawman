// Founder ruling 2026-11-29: closing a matter locks new trust money until it is reopened — OBS
// through the UI (real Chromium via the Playwright library). E2E mock-auth stack built from this
// worktree: firm app :3001, backend :8081, IDP :8090. Modelled on PR #1908's OBS script
// (qa_cycle/evidence/court-date-closed-matter-guard/scripts/obs.cjs).
//
// Flow (firm UI; Alice = owner records, Bob = admin approves) on Website Redesign (its client):
//   1. Trust → Transactions → Record Deposit R1 000 on the matter (RECORDED); the matter's Trust tab
//      shows the quick actions.
//   2. Record Payment R1 000 on the matter; Bob approves it → the matter's trust balance is R0,00.
//   3. Close the matter through the UI (Close matter → gate report: TRUST_BALANCE_ZERO passes;
//      another gate fails on the seed data (observed: ALL_INFO_REQUESTS_CLOSED) → override with
//      justification; closure letter and statement unticked so nothing is generated or sent).
//   4. The matter's Trust tab (CLOSED): the balance, the lock note, no Deposit / Payment / Fee
//      Transfer quick actions.
//   5. Trust → Transactions → Record Deposit R250 on the closed matter: the dialog shows the
//      backend's refusal; nothing is posted (read-only GET of the matter's transactions).
//   6. Reopen the matter through the UI; the Trust tab offers the quick actions again; the same
//      deposit from the Transactions dialog is RECORDED.
// Restore (finally): the matter is ACTIVE (reopened in finally if needed) and its trust balance is
// back to R0,00 (Record Payment R250, Bob approves). No SQL; the non-UI calls are read-only GETs.
const path = require("path");
const fs = require("fs");
const { execSync } = require("child_process");

const W = path.resolve(__dirname, "../../../..");
const { chromium } = require(path.join(W, "frontend/node_modules/@playwright/test"));
const APP = "http://localhost:3001";
const API = "http://localhost:8081";
const IDP = "http://localhost:8090";
const ORG = "e2e-test-org";
const MATTER = "Website Redesign";
const OUT = path.resolve(__dirname, "..");
const RUN = Date.now().toString(36);
const DETAIL = "This matter is closed. Reopen it to post trust money to it.";
const JUSTIFICATION = `OBS trust-closed ${RUN}: closing with no fee note issued, to observe the trust lock.`;
const USERS = {
  alice: { userId: "user_e2e_alice", orgId: "org_e2e_test", orgSlug: ORG, orgRole: "org:owner" },
  bob: { userId: "user_e2e_bob", orgId: "org_e2e_test", orgSlug: ORG, orgRole: "org:admin" },
};

const esc = (t) => t.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
const dateIn = (zone, at) =>
  new Intl.DateTimeFormat("en-CA", { timeZone: zone, year: "numeric", month: "2-digit", day: "2-digit" }).format(at);

const out = { startedAt: new Date().toISOString(), gitHead: execSync("git rev-parse HEAD", { cwd: W }).toString().trim(), run: RUN, steps: [], console: [], checks: [], api: {}, ui: {}, restore: {} };
const check = (name, ok, detail) => out.checks.push({ name, ok: !!ok, detail });
const step = (s) => out.steps.push(`${new Date().toISOString()} ${s}`);
const save = () => fs.writeFileSync(path.join(OUT, "obs.json"), JSON.stringify(out, null, 2));
const shot = (page, name) => page.screenshot({ path: path.join(OUT, `obs-${name}.png`), fullPage: true, animations: "disabled" });

async function token(user = "alice") {
  const r = await fetch(`${IDP}/token`, { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(USERS[user]) });
  return (await r.json()).access_token;
}
async function apiGet(p) {
  const r = await fetch(`${API}${p}`, { headers: { Authorization: `Bearer ${await token()}` } });
  if (!r.ok) throw new Error(`GET ${p} -> ${r.status}`);
  return r.json();
}
const watch = (page, tag) => {
  page.on("console", (m) => m.type() === "error" && out.console.push(`[${tag}] ${m.text().slice(0, 300)}`));
  page.on("pageerror", (e) => out.console.push(`[${tag}] ${String(e).slice(0, 300)}`));
};

async function session(browser, user) {
  const ctx = await browser.newContext({ viewport: { width: 1440, height: 900 }, timezoneId: "Africa/Johannesburg" });
  const page = await ctx.newPage();
  watch(page, user);
  if (user === "alice") {
    await page.goto(`${APP}/mock-login`, { waitUntil: "load" });
    await page.getByRole("button", { name: "Sign In", exact: true }).click();
  } else {
    await ctx.addCookies([{ name: "mock-auth-token", value: await token(user), domain: "localhost", path: "/", httpOnly: false, sameSite: "Lax" }]);
    await page.goto(`${APP}/org/${ORG}/dashboard`, { waitUntil: "load" });
  }
  await page.waitForURL(/\/org\/.*\/dashboard/, { timeout: 60000 });
  return page;
}

async function openTransactions(page, date) {
  await page.goto(`${APP}/org/${ORG}/trust-accounting/transactions?dateFrom=${date}&dateTo=${date}`, { waitUntil: "load" });
  await page.getByRole("heading", { level: 1, name: "Transactions" }).waitFor({ timeout: 30000 });
}
const txRow = (page, reference) => page.locator("main tbody tr", { hasText: reference });

/** Transactions → Record Deposit / Payment dialog filled for the matter; returns the open dialog. */
async function fillPosting(page, kind, o) {
  await openTransactions(page, o.date);
  await page.getByTestId("record-transaction-button").click();
  await page.getByRole("menuitem", { name: `Record ${kind}`, exact: true }).click();
  const dialog = page.getByRole("dialog", { name: `Record ${kind}` });
  await dialog.waitFor();
  const k = kind.toLowerCase();
  await dialog.getByTestId(`trust-${k}-customer-trigger`).click();
  await page.getByRole("option", { name: new RegExp(`^${esc(o.client)}(\\s|$)`) }).click();
  const matterTrigger = dialog.getByTestId(`trust-${k}-matter-trigger`);
  await matterTrigger.click();
  await page.getByRole("option", { name: new RegExp(esc(MATTER)) }).click();
  await dialog.getByLabel("Amount", { exact: true }).fill(o.amount);
  await dialog.getByLabel("Reference", { exact: true }).fill(o.reference);
  await dialog.getByLabel("Transaction Date").fill(o.date);
  return dialog;
}
async function post(page, kind, o) {
  const dialog = await fillPosting(page, kind, o);
  await dialog.getByRole("button", { name: `Record ${kind}`, exact: true }).click();
  await dialog.waitFor({ state: "hidden", timeout: 20000 });
  await openTransactions(page, o.date);
  const row = txRow(page, o.reference);
  await row.first().waitFor({ timeout: 20000 });
  const testId = await row.first().getAttribute("data-testid");
  return { id: testId ? testId.replace("transaction-row-", "") : null, text: (await row.first().innerText()).replace(/\s+/g, " ") };
}
async function bobApproves(bob, txId, date) {
  await openTransactions(bob, date);
  await bob.getByTestId(`approval-actions-${txId}`).getByRole("button", { name: "Approve", exact: true }).click();
  await bob.getByText("Transaction approved", { exact: true }).waitFor({ timeout: 20000 });
}

async function openTrustTab(page, matterId) {
  await page.goto(`${APP}/org/${ORG}/matters/${matterId}?tab=trust`, { waitUntil: "load" });
  await page.getByTestId("trust-balance-primary").waitFor({ timeout: 30000 });
}
/** What the matter's Trust tab offers: the balance, the quick actions, the lock note. */
async function trustTabState(page) {
  const card = page.getByTestId("trust-balance-card");
  const note = card.getByTestId("trust-matter-closed-note");
  const count = (name) => card.getByRole("button", { name, exact: true }).count();
  return {
    balance: (await card.getByTestId("trust-balance-primary").innerText()).trim(),
    recordDeposit: await count("Record Deposit"),
    recordPayment: await count("Record Payment"),
    feeTransfer: await count("Fee Transfer"),
    note: (await note.count()) ? (await note.innerText()).trim() : null,
  };
}
const noActions = (s) => s.recordDeposit === 0 && s.recordPayment === 0 && s.feeTransfer === 0;
const allActions = (s) => s.recordDeposit === 1 && s.recordPayment === 1 && s.feeTransfer === 1;

async function matterStatus(id) {
  return (await apiGet(`/api/matters/${id}`)).status;
}
async function matterBalance(id) {
  return (await apiGet(`/api/matters/${id}/trust-balance`)).balance;
}
async function uncheck(scope, testId) {
  const box = scope.getByTestId(testId);
  if ((await box.count()) && (await box.getAttribute("data-state")) === "checked") await box.click();
}
async function closeMatterInUi(firm, matterId) {
  await firm.goto(`${APP}/org/${ORG}/matters/${matterId}`, { waitUntil: "load" });
  await firm.getByTestId("close-matter-btn").click();
  const dialog = firm.getByTestId("matter-closure-dialog");
  await dialog.getByTestId("matter-closure-step-1").waitFor();
  await dialog.getByTestId("matter-closure-report").waitFor({ timeout: 30000 });
  out.ui.closureGateFails = await dialog.locator("[data-testid^='matter-closure-gate-fail-']").evaluateAll((els) => els.map((e) => e.getAttribute("data-testid")));
  await shot(firm, "3a-close-matter-gates");
  await dialog.getByTestId("matter-closure-next-btn").click();
  const step2 = dialog.getByTestId("matter-closure-step-2");
  await step2.waitFor();
  await uncheck(step2, "matter-closure-generate-letter-checkbox");
  await uncheck(step2, "matter-closure-generate-soa-checkbox");
  await step2.getByTestId("matter-closure-override-toggle").click();
  await step2.getByTestId("matter-closure-override-justification-input").fill(JUSTIFICATION);
  await shot(firm, "3b-close-matter-override");
  await step2.getByTestId("matter-closure-confirm-close-btn").click();
  await firm.getByText("Matter closed").first().waitFor({ timeout: 30000 });
  await dialog.waitFor({ state: "hidden", timeout: 15000 });
  await firm.getByTestId("reopen-matter-btn").waitFor({ timeout: 15000 });
}
async function reopenMatterInUi(firm, matterId) {
  await firm.goto(`${APP}/org/${ORG}/matters/${matterId}`, { waitUntil: "load" });
  await firm.getByTestId("reopen-matter-btn").click();
  const dialog = firm.getByTestId("matter-reopen-dialog");
  await dialog.waitFor();
  await dialog.getByTestId("matter-reopen-notes-input").fill(`OBS trust-closed ${RUN}: reopened to post trust money again.`);
  await dialog.getByTestId("matter-reopen-confirm-btn").click();
  await dialog.waitFor({ state: "hidden", timeout: 30000 });
  await firm.getByTestId("close-matter-btn").waitFor({ timeout: 30000 });
}

(async () => {
  const browser = await chromium.launch();
  let alice = null;
  let bob = null;
  let matter = null;
  let client = null;
  const today = dateIn("Africa/Johannesburg", new Date());
  out.todaySA = today;
  try {
    const mb = await apiGet("/api/matters");
    matter = (Array.isArray(mb) ? mb : mb.content || []).find((m) => m.name === MATTER);
    const detail = await apiGet(`/api/matters/${matter.id}`);
    out.matter = { id: matter.id, name: matter.name, statusAtStart: detail.status, customerId: detail.clientId, balanceAtStart: await matterBalance(matter.id) };
    client = await apiGet(`/api/clients/${detail.clientId}`);
    out.client = { id: client.id, name: client.name };
    check("start: the matter is ACTIVE with R0,00 trust", detail.status === "ACTIVE" && Number(out.matter.balanceAtStart) === 0, out.matter);
    alice = await session(browser, "alice");
    bob = await session(browser, "bob");

    // 1. Deposit on the ACTIVE matter; the Trust tab offers the quick actions.
    step("1. deposit R1 000");
    out.ui.deposit1 = await post(alice, "Deposit", { client: client.name, amount: "1000", reference: `OBS-DEP1-${RUN}`, date: today });
    check("1. deposit R1 000 RECORDED", /RECORDED/.test(out.ui.deposit1.text), out.ui.deposit1);
    await openTrustTab(alice, matter.id);
    out.ui.activeTab = await trustTabState(alice);
    await shot(alice, "1-active-trust-tab");
    check("1. ACTIVE Trust tab: Deposit / Payment / Fee Transfer offered, no note", allActions(out.ui.activeTab) && out.ui.activeTab.note === null, out.ui.activeTab);

    // 2. Pay it out to zero.
    step("2. payment R1 000, Bob approves");
    out.ui.payment1 = await post(alice, "Payment", { client: client.name, amount: "1000", reference: `OBS-PAY1-${RUN}`, date: today });
    await bobApproves(bob, out.ui.payment1.id, today);
    out.matter.balanceAfterPayout = await matterBalance(matter.id);
    check("2. payment approved: the matter's trust balance is R0,00", Number(out.matter.balanceAfterPayout) === 0, out.matter.balanceAfterPayout);

    // 3. Close through the UI.
    step("3. close the matter through the UI");
    await closeMatterInUi(alice, matter.id);
    out.matter.afterClose = await matterStatus(matter.id);
    check("3. closed through the UI: CLOSED; TRUST_BALANCE_ZERO did not fail", out.matter.afterClose === "CLOSED" && !out.ui.closureGateFails.some((g) => /TRUST_BALANCE_ZERO/.test(g)), { status: out.matter.afterClose, gateFails: out.ui.closureGateFails });

    // 4. The closed matter's Trust tab.
    await openTrustTab(alice, matter.id);
    out.ui.closedTab = await trustTabState(alice);
    await shot(alice, "4-closed-trust-tab");
    check("4. CLOSED Trust tab: balance shown, the lock note, no quick actions", noActions(out.ui.closedTab) && out.ui.closedTab.note === DETAIL && /0[,.]00/.test(out.ui.closedTab.balance), out.ui.closedTab);

    // 5. A deposit from the Transactions dialog is refused in the dialog.
    step("5. deposit on the closed matter from the Transactions dialog");
    const refusedRef = `OBS-DEP2-${RUN}`;
    const dialog = await fillPosting(alice, "Deposit", { client: client.name, amount: "250", reference: refusedRef, date: today });
    await dialog.getByRole("button", { name: "Record Deposit", exact: true }).click();
    const err = dialog.locator("p.text-destructive");
    await err.waitFor({ timeout: 20000 });
    out.ui.refusal = (await err.innerText()).trim();
    await shot(alice, "5-deposit-refused-in-dialog");
    check("5. the dialog shows the refusal and stays open", out.ui.refusal === DETAIL && (await dialog.isVisible()), out.ui.refusal);
    await dialog.getByRole("button", { name: "Cancel" }).click().catch(() => alice.keyboard.press("Escape"));
    const txs = await apiGet(`/api/trust-accounts/${out.ui.accountId || (await primaryAccount())}/transactions?matterId=${matter.id}&size=200`);
    out.api.refusedRowCount = (txs.content || []).filter((t) => t.reference === refusedRef).length;
    out.matter.balanceAfterRefusal = await matterBalance(matter.id);
    check("5. nothing posted: no row with the refused reference, balance still R0,00", out.api.refusedRowCount === 0 && Number(out.matter.balanceAfterRefusal) === 0, { rows: out.api.refusedRowCount, balance: out.matter.balanceAfterRefusal });

    // 6. Reopen through the UI; the deposit goes through.
    step("6. reopen the matter through the UI, deposit again");
    await reopenMatterInUi(alice, matter.id);
    out.matter.afterReopen = await matterStatus(matter.id);
    check("6. reopened through the UI: ACTIVE", out.matter.afterReopen === "ACTIVE", out.matter.afterReopen);
    await openTrustTab(alice, matter.id);
    out.ui.reopenedTab = await trustTabState(alice);
    check("6. reopened Trust tab: quick actions back, no note", allActions(out.ui.reopenedTab) && out.ui.reopenedTab.note === null, out.ui.reopenedTab);
    out.ui.deposit3 = await post(alice, "Deposit", { client: client.name, amount: "250", reference: `OBS-DEP3-${RUN}`, date: today });
    out.matter.balanceAfterReopenDeposit = await matterBalance(matter.id);
    await openTrustTab(alice, matter.id);
    await shot(alice, "6-reopened-deposit-recorded");
    check("6. deposit after reopen RECORDED; the matter holds R250,00", /RECORDED/.test(out.ui.deposit3.text) && Number(out.matter.balanceAfterReopenDeposit) === 250, { row: out.ui.deposit3, balance: out.matter.balanceAfterReopenDeposit });
    check("no console errors on the firm app", !out.console.length, out.console);
  } catch (e) {
    out.error = String(e && e.stack ? e.stack : e);
    if (alice) await shot(alice, "error").catch(() => {});
  } finally {
    try {
      if (alice && matter) {
        if ((await matterStatus(matter.id)) === "CLOSED") await reopenMatterInUi(alice, matter.id);
        const left = Number(await matterBalance(matter.id));
        if (left > 0 && client) {
          const pay = await post(alice, "Payment", { client: client.name, amount: String(left), reference: `OBS-RESTORE-${RUN}`, date: today });
          await bobApproves(bob, pay.id, today);
        }
        out.restore.matterStatus = await matterStatus(matter.id);
        out.restore.balance = await matterBalance(matter.id);
      }
    } catch (e) {
      out.restoreError = String(e).slice(0, 400);
    }
    out.finishedAt = new Date().toISOString();
    out.allChecksPass = !out.error && !out.restoreError && out.restore.matterStatus === "ACTIVE" && Number(out.restore.balance) === 0 && out.checks.length > 0 && out.checks.every((c) => c.ok);
    save();
    await browser.close();
    process.exitCode = out.allChecksPass ? 0 : 1;
    console.log(JSON.stringify({ allChecksPass: out.allChecksPass, error: out.error, restoreError: out.restoreError, checks: out.checks.length, failed: out.checks.filter((c) => !c.ok).map((c) => c.name) }, null, 2));
  }
})();

/** The tenant's primary ACTIVE trust account (read-only). */
async function primaryAccount() {
  const accounts = await apiGet("/api/trust-accounts");
  const list = Array.isArray(accounts) ? accounts : accounts.content || [];
  const primary = list.find((a) => a.isPrimary && a.status === "ACTIVE") || list[0];
  out.ui.accountId = primary.id;
  return primary.id;
}
