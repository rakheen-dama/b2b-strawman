// D-133 trust dashboard "Active Clients" counts distinct clients across ALL the firm's trust accounts
// — OBS through the UI (real Chromium via the Playwright library; never the founder's Playwright-MCP
// Chrome). Helpers are #1900's (qa_cycle/evidence/dashboard-active-clients/scripts/obs.cjs).
//
// The firm UI records, places and lists on the primary trust banking account only (no account
// picker on Transactions / Client Ledgers), so the one UI path that puts client money on a second
// General account is the trust take-on wizard. Seed 1 is therefore the Phase 93 take-on capstone,
// run first on the fresh stack (`pnpm test:e2e:take-on`, UI only: Bob adds G "Take-on Trust Banking
// Account" (General, NOT primary) and two investment accounts, takes on three clients' balances
// onto G and an s86(4) investment from G; Alice signs off). The seeded primary account
// "Mathebula & Partners Trust Account" holds nothing then.
// E2E mock-auth stack: app :3001, backend :8081, IDP :8090. As Alice (Bob only approves):
//   0. Dashboard: Active Clients = 3 (G's three clients) while the primary's own count is 0 —
//      the old card read the primary.
//   seed 2, on the primary through the UI (New Client → Start Onboarding → template matter →
//        Record Deposit; Bob approves the placement and the payment):
//        OnlyPrimary      R 1 000,00 (new client)
//        Bongani Nkosi    R   700,00 (a client taken on onto G with R150 000: on both accounts)
//        InvestedPrimary  R20 000,00, all of it placed in s86(4) from the primary into I4
//        Settled          R   300,00, R 300,00 payment → R 0
//   1. Dashboard: Active Clients = 5 (G: 3; primary: OnlyPrimary, InvestedPrimary; Bongani once;
//      Settled not counted). The old card would read 3 (the primary's count).
//   2. Client Ledgers (the primary) → Non-zero balances only: 3 clients found.
//   3. Read-only GETs: /api/trust-active-clients and every account's nonZeroOnly list — the union
//      of client ids equals the card, by id.
// No SQL. Writes ../obs.json and ../*.png. Usage: node obs.cjs (after the take-on spec)
const path = require("path");
const fs = require("fs");

const W = path.resolve(__dirname, "../../../..");
const { chromium, expect } = require(path.join(W, "frontend/node_modules/@playwright/test"));
const APP = "http://localhost:3001";
const API = "http://localhost:8081";
const IDP = "http://localhost:8090";
const ORG = "e2e-test-org";
const BASE = `${APP}/org/${ORG}`;
const LIST = `${BASE}/trust-accounting/client-ledgers`;
const OUT = path.resolve(__dirname, "..");
const FILE = path.join(OUT, "obs.json");
const TEMPLATE = /^Litigation \(Personal Injury \/ General\)/;
const RUN = Date.now().toString(36).slice(-4);
const BANK = "Investec";
// The s86(4) investment account the take-on capstone creates (qa/fixtures/take-on/README.md)
const IA = { name: "Take-on Investment 6574001", number: `6574${RUN}` };
const G_NAME = "Take-on Trust Banking Account";

const USERS = {
  alice: { userId: "user_e2e_alice", orgId: "org_e2e_test", orgSlug: ORG, orgRole: "org:owner" },
  bob: { userId: "user_e2e_bob", orgId: "org_e2e_test", orgSlug: ORG, orgRole: "org:admin" },
};

const out = { at: new Date().toISOString(), run: RUN, pre: null, seeded: [], steps: [], console: [], checks: [], notes: [], deferred: [] };
const check = (name, ok, detail) => {
  out.checks.push({ name, ok: !!ok, detail });
  console.log(`${ok ? "PASS" : "FAIL"} ${name}${detail !== undefined ? " — " + JSON.stringify(detail) : ""}`);
};
const save = () => fs.writeFileSync(FILE, JSON.stringify(out, null, 2));
const esc = (s) => s.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
// "R 1 010,00" / "-R 5,00" (en-ZA, NBSP group separators) → number
const money = (t) => {
  const neg = /[-−]/.test(t);
  const n = Number(t.replace(/[^\d,]/g, "").replace(",", "."));
  return neg ? -n : n;
};
const today = () => new Intl.DateTimeFormat("en-CA", { timeZone: "Africa/Johannesburg" }).format(new Date());

