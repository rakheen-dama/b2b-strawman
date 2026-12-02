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
openLog("../race-demo/05-race.txt");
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

// ── 683 (read): December, the current month — nothing reconciled, no stored list ──
await item("683-2", "Trust creditors, all accounts for December (current month): not locked, not stored", async () => {
  await alice.goto(`${BASE}/trust-accounting/reconciliation/all-accounts?periodEnd=2026-12-31`);
  await alice.getByTestId("firm-creditor-list-page").waitFor({ timeout: 45000 }); await alice.waitForLoadState("networkidle");
  const stored = await alice.getByTestId("firm-list-stored").count();
  const strip = (await alice.getByTestId("firm-creditor-status-strip").innerText()).replace(/\s+/g, " ");
  await alice.screenshot({ path: path.join(OUT, "00-all-accounts-december-not-locked.png"), fullPage: true });
  must(stored === 0, "December shows a stored list");
  return `firm-list-stored count 0; strip "${strip}"`;
});

// ── R0 (680A): a payment on B approved by Bob from the trust dashboard's Awaiting approval panel ──
await item("R0", "Payment on B approved from the dashboard panel (680A: page and panel)", async () => {
  const p = await recordPayment(alice, st.bId, B, "100", "PAY-B-PANEL");
  must(p.status === "AWAITING_APPROVAL", `status ${p.status}`);
  await bob.goto(`${BASE}/trust-accounting?account=${st.bId}`);
  const panel = bob.getByTestId("pending-approvals-panel"); await panel.waitFor({ timeout: 45000 });
  const sub = (await panel.innerText()).split("\n").slice(0, 3).join(" | ");
  const acts = panel.getByTestId(`approval-actions-${p.id}`);
  await shot(bob, "R0a-bob-dashboard-panel-pending");
  await acts.getByRole("button", { name: "Approve", exact: true }).click();
  await toast(bob).filter({ hasText: "Transaction approved" }).waitFor({ timeout: 20000 });
  await shot(bob, "R0b-bob-panel-approved-toast");
  const after = sql(`select status from ${S}.trust_transactions where id='${p.id}'`);
  must(after === "APPROVED", `after ${after}`);
  return `dialog "${p.line}"; panel "${sub}"; toast "Transaction approved"; psql status ${after}`;
});

// ── R1 (678A): make-primary conflict from a stale tab (two browser contexts) ──
await item("R1", "Make primary from a stale tab: 'The primary account has changed'", async () => {
  await createGeneral(alice, C); await createGeneral(alice, D);
  const cId = await idOf(C.name), dId = await idOf(D.name); st.cId = cId; st.dId = dId; state.put(st);
  const before = primaries();
  await settings(alice); // Alice's tab: B is primary
  const sb = await settings(bob);
  await sb.getByTestId(`make-primary-${cId}`).click();
  await bob.getByTestId("make-primary-dialog").waitFor();
  const bobTitle = (await bob.getByTestId("make-primary-dialog").innerText()).split("\n")[0];
  await bob.getByTestId("make-primary-confirm").click();
  await bob.getByTestId("make-primary-dialog").waitFor({ state: "hidden", timeout: 20000 });
  const mid = primaries();
  // Alice, stale (her page still shows B as primary), makes D primary
  await alice.getByTestId(`make-primary-${dId}`).click();
  const dlg = alice.getByTestId("make-primary-dialog"); await dlg.waitFor();
  const desc = (await dlg.innerText()).replace(/\s+/g, " ");
  await alice.getByTestId("make-primary-confirm").click();
  const err = alice.getByTestId("make-primary-error"); await err.waitFor({ timeout: 20000 });
  const errText = (await err.innerText()).replace(/\s+/g, " ");
  await shot(alice, "R1a-alice-stale-make-primary-refused");
  await shot(bob, "R1b-bob-made-C-primary");
  const after = primaries();
  must(/The primary account has changed/.test(errText) && /Someone else changed the primary trust account\. Reload to see the current primary\./.test(errText), `error "${errText}"`);
  must(after === `1:${C.name}`, `primaries after ${after}`);
  await alice.keyboard.press("Escape");
  const sa = await settings(alice);
  const cRow = (await sa.getByTestId(`trust-account-row-${cId}`).innerText()).replace(/\s+/g, " ");
  return `before ${before}; Bob "${bobTitle}" → ${mid}; Alice stale dialog "${desc.slice(0, 220)}" → error "${errText}"; after ${after}; Alice reloaded: C row "${cRow}"`;
});

