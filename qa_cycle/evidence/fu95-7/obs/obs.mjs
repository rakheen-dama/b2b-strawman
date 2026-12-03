// FU-95-7 OBS (XC-2, D-43, F-683B-2): on a fresh E2E stack built from the PR branch —
//  - API: Carol (member, VIEW_TRUST, no MANAGE_TRUST) gets no full trust or investment account
//    number from the account list, the single account, or the investment reads; the full-number
//    endpoint refuses her (403) and answers Alice (owner); Alice's list is masked too.
//  - Browser: Carol's Settings › Trust accounting and Investments pages, and Alice's Settings rows
//    and Place Investment option, carry none of the firm's full numbers anywhere in the page HTML
//    (RSC payload included); Alice's Edit dialog shows the full number and still saves.
// Every full number is read from the database (read-only psql) so the leak check covers every
// account and placement on the stack. Set-up through the public API only. The notes edit is
// restored in a finally. Exits non-zero on a failed check.
// Run from the repo root: node qa_cycle/evidence/fu95-7/obs/obs.mjs   (writes obs.txt next to it)
import { execFileSync } from "node:child_process";
import { randomUUID } from "node:crypto";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const DIR = path.dirname(fileURLToPath(import.meta.url));
const BE = "http://localhost:8081", IDP = "http://localhost:8090", FE = "http://localhost:3001";
const ORG = `${FE}/org/e2e-test-org`;
const ROLE = { alice: "owner", bob: "admin", carol: "member" };
const LOG = path.join(DIR, "obs.txt");
fs.writeFileSync(LOG, `# obs.mjs ${new Date().toISOString()}\n`);
const note = (s) => { console.log(s); fs.appendFileSync(LOG, s + "\n"); };
const results = [];
const check = (id, label, pass, observed) => {
  results.push(pass);
  note(`${pass ? "PASS" : "FAIL"} [${id}] ${label}${observed === undefined ? "" : " :: " + (typeof observed === "string" ? observed : JSON.stringify(observed))}`);
};

const tokens = {};
async function token(u) {
  if (tokens[u]) return tokens[u];
  const r = await fetch(`${IDP}/token`, { method: "POST", headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ userId: `user_e2e_${u}`, orgId: "e2e-test-org", orgSlug: "e2e-test-org", orgRole: ROLE[u] }) });
  return (tokens[u] = (await r.json()).access_token);
}
async function call(user, method, p, body) {
  const headers = { Authorization: `Bearer ${await token(user)}` };
  if (method !== "GET") headers["Idempotency-Key"] = randomUUID();
  if (body !== undefined) headers["Content-Type"] = "application/json";
  const r = await fetch(BE + p, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) });
  const text = await r.text();
  let data = null; try { data = text ? JSON.parse(text) : null; } catch { data = text; }
  return { status: r.status, data, text };
}
async function ok(user, method, p, body) {
  const r = await call(user, method, p, body);
  if (r.status >= 300) throw new Error(`${method} ${p} -> ${r.status} ${r.text}`);
  return r.data;
}
const sql = (q) => execFileSync("docker", ["exec", "e2e-postgres", "psql", "-U", "postgres", "-d", "app", "-At", "-F", " | ",
  "-c", "SET default_transaction_read_only = on", "-c", q]).toString().replace(/^SET\n/, "").trim();
const S = sql("select schema_name from public.org_schema_mapping where external_org_id='e2e-test-org'");

async function client(name, matter) {
  const c = await ok("alice", "POST", "/api/clients", { name, email: `${name.replace(/\W+/g, ".").toLowerCase()}@obs.example.com`, phone: "+27110000000", addressLine1: "1 Long Street", city: "Cape Town", postalCode: "8001", country: "ZA", notes: "obs" });
  await ok("alice", "POST", `/api/clients/${c.id}/transition`, { targetStatus: "ONBOARDING", notes: "obs" });
  for (const cl of await ok("alice", "GET", `/api/clients/${c.id}/checklists`)) for (const i of cl.items ?? []) {
    if (["COMPLETED", "SKIPPED"].includes(i.status)) continue;
    const r = await call("alice", "PUT", `/api/checklist-items/${i.id}/complete`, { notes: "obs" });
    if (r.status >= 300) await call("alice", "PUT", `/api/checklist-items/${i.id}/skip`, { reason: "obs" });
  }
  if ((await ok("alice", "GET", `/api/clients/${c.id}`)).lifecycleStatus !== "ACTIVE") await ok("alice", "POST", `/api/clients/${c.id}/transition`, { targetStatus: "ACTIVE", notes: "obs" });
  return { id: c.id, m: (await ok("alice", "POST", "/api/matters", { name: matter, description: "obs", clientId: c.id })).id };
}