async function token(user) {
  const r = await fetch(`${IDP}/token`, { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(USERS[user]) });
  return (await r.json()).access_token;
}
async function get(tok, p) {
  const r = await fetch(`${API}${p}`, { headers: { Authorization: `Bearer ${tok}` } });
  if (!r.ok) throw new Error(`GET ${p} -> ${r.status}`);
  return r.json();
}
async function session(browser, user) {
  const ctx = await browser.newContext({ viewport: { width: 1440, height: 900 }, timezoneId: "Africa/Johannesburg", reducedMotion: "reduce" });
  await ctx.addCookies([{ name: "mock-auth-token", value: await token(user), domain: "localhost", path: "/", httpOnly: false, sameSite: "Lax" }]);
  const page = await ctx.newPage();
  page.on("console", (m) => { if (m.type() === "error") out.console.push(`${user}: ${m.text().slice(0, 300)}`); });
  page.on("pageerror", (e) => out.console.push(`${user}: ${String(e).slice(0, 300)}`));
  return page;
}
async function selectNative(select, label) {
  const option = select.locator("option", { hasText: label }).first();
  await expect(option).toBeAttached({ timeout: 15_000 });
  const value = await option.getAttribute("value");
  await select.selectOption(value);
  await expect(select).toHaveValue(value);
}
async function idFromTestId(locator, prefix) {
  const tid = await locator.getAttribute("data-testid");
  if (!tid || !tid.startsWith(prefix)) throw new Error(`expected data-testid ${prefix}<id>, got ${tid}`);
  return tid.slice(prefix.length);
}

// ── UI flows (as the e2e helpers and trust-balanced-month.spec.ts do them) ─────────────────────

