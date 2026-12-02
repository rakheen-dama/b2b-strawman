// 684A (684.5) R3 re-run (06): 05's R3 hit the race but its API approval was made by Bob, the
// payment's recorder, so it was refused as self-approval and proved nothing about the closed account.
// Here Bob raises, Alice (an eligible approver) approves. Original header of 05 follows.
// 684A (684.5) race and refusal demo — runs LAST on the two-accounts run-of-record stack (after the
// spec and the read-only OBS 01–04): it adds accounts and entries dated today, never in November.
// Browser (library Playwright, one context per user) for every money, account, approval and close
// action, except R3's raise-vs-close race, which is the 680A public-API loop (a browser cannot fire
// two requests in the same millisecond). No SQL writes; read-only psql for figures.
// Outputs: ../race-demo/05-race.txt, ../race-demo/*.png. Usage: node 05-race.mjs
import fs from "node:fs";
import path from "node:path";
import { DIR, FE, call, ok, note, openLog, check, psql, sql, S, acct, state, results } from "./lib.mjs";
import { launch, login, txt, consoleLog } from "./browser.mjs";

const st = state.get();
const BASE = `${FE}/org/e2e-test-org`;
const OUT = path.join(DIR, "..", "race-demo");
fs.mkdirSync(OUT, { recursive: true });
openLog("../race-demo/06-race-r3.txt");
const TODAY = new Intl.DateTimeFormat("en-CA", { timeZone: "Africa/Johannesburg" }).format(new Date());
note(`# 684A 684.5 race and refusal demo (${new Date().toISOString()}); today ${TODAY}; tenant ${S}`);
const B = "Second Banking Trust Account · ••••9911";
const C = { name: "Race Demo C Account", number: "7300000031", label: "Race Demo C Account · ••••0031" };
const D = { name: "Race Demo D Account", number: "7300000042", label: "Race Demo D Account · ••••0042" };
const MATTER = "Mlambo — property transfer", CLIENT = "Mlambo Family Trust";

await launch();
const alice = await login("Alice (Owner)");
const bob = await login("Bob (Admin)");
const shot = (p, n) => p.screenshot({ path: path.join(OUT, `${n}.png`) });
const must = (c, m) => { if (!c) throw new Error(m); };
async function item(id, label, fn) {
  try { check(id, label, true, await fn()); }
  catch (e) { check(id, label, false, e.message.split("\n")[0].slice(0, 400)); await shot(alice, `FAIL-${id}-alice`).catch(() => {}); await shot(bob, `FAIL-${id}-bob`).catch(() => {}); }
}
const primaries = () => sql(`select count(*)||':'||coalesce(string_agg(account_name,','),'') from ${S}.trust_accounts where is_primary`);
const SETTINGS = `${BASE}/settings/fees?tab=trust-accounting`;
async function settings(p) { await p.goto(SETTINGS); await p.getByTestId("trust-accounts-section").waitFor({ timeout: 60000 }); await p.waitForLoadState("networkidle"); return p.getByTestId("trust-accounts-section"); }
const accounts = async () => ok("alice", "GET", "/api/trust-accounts?includeClosed=true", undefined, { quiet: true });
const idOf = async (name) => (await accounts()).find((a) => a.accountName === name)?.id;
const toast = (p) => p.locator("[data-sonner-toast]").first();

async function createGeneral(p, a) {
  await settings(p);
  await p.getByTestId("add-trust-account-button").click();
  const dlg = p.getByTestId("create-trust-account-dialog"); await dlg.waitFor();
  await dlg.getByLabel("Account Name", { exact: true }).fill(a.name);
  await dlg.getByLabel("Bank Name", { exact: true }).fill("Standard Bank");
  await dlg.getByLabel("Branch Code", { exact: true }).fill("051001");
  await dlg.getByLabel("Account Number", { exact: true }).fill(a.number);
  must(!(await dlg.getByRole("checkbox", { name: "Set as primary trust account" }).isChecked()), "primary box ticked");
  await dlg.getByRole("button", { name: "Create Account", exact: true }).click();
  await dlg.waitFor({ state: "hidden", timeout: 20000 });
}
async function recordPayment(p, acctId, label, amount, reference) {
  await p.goto(`${BASE}/trust-accounting/transactions?account=${acctId}`);
  await p.getByTestId("record-transaction-button").click({ timeout: 45000 });
  await p.getByRole("menuitem", { name: "Record Payment", exact: true }).click();
  const dlg = p.getByRole("dialog", { name: "Record Payment" }); await dlg.waitFor();
  const line = await txt(dlg.getByTestId("dialog-account-line"));
  must(line === `From: ${label}`, `dialog line "${line}"`);
  await dlg.getByTestId("trust-payment-customer-trigger").click();
  await p.getByRole("option", { name: new RegExp(`^${CLIENT}(\\s|$)`) }).click();
  const mt = dlg.getByTestId("trust-payment-matter-trigger");
  for (let i = 0; i < 30 && !(await mt.isEnabled()); i++) await p.waitForTimeout(500);
  await mt.click(); await p.getByRole("option", { name: new RegExp(MATTER) }).click();
  await dlg.getByLabel("Amount", { exact: true }).fill(amount);
  await dlg.getByLabel("Reference", { exact: true }).fill(reference);
  await dlg.getByLabel("Transaction Date").fill(TODAY);
  await dlg.getByRole("button", { name: "Record Payment", exact: true }).click();
  await dlg.waitFor({ state: "hidden", timeout: 20000 });
  const tx = sql(`select id||' '||status from ${S}.trust_transactions where reference='${reference}'`);
  return { line, id: tx.split(" ")[0], status: tx.split(" ")[1] };
}