// ── R2 (678A / 680A): close refused while a payment is pending, then allowed; closing the primary promotes ──
await item("R2a", "Close D refused while its payment awaits approval", async () => {
  const p = await recordPayment(alice, st.dId, D.label, "50", "PAY-D-PENDING");
  st.dPay = p.id; state.put(st);
  const sa = await settings(alice);
  await sa.getByTestId(`close-trust-account-${st.dId}`).click();
  const dlg = alice.getByTestId("close-trust-account-dialog"); await dlg.waitFor();
  await dlg.getByTestId("close-blockers").waitFor({ timeout: 20000 });
  const text = (await dlg.innerText()).replace(/\s+/g, " ");
  const confirm = await dlg.getByTestId("close-trust-account-confirm").count();
  await shot(alice, "R2a-close-D-refused-pending");
  must(text.includes("This account can't be closed yet") && text.includes("1 transaction on this account is awaiting approval. Approve or reject it first.") && confirm === 0, text);
  await alice.keyboard.press("Escape");
  return `payment ${p.status} (dialog "${p.line}"); close dialog "${text.slice(0, 300)}"; Close account button count 0`;
});
await item("R2b", "Bob rejects it from Awaiting approval; D then closes (no toast: not primary)", async () => {
  await bob.goto(`${BASE}/trust-accounting/approvals`);
  const row = bob.getByTestId(`pending-approval-row-${st.dPay}`); await row.waitFor({ timeout: 45000 });
  const rowText = (await row.innerText()).replace(/\s+/g, " ");
  await row.getByRole("button", { name: "Reject", exact: true }).click();
  const rd = bob.getByRole("dialog", { name: "Reject Transaction" }); await rd.waitFor();
  await rd.getByTestId("rejection-reason-input").fill("684.5 demo: raised on an account being closed");
  await rd.getByTestId("confirm-reject-button").click();
  await rd.waitFor({ state: "hidden", timeout: 20000 });
  const sa = await settings(alice);
  await sa.getByTestId(`close-trust-account-${st.dId}`).click();
  const dlg = alice.getByTestId("close-trust-account-dialog");
  await dlg.getByTestId("close-trust-account-confirm").waitFor({ timeout: 20000 });
  const title = (await dlg.innerText()).split("\n")[0];
  await shot(alice, "R2b-close-D-ready");
  await dlg.getByTestId("close-trust-account-confirm").click();
  await dlg.waitFor({ state: "hidden", timeout: 20000 });
  const d = sql(`select status||' '||coalesce(closed_date::text,'') from ${S}.trust_accounts where id='${st.dId}'`);
  must(d.startsWith("CLOSED"), d);
  return `approvals row "${rowText}"; rejected; close dialog "${title}"; psql D ${d}`;
});
await item("R2c", "Close C (the primary; B the only other open banking account): B promoted, toast", async () => {
  const sa = await settings(alice);
  await sa.getByTestId(`close-trust-account-${st.cId}`).click();
  const dlg = alice.getByTestId("close-trust-account-dialog");
  await dlg.getByTestId("close-trust-account-confirm").waitFor({ timeout: 20000 });
  const text = (await dlg.innerText()).replace(/\s+/g, " ");
  await shot(alice, "R2c-close-C-primary-ready");
  await dlg.getByTestId("close-trust-account-confirm").click();
  const t = toast(alice).filter({ hasText: "is now the primary account." }); await t.waitFor({ timeout: 20000 });
  const tt = await txt(t);
  await shot(alice, "R2d-close-C-promotion-toast");
  const after = primaries();
  must(tt === `${B} is now the primary account.` && after === "1:Second Banking Trust Account", `${tt} / ${after}`);
  return `close dialog "${text.slice(0, 300)}"; toast "${tt}"; primaries ${after}`;
});

// ── R3 (680A): approval of a payment on an account closed in between — race-only (API loop) ──
await item("R3", "Raise-vs-close race, then the approval is refused on the closed account", async () => {
  const q = { quiet: true };
  let hit = null, tries = 0;
  for (let i = 0; i < 25 && !hit; i++) {
    tries = i + 1;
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
  // Bob in the browser: the row on Awaiting approval names the closed account; Approve is disabled
  await bob.goto(`${BASE}/trust-accounting/approvals`);
  const row = bob.getByTestId(`pending-approval-row-${hit.t.id}`); await row.waitFor({ timeout: 45000 });
  const rowText = (await row.innerText()).replace(/\s+/g, " ");
  const approve = row.getByRole("button", { name: "Approve", exact: true });
  const disabled = await approve.isDisabled(); const why = await approve.getAttribute("title") ?? (await row.innerText());
  await shot(bob, "R3a-approvals-row-on-closed-account");
  // The server refuses the approval too (a stale page or a client that ignores the disabled button)
  const ap = await call("bob", "POST", `/api/trust-transactions/${hit.t.id}/approve`, undefined, q);
  note(`  API approve -> ${ap.status} ${JSON.stringify({ title: ap.data?.title, detail: ap.data?.detail })}`);
  // Bob rejects it in the browser
  await row.getByRole("button", { name: "Reject", exact: true }).click();
  const rd = bob.getByRole("dialog", { name: "Reject Transaction" }); await rd.waitFor();
  await rd.getByTestId("rejection-reason-input").fill("684.5 race: account closed in between");
  await rd.getByTestId("confirm-reject-button").click();
  await rd.waitFor({ state: "hidden", timeout: 20000 });
  const fin = sql(`select status from ${S}.trust_transactions where id='${hit.t.id}'`);
  await shot(bob, "R3b-after-reject");
  must(disabled && ap.status >= 400 && fin === "REJECTED", `disabled ${disabled}, approve ${ap.status}, final ${fin}`);
  return `hit on try ${tries}; row "${rowText}"; Approve disabled (${why.slice(0, 80)}); API approve ${ap.status} "${ap.data?.detail}"; rejected → ${fin}`;
});

note("\n== psql after the demo (read-only)");
psql(`select account_name, account_type, status, is_primary, opened_date, closed_date from ${S}.trust_accounts order by created_at`);
psql(`select a.account_name, t.reference, t.transaction_type, t.amount, t.status, t.transaction_date from ${S}.trust_transactions t join ${S}.trust_accounts a on a.id=t.trust_account_id where t.transaction_date > '2026-11-30' order by t.created_at`);
psql(`select period_end, creditor_total, bank_total, investment_account_total, difference from ${S}.trust_firm_monthly_lists`);
note(`\nconsole/http problems (${consoleLog.length}):\n  ${consoleLog.slice(0, 40).join("\n  ")}`);
note(`checks: ${JSON.stringify(results.map((r) => `${r.id}:${r.pass ? "PASS" : "FAIL"}`))}`);
process.exit(0);