async function createClient(page, name) {
  await page.goto(`${BASE}/clients`);
  await page.getByRole("button", { name: "New Client" }).click();
  const d = page.getByRole("dialog", { name: /^(Create Client|Additional Information)$/ });
  await expect(d).toBeVisible();
  await d.getByLabel("Name", { exact: true }).fill(name);
  await selectNative(d.getByLabel("Type", { exact: true }), "Individual");
  await d.getByLabel("Email", { exact: true }).fill(`${name.toLowerCase().replace(/[^a-z0-9]+/g, ".")}.${RUN}@obs.test`);
  await d.locator('input[name="addressLine1"]').fill("12 Rivonia Road");
  await d.locator('input[name="city"]').fill("Sandton");
  await d.locator('input[name="postalCode"]').fill("2196");
  await d.getByLabel(/^Country/).selectOption("ZA");
  await d.getByRole("button", { name: "Next" }).click();
  await expect(d.getByText("Step 2 of 2")).toBeVisible();
  await d.getByRole("button", { name: "Create Client" }).click();
  await expect(page.getByRole("heading", { level: 1, name })).toBeVisible({ timeout: 15_000 });
  await expect(page).toHaveURL(/\/clients\/[0-9a-f-]{36}/);
  const id = new URL(page.url()).pathname.match(/\/clients\/([0-9a-f-]{36})/)[1];
  const badge = page.getByTestId("lifecycle-badge");
  await expect(badge).toHaveText("Prospect");
  await page.getByRole("button", { name: "Start Onboarding" }).first().click();
  const confirm = page.getByRole("alertdialog", { name: "Start Onboarding" });
  await confirm.getByRole("button", { name: "Start Onboarding" }).click();
  await expect(confirm).toBeHidden({ timeout: 15_000 });
  await expect(badge).toHaveText("Onboarding", { timeout: 15_000 });
  return id;
}
async function createMatter(page, client, matter) {
  await page.goto(`${BASE}/matters`);
  await page.getByRole("button", { name: "New from Template" }).click();
  const d = page.getByRole("dialog", { name: /New from Template/ });
  await expect(d).toBeVisible();
  await d.getByRole("option", { name: TEMPLATE }).click();
  await d.getByRole("button", { name: "Next" }).click();
  await d.getByLabel(/Matter name/).fill(matter);
  await selectNative(d.getByLabel(/^Client/), client);
  await d.getByRole("button", { name: "Create Matter" }).click();
  await page.waitForURL(/\/matters\/[0-9a-f-]{36}/, { timeout: 15_000 });
  await expect(page.getByRole("heading", { level: 1, name: matter })).toBeVisible({ timeout: 15_000 });
  return new URL(page.url()).pathname.match(/\/matters\/([0-9a-f-]{36})/)[1];
}
async function openTransactions(page, filters = {}) {
  await page.goto(`${BASE}/trust-accounting/transactions?${new URLSearchParams(filters)}`);
  await expect(page.getByRole("heading", { level: 1, name: "Transactions" })).toBeVisible({ timeout: 30_000 });
}
const txRow = (page, ref) => page.locator('[data-testid^="transaction-row-"]', { hasText: ref });
async function recordTx(page, kind, { client, matter, amount, reference }) {
  await openTransactions(page);
  await page.getByTestId("record-transaction-button").click();
  await page.getByRole("menuitem", { name: `Record ${kind}`, exact: true }).click();
  const d = page.getByRole("dialog", { name: `Record ${kind}` });
  await expect(d).toBeVisible();
  const key = kind.toLowerCase();
  await d.getByTestId(`trust-${key}-customer-trigger`).click();
  await page.getByRole("option", { name: new RegExp(`^${esc(client)}(\\s|$)`) }).click();
  const mt = d.getByTestId(`trust-${key}-matter-trigger`);
  await expect(mt).toBeEnabled({ timeout: 15_000 });
  await mt.click();
  if (matter) await page.getByRole("option", { name: new RegExp(esc(matter)) }).click();
  else await page.getByRole("option").first().click();
  await d.getByLabel("Amount", { exact: true }).fill(amount);
  await d.getByLabel("Reference", { exact: true }).fill(reference);
  await d.getByRole("button", { name: `Record ${kind}`, exact: true }).click();
  await expect(d).toBeHidden({ timeout: 20_000 });
  await openTransactions(page);
  const row = txRow(page, reference);
  await expect(row).toHaveCount(1, { timeout: 15_000 });
  await expect(row).toContainText(kind === "Deposit" ? "RECORDED" : "AWAITING APPROVAL");
  return idFromTestId(row, "transaction-row-");
}
async function bobApproves(bob, txId) {
  await openTransactions(bob, { dateFrom: today(), dateTo: today() });
  const row = bob.getByTestId(`transaction-row-${txId}`);
  await expect(row).toContainText("AWAITING APPROVAL", { timeout: 15_000 });
  await bob.getByTestId(`approval-actions-${txId}`).getByRole("button", { name: "Approve", exact: true }).click();
  await expect(bob.getByText("Transaction approved", { exact: true })).toBeVisible({ timeout: 20_000 });
  await openTransactions(bob, { dateFrom: today(), dateTo: today() });
  await expect(row).toContainText("APPROVED");
  await expect(row).not.toContainText("AWAITING");
}
async function placeInvestment(page, { client, clientId, matterId, principal }) {
  await page.goto(`${BASE}/trust-accounting/investments`);
  await expect(page.getByTestId("investments-page")).toBeVisible({ timeout: 30_000 });
  await page.getByRole("button", { name: "Place Investment" }).first().click();
  const dialog = page.getByTestId("place-investment-dialog");
  await expect(dialog).toBeVisible();
  // Basis FIRST: changing it clears the account, client and matter (PlaceInvestmentDialog)
  await dialog.getByRole("radio", { name: "Section 86(4) — invested on a client's instruction" }).check();
  await dialog.getByTestId("investment-account-select").click();
  await page.getByRole("option", { name: new RegExp(`^${esc(IA.name)} \\(`) }).click();
  await dialog.getByLabel("Client ID", { exact: true }).fill(clientId);
  await dialog.getByLabel("Matter ID", { exact: true }).fill(matterId);
  await dialog.getByLabel("Institution", { exact: true }).fill(BANK);
  await dialog.getByLabel("Account Number", { exact: true }).fill(IA.number);
  await dialog.getByLabel("Principal", { exact: true }).fill(principal);
  await dialog.getByLabel("Interest Rate %", { exact: true }).fill("7.5");
  await dialog.getByLabel("Deposit Date", { exact: true }).fill(today());
  await dialog.getByRole("button", { name: "Place Investment", exact: true }).click();
  await expect(dialog).toBeHidden({ timeout: 30_000 });
  await page.reload();
  const invRow = page.locator('[data-testid^="investment-row-"]').filter({ hasText: client }).filter({ hasText: IA.name });
  await expect(invRow).toHaveCount(1, { timeout: 15_000 });
  await expect(invRow).toContainText("Awaiting approval");
  const investmentId = await idFromTestId(invRow, "investment-row-");
  await openTransactions(page, { dateFrom: today(), dateTo: today(), type: "INV_PLACE" });
  const row = page.locator('[data-testid^="transaction-row-"]').filter({ hasText: IA.name });
  await expect(row).toHaveCount(1, { timeout: 15_000 });
  await expect(row).toContainText("AWAITING APPROVAL");
  return { investmentId, txId: await idFromTestId(row, "transaction-row-") };
}