// --- fixtures: a s86(4) investment account and a placement into it from the default banking account
const INV_NUMBER = "6200077771", PLACEMENT_NUMBER = "FD-7770004321";
const accounts0 = await ok("alice", "GET", "/api/trust-accounts");
const A = accounts0.find((a) => a.isDefault) ?? accounts0[0];
note(`banking: ${A.accountName} (${A.id})`);
const I = await ok("alice", "POST", "/api/trust-accounts", { accountName: "FU95-7 Fixed Deposit", bankName: "Investec", branchCode: "580105", accountNumber: INV_NUMBER, accountType: "INVESTMENT", investmentBasis: "CLIENT_INSTRUCTION", requireDualApproval: false, openedDate: "2026-01-01", notes: "obs" });
note(`investment account: ${I.accountName} (${I.id})`);
const c = await client("Masking Client", "Masking Matter");
await ok("alice", "POST", `/api/trust-accounts/${A.id}/transactions/deposit`, { clientId: c.id, matterId: c.m, amount: 10000, reference: "FU957-DEP", description: "obs", transactionDate: "2026-11-02" });
const placed = await ok("alice", "POST", `/api/trust-accounts/${A.id}/investments`, { investmentAccountId: I.id, institution: "ABSA Bank", accountNumber: PLACEMENT_NUMBER, principal: 4000, interestRate: 0.07, depositDate: "2026-11-04", notes: "obs", investmentBasis: "CLIENT_INSTRUCTION", clientId: c.id, matterId: c.m });
note(`placement: ${placed.id} (${placed.institution})`);

// Every full number on the stack (masked numbers are longer than four characters)
const NUMBERS = sql(`select account_number from ${S}.trust_accounts union select account_number from ${S}.trust_investments`)
  .split("\n").map((n) => n.trim()).filter((n) => n.length > 4);
note(`full numbers on the stack (psql, read-only): ${NUMBERS.length} — ${NUMBERS.map((n) => "…" + n.slice(-4)).join(", ")}`);
check("F", "the stack holds the seeded account, the new investment account and the placement", [INV_NUMBER, PLACEMENT_NUMBER].every((n) => NUMBERS.includes(n)) && NUMBERS.length >= 3);
const leaks = (s) => NUMBERS.filter((n) => s.includes(n));

// --- API
for (const [who, p] of [
  ["carol", "/api/trust-accounts?includeClosed=true"],
  ["carol", `/api/trust-accounts/${I.id}`],
  ["carol", `/api/trust-accounts/${A.id}`],
  ["carol", "/api/trust-investments?size=100"],
  ["carol", `/api/trust-accounts/${A.id}/investments?size=100`],
  ["carol", `/api/trust-investments/${placed.id}`],
  ["alice", "/api/trust-accounts?includeClosed=true"],
  ["alice", `/api/trust-investments/${placed.id}`],
]) {
  const r = await call(who, "GET", p);
  check("API", `${who} GET ${p} -> 200, no "accountNumber" key, no full number`, r.status === 200 && !r.text.includes('"accountNumber"') && leaks(r.text).length === 0,
    { status: r.status, leaks: leaks(r.text).map((n) => "…" + n.slice(-4)), hasKey: r.text.includes('"accountNumber"') });
}
const carolI = await ok("carol", "GET", `/api/trust-accounts/${I.id}`);
check("API", "carol's single account names it by the last four", carolI.accountNumberLast4 === "7771", carolI.accountNumberLast4);
const carolInv = await ok("carol", "GET", `/api/trust-investments/${placed.id}`);
check("API", "carol's investment carries institution + last four", carolInv.institution === "ABSA Bank" && carolInv.accountNumberLast4 === "4321", { institution: carolInv.institution, last4: carolInv.accountNumberLast4 });
const carolNumber = await call("carol", "GET", `/api/trust-accounts/${I.id}/account-number`);
check("API", "carol GET .../account-number -> 403", carolNumber.status === 403, { status: carolNumber.status, title: carolNumber.data?.title });
const aliceNumber = await call("alice", "GET", `/api/trust-accounts/${I.id}/account-number`);
check("API", "alice GET .../account-number -> 200 with the full number", aliceNumber.status === 200 && aliceNumber.data?.accountNumber === INV_NUMBER, { status: aliceNumber.status, last4: aliceNumber.data?.accountNumber?.slice(-4) });

// --- browser
const { chromium } = await import(path.join(DIR, "../../../../frontend/node_modules/@playwright/test/index.mjs"));
const browser = await chromium.launch();
const consoleLog = [];
async function login(label) {
  const ctx = await browser.newContext({ viewport: { width: 1280, height: 900 }, locale: "en-ZA", timezoneId: "Africa/Johannesburg" });
  const page = await ctx.newPage();
  page.on("pageerror", (e) => consoleLog.push(`[${label}] pageerror ${e.message.slice(0, 200)}`));
  page.on("response", (r) => { if (r.status() >= 500) consoleLog.push(`[${label}] http ${r.status()} ${r.url()}`); });
  await page.goto(`${FE}/mock-login`);
  await page.getByLabel("Select User").selectOption({ label });
  await page.getByRole("button", { name: "Sign In", exact: true }).click();
  await page.waitForURL(/\/org\/e2e-test-org\/dashboard/, { timeout: 60000 });
  return page;
}
const settle = async (p) => { await p.waitForLoadState("networkidle"); await p.waitForTimeout(700); };
const text = async (l) => ((await l.count()) ? (await l.first().innerText()).replace(/\s*\n+\s*/g, " | ").trim() : null);
const pageLeaks = async (p) => leaks(await p.content()).map((n) => "…" + n.slice(-4));

