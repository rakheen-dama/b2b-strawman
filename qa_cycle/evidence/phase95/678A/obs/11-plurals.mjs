// X3 plural forms and "and {k} more": 7 clients, 2 investments, 2 unidentified deposits on one account; browser dialog.
import { call, ok, note, openLog, eq, state, acct, results, S, sql } from "./lib.mjs";
import { launch, login, openTab, shot, fits, txt, consoleLog } from "./browser.mjs";
openLog("11-plurals.log");
const st = state.get(); const Q = { quiet: true };
const N = await ok("alice", "POST", "/api/trust-accounts", acct({ accountName: "Obs N Many", accountNumber: "5550001212" }), Q);
async function mk(name) {
  const c = await ok("alice", "POST", "/api/clients", { name, email: name.toLowerCase().replace(/[^a-z0-9]+/g, ".") + "@obs.test", phone: "+27-11-555-0199", addressLine1: "12 Rivonia Road", city: "Sandton", postalCode: "2196", country: "ZA" }, Q);
  await ok("alice", "POST", `/api/clients/${c.id}/transition`, { targetStatus: "ONBOARDING", notes: "obs" }, Q);
  for (const cl of await ok("alice", "GET", `/api/clients/${c.id}/checklists`, undefined, Q)) { const sk = new Set(); for (const i of cl.items ?? []) { if (i.requiresDocument || (i.dependsOnItemId && sk.has(i.dependsOnItemId))) { sk.add(i.id); await ok("alice", "PUT", `/api/checklist-items/${i.id}/skip`, { reason: "obs" }, Q); } else await ok("alice", "PUT", `/api/checklist-items/${i.id}/complete`, { notes: "obs" }, Q); } }
  if ((await ok("alice", "GET", `/api/clients/${c.id}`, undefined, Q)).lifecycleStatus !== "ACTIVE") await ok("alice", "POST", `/api/clients/${c.id}/transition`, { targetStatus: "ACTIVE", notes: "obs" }, Q);
  const m = await ok("alice", "POST", "/api/matters", { name: `${name} matter`, description: "obs", clientId: c.id }, Q);
  await ok("alice", "POST", `/api/trust-accounts/${N.id}/transactions/deposit`, { clientId: c.id, matterId: m.id, amount: 1000, reference: "OBS-" + name, description: "obs", transactionDate: "2026-09-10" }, Q);
  return { id: c.id, m: m.id };
}
const cs = []; for (let i = 1; i <= 7; i++) cs.push(await mk(`Client ${i}`));
for (const c of cs.slice(0, 2)) await ok("alice", "POST", `/api/trust-accounts/${N.id}/investments`, { investmentAccountId: st.I.id, clientId: c.id, matterId: c.m, institution: "Standard Bank", accountNumber: "5550004444", principal: 100, interestRate: 0.07, depositDate: "2026-10-05", investmentBasis: "CLIENT_INSTRUCTION", notes: "obs" }, Q);
const csv = ["Standard Bank Trust Account - Acc 5550001212", "Date,Description,Reference,Amount,Balance", "2026-09-01,Opening Balance,,0.00,0.00", "2026-09-15,CASH DEPOSIT A,,75.00,75.00", "2026-09-16,CASH DEPOSIT B,,25.50,100.50"].join("\n") + "\n";
const f = new FormData(); f.append("file", new Blob([csv], { type: "text/csv" }), "n.csv");
const stm = await ok("alice", "POST", `/api/trust-accounts/${N.id}/bank-statements`, undefined, { form: f, quiet: true });
for (const l of stm.lines) await ok("alice", "POST", `/api/bank-statement-lines/${l.id}/record`, { classification: "UNIDENTIFIED_DEPOSIT", notes: "obs" }, Q);
const b = await launch(); const p = await login("Alice (Owner)"); await openTab(p);
await p.getByRole("button", { name: "Close Obs N Many · ••••1212", exact: true }).click();
const d = p.getByTestId("close-trust-account-dialog"); await d.getByTestId("close-blockers").waitFor({ timeout: 20000 });
eq("14e", "plural texts and 'and {k} more'", (await d.locator('[data-testid^="close-blocker-"]').allTextContents()).map((s) => s.replace(/[  ]/g, " ")), [
  "7 clients still hold money on this account: Client 1, Client 2, Client 3, Client 4, Client 5 and 2 more. Each client ledger must be zero.",
  "2 investments placed from or held in this account haven't been withdrawn: Standard Bank · ••••4444, Standard Bank · ••••4444.",
  "2 transactions on this account are awaiting approval. Approve or reject them first.",
  "2 unidentified deposits totalling R100,50 are still open. Allocate them or pay them to the Fund first.",
  "The cashbook still shows R7 100,50. It must be zero before the account closes."]);
await fits(p, "20m", d); await shot(p, "23-close-blocked-plurals.png");
eq("20w", "console", consoleLog, []);
await b.close(); note(`TOTAL ${results.filter((x) => x.pass).length}/${results.length}`);