// ── The list page ─────────────────────────────────────────────────────────────────────────────
async function readList(page, label) {
  const pageEl = page.getByTestId("client-ledgers-page");
  await expect(pageEl).toBeVisible({ timeout: 15_000 });
  await page.waitForLoadState("networkidle").catch(() => {});
  const desc = (await pageEl.getByText(/\d+ clients? found/).textContent()).trim();
  const table = pageEl.getByTestId("client-ledgers-table");
  const headers = (await table.locator("thead th").allTextContents()).map((h) => h.trim());
  const rows = pageEl.locator('[data-testid^="ledger-row-"]');
  const n = await rows.count();
  const list = [];
  for (let i = 0; i < n; i++) {
    const r = rows.nth(i);
    const cells = (await r.locator("td").allTextContents()).map((c) => c.trim());
    const byHeader = Object.fromEntries(headers.map((h, j) => [h, cells[j]]));
    const bal = byHeader["General balance"] ?? byHeader["Trust Balance"];
    list.push({
      id: (await r.getAttribute("data-testid")).replace("ledger-row-", ""),
      name: cells[0],
      balance: bal === undefined ? null : money(bal),
      invested: byHeader["Invested (s86(4))"] === undefined ? null : money(byHeader["Invested (s86(4))"]),
      cells: byHeader,
    });
  }
  const shot = `${String(out.steps.length + 1).padStart(2, "0")}-${label}.png`;
  await page.screenshot({ path: path.join(OUT, shot), fullPage: true });
  const step = { label, url: page.url().replace(APP, ""), desc, headers, rowCount: n, rows: list, shot };
  out.steps.push(step);
  save();
  return step;
}


// ── The dashboard card ────────────────────────────────────────────────────────────────────────
async function readDashboard(page, label) {
  await page.goto(`${BASE}/trust-accounting`);
  await expect(page.getByRole("heading", { level: 1, name: "Trust Accounting" })).toBeVisible({ timeout: 15_000 });
  const card = page.getByTestId("summary-cards").getByRole("group", { name: "Active Clients" });
  await expect(card).toBeVisible({ timeout: 15_000 });
  await page.waitForLoadState("networkidle").catch(() => {});
  const value = (await card.locator('[data-slot="stat-card-value"]').textContent()).trim();
  const text = (await card.textContent()).trim();
  const shot = `${String(out.steps.length + 1).padStart(2, "0")}-${label}.png`;
  await page.screenshot({ path: path.join(OUT, shot), fullPage: true });
  const step = { label, url: page.url().replace(APP, ""), activeClients: value, cardText: text, shot };
  out.steps.push(step);
  save();
  return step;
}

async function openNonZeroList(page, label) {
  await page.goto(LIST);
  await expect(page.getByTestId("client-ledgers-page")).toBeVisible({ timeout: 15_000 });
  await Promise.all([page.waitForURL(/nonZeroOnly=true/, { timeout: 15_000 }), page.getByTestId("non-zero-filter").click()]);
  return readList(page, label);
}
async function nonZero(tok, accountId) {
  const p = await get(tok, `/api/trust-accounts/${accountId}/client-ledgers?nonZeroOnly=true&size=100`);
  return { total: p.page.totalElements, ids: p.content.map((l) => l.clientId).sort(), rows: p.content.map((l) => ({ id: l.clientId, name: l.clientName, balance: l.balance, invested: l.investedBalance })) };
}
async function firmLists(tok) {
  const accounts = await get(tok, "/api/trust-accounts");
  const per = {};
  const union = new Set();
  for (const a of accounts) {
    const nz = await nonZero(tok, a.id);
    per[a.accountName] = { id: a.id, type: a.accountType, isPrimary: a.isPrimary, status: a.status, nonZeroTotal: nz.total, clients: nz.rows };
    nz.ids.forEach((id) => union.add(id));
  }
  return { accounts, per, union: [...union].sort() };
}
const same = (a, b) => JSON.stringify([...a].sort()) === JSON.stringify([...b].sort());