// ── R3 (680A): approval of a payment on an account closed in between — race-only (API loop) ──
await item("R3-2", "Raise-vs-close race (Bob raises, Alice closes); Alice's approval refused on the closed account", async () => {
  const q = { quiet: true };
  let hit = null, tries = 0;
  for (let i = 100; i < 125 && !hit; i++) {
    tries = i - 99;
    const X = await ok("alice", "POST", "/api/trust-accounts", acct({ accountName: `Obs Race ${i}`, accountNumber: `88800${String(10000 + i)}`, openedDate: TODAY }), q);
    const [a, b] = await Promise.all([
      call("bob", "POST", `/api/trust-accounts/${X.id}/transactions/payment`, { clientId: st.clientId, matterId: st.matterId, amount: 5, reference: `RC-${i}`, description: "684.5 race", transactionDate: TODAY }, q),
      call("alice", "POST", `/api/trust-accounts/${X.id}/close`, undefined, q)]);
    note(`  try ${i}: payment ${a.status} ${a.data?.status ?? a.data?.detail ?? ""} | close ${b.status} ${b.data?.status ?? b.data?.detail ?? ""}`);
    if (a.status < 300 && b.status < 300) hit = { X, t: a.data };
    else if (a.status < 300) { await ok("alice", "POST", `/api/trust-transactions/${a.data.id}/reject`, { reason: "684.5 race cleanup" }, q); await call("alice", "POST", `/api/trust-accounts/${X.id}/close`, undefined, q); }
  }
  note(`  race: ${hit ? `HIT on try ${tries}` : `no hit in ${tries} tries`}`);
  if (!hit) throw new Error(`DEFERRED: the race was not hit in ${tries} tries`);
  st.race = { x: hit.X.id, t: hit.t.id, tries }; state.put(st);
  psql(`select a.account_name, a.status, a.closed_date, t.reference, t.status from ${S}.trust_transactions t join ${S}.trust_accounts a on a.id=t.trust_account_id where t.id='${hit.t.id}'`);
  // Alice in the browser (Bob raised it, so Alice is an eligible approver): the row names the closed
  // account; Approve is disabled
  await alice.goto(`${BASE}/trust-accounting/approvals`);
  const row = alice.getByTestId(`pending-approval-row-${hit.t.id}`); await row.waitFor({ timeout: 45000 });
  const rowText = (await row.innerText()).replace(/\s+/g, " ");
  const approve = row.getByRole("button", { name: "Approve", exact: true });
  const disabled = await approve.isDisabled(); const why = await approve.getAttribute("title") ?? (await row.innerText());
  await shot(alice, "R3-2a-alice-approvals-row-on-closed-account");
  // The server refuses the approval too (a stale page or a client that ignores the disabled button)
  const ap = await call("alice", "POST", `/api/trust-transactions/${hit.t.id}/approve`, undefined, q);
  note(`  API approve -> ${ap.status} ${JSON.stringify({ title: ap.data?.title, detail: ap.data?.detail })}`);
  // Alice rejects it in the browser
  await row.getByRole("button", { name: "Reject", exact: true }).click();
  const rd = alice.getByRole("dialog", { name: "Reject Transaction" }); await rd.waitFor();
  await rd.getByTestId("rejection-reason-input").fill("684.5 race: account closed in between");
  await rd.getByTestId("confirm-reject-button").click();
  await rd.waitFor({ state: "hidden", timeout: 20000 });
  const fin = sql(`select status from ${S}.trust_transactions where id='${hit.t.id}'`);
  await shot(alice, "R3-2b-after-reject");
  must(disabled && ap.status === 400 && ap.data?.detail === "Trust account is closed" && fin === "REJECTED", `disabled ${disabled}, approve ${ap.status}, final ${fin}`);
  return `hit on try ${tries}; row "${rowText}"; Approve disabled (${why.slice(0, 80)}); API approve ${ap.status} "${ap.data?.detail}"; rejected → ${fin}`;
});

note("\n== psql after R3-2 (read-only)");
psql(`select a.account_name, a.status, t.reference, t.status from ${S}.trust_transactions t join ${S}.trust_accounts a on a.id=t.trust_account_id where t.reference like 'RC-%' order by t.created_at`);
note(`\nconsole/http problems (${consoleLog.length}):\n  ${consoleLog.slice(0, 40).join("\n  ")}`);
note(`checks: ${JSON.stringify(results.map((r) => `${r.id}:${r.pass ? "PASS" : "FAIL"}`))}`);
process.exit(0);