let restoreNotes = false;
try {
  // Carol (member): Settings › Trust accounting, then Investments
  const carol = await login("Carol (Member)");
  await carol.goto(`${ORG}/settings/fees?tab=trust-accounting`);
  await settle(carol);
  const carolSection = carol.getByTestId("trust-accounts-section");
  note(`carol settings: section ${(await carolSection.count()) ? "shown" : "not shown"}; url ${carol.url()}`);
  note(`carol settings rows: ${await text(carol.getByTestId("trust-accounts-list"))}`);
  check("UI", "carol Settings page HTML (RSC payload included) carries no full number", (await pageLeaks(carol)).length === 0, await pageLeaks(carol));
  await carol.goto(`${ORG}/trust-accounting/investments`);
  await settle(carol);
  const cell = carol.getByTestId("investment-account-cell").filter({ hasText: "ABSA Bank" });
  const cellText = await text(cell);
  note(`carol investments cell: ${cellText}`);
  check("UI", "carol's investments register names the placement 'ABSA Bank · ••••4321'", (cellText ?? "").includes("ABSA Bank · ••••4321"), cellText);
  check("UI", "carol Investments page HTML carries no full number", (await pageLeaks(carol)).length === 0, await pageLeaks(carol));

  // Alice (owner): Settings rows, the Edit dialog (full number) and a save, then Place Investment
  const alice = await login("Alice (Owner)");
  await alice.goto(`${ORG}/settings/fees?tab=trust-accounting`);
  await alice.getByTestId("trust-accounts-section").waitFor({ timeout: 60000 });
  await settle(alice);
  const row = alice.getByTestId(`trust-account-row-${I.id}`);
  const rowText = await text(row);
  note(`alice settings row: ${rowText}`);
  check("UI", "alice's Settings row reads 'FU95-7 Fixed Deposit · ••••7771' and 'Investec · 580105'", (rowText ?? "").includes("FU95-7 Fixed Deposit · ••••7771") && (rowText ?? "").includes("Investec · 580105"), rowText);
  check("UI", "alice Settings page HTML carries no full number before Edit", (await pageLeaks(alice)).length === 0, await pageLeaks(alice));

  await alice.getByTestId(`edit-trust-account-${I.id}`).click();
  const edit = alice.getByTestId("edit-trust-account-dialog");
  await edit.waitFor();
  const numberField = edit.getByLabel("Account Number", { exact: true });
  await alice.waitForFunction((n) => [...document.querySelectorAll("input")].some((i) => i.value === n), INV_NUMBER, { timeout: 30000 });
  check("UI", "alice's Edit dialog shows the full number (MANAGE_TRUST read)", (await numberField.inputValue()) === INV_NUMBER, "…" + (await numberField.inputValue()).slice(-4));
  restoreNotes = true;
  await edit.getByLabel("Notes (Optional)").fill("FU95-7 OBS edit");
  await edit.getByTestId("edit-trust-account-save").click();
  await edit.waitFor({ state: "hidden", timeout: 30000 });
  const afterEdit = await ok("alice", "GET", `/api/trust-accounts/${I.id}`);
  check("UI", "the edit saves (notes now 'FU95-7 OBS edit'; number unchanged — psql)", afterEdit.notes === "FU95-7 OBS edit" && sql(`select account_number from ${S}.trust_accounts where id='${I.id}'`) === INV_NUMBER, afterEdit.notes);

  await alice.goto(`${ORG}/trust-accounting/investments`);
  await settle(alice);
  await alice.getByRole("button", { name: "Place Investment" }).click();
  const dialog = alice.getByTestId("place-investment-dialog");
  await dialog.waitFor();
  await dialog.getByRole("radio", { name: "Section 86(4) — invested on a client's instruction" }).check();
  await dialog.getByTestId("investment-account-select").click();
  await alice.getByRole("listbox").waitFor();
  const options = await alice.getByRole("option").allInnerTexts();
  note(`alice place-investment options: ${JSON.stringify(options)}`);
  check("UI", "the Place Investment option reads 'FU95-7 Fixed Deposit · ••••7771 (Investec)'", options.includes("FU95-7 Fixed Deposit · ••••7771 (Investec)"), options);
  check("UI", "alice Investments page with the open picker carries no full number", (await pageLeaks(alice)).length === 0, await pageLeaks(alice));
  await alice.keyboard.press("Escape");
} finally {
  if (restoreNotes) {
    await call("alice", "PUT", `/api/trust-accounts/${I.id}`, { notes: "obs" });
    note(`restored notes: ${(await ok("alice", "GET", `/api/trust-accounts/${I.id}`)).notes}`);
  }
  await browser.close();
}

note(`browser 5xx / page errors: ${consoleLog.length ? consoleLog.join(" ; ") : "none"}`);
check("UI", "no 5xx response and no page error in the browser", consoleLog.length === 0, consoleLog.length);
const failed = results.filter((r) => !r).length;
note(`\n${results.length - failed} PASS, ${failed} FAIL`);
process.exit(failed ? 1 : 0);