(async () => {
  const tok = await token("alice");
  const browser = await chromium.launch();
  try {
    const page = await session(browser, "alice");
    const bob = await session(browser, "bob");

    // Pre-state (read-only): the take-on capstone's result
    const pre = await firmLists(tok);
    out.pre = { perAccount: pre.per, union: pre.union, apiActiveClients: (await get(tok, "/api/trust-active-clients")).activeClients };
    save();
    const P = pre.accounts.find((a) => a.isPrimary && a.accountType === "GENERAL");
    const G = pre.accounts.find((a) => a.accountName === G_NAME);
    if (!P || !G) throw new Error("expected the seeded primary and the take-on account G (run pnpm test:e2e:take-on first on a fresh stack)");
    const gList = pre.per[G_NAME];
    check("pre: G is General and not primary; the primary is a different General account", G.accountType === "GENERAL" && !G.isPrimary && P.id !== G.id, { G: G.accountName, P: P.accountName });
    check("pre: G holds 3 clients (taken on through the UI); the primary holds none", gList.nonZeroTotal === 3 && pre.per[P.accountName].nonZeroTotal === 0, { G: gList.clients, primary: pre.per[P.accountName].nonZeroTotal });

    // 0. The dashboard (its account is the primary) before seed 2
    const d0 = await readDashboard(page, "dashboard-after-take-on");
    check("0. dashboard: Active Clients reads 3 — G's clients — while the primary's own count is 0 (the old card's figure)", d0.activeClients === "3", d0.cardText);
    check("0. card hint reads 'Clients with trust balances, all trust accounts'", /Clients with trust balances, all trust accounts/.test(d0.cardText), d0.cardText);

    // Seed 2 on the primary, through the UI
    const both = gList.clients.find((c) => c.name === "Bongani Nkosi");
    if (!both || Number(both.balance) === 0) throw new Error("expected Bongani Nkosi with a general balance on G");
    const ids = { both: both.id };
    const matters = { both: { name: both.name, matter: null } };
    const seedClient = async (key, name, i) => {
      const t0 = Date.now();
      const id = await createClient(page, name);
      const matter = `OBS FW Matter ${i} ${RUN}`;
      const matterId = await createMatter(page, name, matter);
      ids[key] = id;
      matters[key] = { name, matter, matterId };
      out.seeded.push({ key, id, name, matterId, ms: Date.now() - t0 });
      save();
    };
    const deposit = (key, amount, n) =>
      recordTx(page, "Deposit", { client: matters[key].name, matter: matters[key].matter, amount, reference: `OBS-FW-DEP-${RUN}-${n}` });

    await seedClient("onlyPrimary", `OBS FW OnlyPrimary ${RUN}`, 1);
    await deposit("onlyPrimary", "1000.00", 1);
    await deposit("both", "700.00", 2);
    out.seeded.push({ key: "both", id: ids.both, name: both.name, note: "taken on onto G; R 700 deposited on the primary to its first matter" });
    await seedClient("investedPrimary", `OBS FW InvestedPrimary ${RUN}`, 3);
    await deposit("investedPrimary", "20000.00", 3);
    const placed = await placeInvestment(page, { client: matters.investedPrimary.name, clientId: ids.investedPrimary, matterId: matters.investedPrimary.matterId, principal: "20000.00" });
    await bobApproves(bob, placed.txId);
    out.investmentId = placed.investmentId;
    await seedClient("settled", `OBS FW Settled ${RUN}`, 4);
    await deposit("settled", "300.00", 4);
    const payId = await recordTx(page, "Payment", { client: matters.settled.name, matter: matters.settled.matter, amount: "300.00", reference: `OBS-FW-PAY-${RUN}-4` });
    await bobApproves(bob, payId);
    save();

    const bothP = await get(tok, `/api/trust-accounts/${P.id}/client-ledgers/${ids.both}`);
    const bothG = await get(tok, `/api/trust-accounts/${G.id}/client-ledgers/${ids.both}`);
    const inv = await get(tok, `/api/trust-accounts/${P.id}/client-ledgers/${ids.investedPrimary}`);
    out.cards = { bothOnPrimary: bothP.balance, bothOnG: bothG.balance, investedPrimary: { balance: inv.balance, investedBalance: inv.investedBalance } };
    check("seed: Bongani Nkosi R 700 on the primary and R 150 000 on G (cards, read-only GETs)", Number(bothP.balance) === 700 && Number(bothG.balance) === 150000, out.cards);
    check("seed: InvestedPrimary general R 0 on the primary, R 20 000 invested from it", Number(inv.balance) === 0 && Number(inv.investedBalance) === 20000, out.cards.investedPrimary);

    // 1. The dashboard after seed 2
    const d1 = await readDashboard(page, "dashboard-firmwide");
    check("1. dashboard: Active Clients reads 5 (G's 3 + OnlyPrimary + InvestedPrimary; Bongani once; Settled not counted)", d1.activeClients === "5", d1.cardText);

    // 2. Client Ledgers on the primary, Non-zero balances only (UI)
    const lp = await openNonZeroList(page, "ledgers-primary-nonzero");
    const lpIds = lp.rows.map((r) => r.id);
    check("2. primary Client Ledgers, Non-zero only (UI): 3 clients found — OnlyPrimary, Bongani Nkosi, InvestedPrimary", lp.desc === "3 clients found" && same(lpIds, [ids.onlyPrimary, ids.both, ids.investedPrimary]), { desc: lp.desc, names: lp.rows.map((r) => r.name) });

    // 3. API cross-checks (read-only), by client id
    const api = await get(tok, "/api/trust-active-clients");
    const post = await firmLists(tok);
    out.api = api;
    out.perAccount = post.per;
    out.union = post.union;
    const expected = [...gList.clients.map((c) => c.id), ids.onlyPrimary, ids.investedPrimary];
    check("3. GET /api/trust-active-clients = 5 = the card", api.activeClients === 5 && String(api.activeClients) === d1.activeClients, api);
    check("3. primary nonZeroOnly (API) = the UI list's ids (the old card's figure, 3)", same(post.per[P.accountName].clients.map((c) => c.id), lpIds) && post.per[P.accountName].nonZeroTotal === 3, post.per[P.accountName]);
    check("3. G nonZeroOnly unchanged by seed 2 (Amahle Zulu, Bongani Nkosi, Chantal Pillay)", same(post.per[G_NAME].clients.map((c) => c.id), gList.clients.map((c) => c.id)), post.per[G_NAME]);
    check("3. the investment accounts' nonZeroOnly lists are empty (invested money counts through its funding account)", post.accounts.filter((a) => a.accountType === "INVESTMENT").every((a) => post.per[a.accountName].nonZeroTotal === 0), post.accounts.filter((a) => a.accountType === "INVESTMENT").map((a) => a.accountName));
    check("3. union of every account's nonZeroOnly client ids = the 5 expected clients (Settled absent)", same(post.union, expected) && !post.union.includes(ids.settled), { union: post.union, expected: [...expected].sort() });
    check("3. card == size of that union", d1.activeClients === String(post.union.length), { card: d1.activeClients, union: post.union.length });

    check("console: no errors", out.console.length === 0, out.console);
  } catch (e) {
    out.error = String(e && e.stack ? e.stack : e).slice(0, 2000);
    console.error(out.error);
  } finally {
    out.deferred.push("The old card on this data was not observed in a browser (the stack runs the fix): the old figure is the primary account's nonZeroOnly totalElements by read-only GET (0 at step 0, 3 after seed 2), and the unfixed vitest shows the primary-only count. DEFERRED, not PASS.");
    out.deferred.push("G's 'Non-zero balances only' list cannot be opened in the UI (the Client Ledgers page shows the primary account; there is no account picker): G's per-account list is read by API only. DEFERRED, not PASS.");
    out.deferred.push("A closed trust account holding client money, and a client in debit, are not reachable through the UI (closing needs the account's client total and cashbook at R 0; a debit needs a posting past the sufficiency check): covered by FirmActiveClientsIntegrationTest only. DEFERRED, not PASS.");
    out.notes.push("Seed 1 is the take-on capstone spec (UI only, raw/e2e-take-on-seed.txt) on fresh stack 4; seed 2 is this script, UI only. Attempt 1 (stack 3, raw/obs-attempt1-*) stopped at its pre-check: the e2e seed creates a primary trust account, so 'record on a second account while it is the only one' was impossible.");
    out.notes.push("Restore: no setting or pre-existing record was changed; only additive seed data on a throwaway stack. Trust accounts and postings cannot be deleted in the UI, so the stack is wiped afterwards (e2e-down.sh).");
    out.pass = !out.error && out.checks.length > 0 && out.checks.every((c) => c.ok);
    save();
    await browser.close();
    console.log(out.pass ? "OBS PASS" : "OBS FAIL");
    process.exit(out.pass ? 0 : 1);
  }
})();
