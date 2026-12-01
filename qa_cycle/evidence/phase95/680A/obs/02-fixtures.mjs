// Fixtures through the public API only.
import { call, ok, sql, psql, S, note, openLog, eq, acct, state, results } from "./lib.mjs";
openLog("02-fixtures.log"); const st = state.get(); const { A } = st; const q = { quiet: true };
async function client(name, matters) {
  const c = await ok("alice", "POST", "/api/clients", { name, email: `${name.split(" ")[0].toLowerCase()}@obs.example.com`, phone: "+27110000000", addressLine1: "1 Long Street", city: "Cape Town", postalCode: "8001", country: "ZA", notes: "obs" }, q);
  await ok("alice", "POST", `/api/clients/${c.id}/transition`, { targetStatus: "ONBOARDING", notes: "obs" }, q);
  for (const cl of await ok("alice", "GET", `/api/clients/${c.id}/checklists`, undefined, q)) for (const i of cl.items ?? []) { if (["COMPLETED", "SKIPPED"].includes(i.status)) continue; const r = await call("alice", "PUT", `/api/checklist-items/${i.id}/complete`, { notes: "obs" }, q); if (r.status >= 300) await call("alice", "PUT", `/api/checklist-items/${i.id}/skip`, { reason: "obs" }, q); }
  if ((await ok("alice", "GET", `/api/clients/${c.id}`, undefined, q)).lifecycleStatus !== "ACTIVE") await ok("alice", "POST", `/api/clients/${c.id}/transition`, { targetStatus: "ACTIVE", notes: "obs" }, q);
  const out = { id: c.id, name }; for (const [k, n] of Object.entries(matters)) out[k] = (await ok("alice", "POST", "/api/matters", { name: n, description: "obs", clientId: c.id }, q)).id; return out;
}
const acme = { id: sql(`select id from ${S}.customers where name='Acme Corp'`), m: sql(`select id from ${S}.projects where name='Website Redesign'`), name: "Acme Corp" };
const beta = await client("Beta Holdings", { m: "Beta Matter", closing: "Closing Matter" });
const open = (o) => ok("alice", "POST", "/api/trust-accounts", acct({ openedDate: "2026-07-01", ...o }), q);
const B = await open({ accountName: "Obs B Trust", accountNumber: "4443332222" });
const D = await open({ accountName: "Obs D Dual Threshold", accountNumber: "7776665555", requireDualApproval: true, paymentApprovalThreshold: 1000 });
const D2 = await open({ accountName: "Obs D2 Dual Always", accountNumber: "7776664444", requireDualApproval: true });
const C = await open({ accountName: "Obs C Closed", accountNumber: "5550007777" });
const L = await open({ accountName: "Obs L " + "W".repeat(70) + " Attorneys Trust Account", accountNumber: "5550008888" });
const I3 = await open({ accountName: "Obs I3 Invest", accountNumber: "5550003333", accountType: "INVESTMENT", investmentBasis: "FIRM_DISCRETION" });
const I4 = await open({ accountName: "Obs I4 Invest", accountNumber: "5550004444", accountType: "INVESTMENT", investmentBasis: "CLIENT_INSTRUCTION" });
eq("f1", "C closed", (await call("alice", "POST", `/api/trust-accounts/${C.id}/close`, undefined, q)).data?.status, "CLOSED");
const dep = (a, c, amount, ref, m = c.m) => ok("alice", "POST", `/api/trust-accounts/${a.id}/transactions/deposit`, { clientId: c.id, matterId: m, amount, reference: ref, description: "obs", transactionDate: "2026-11-02" }, q);
await dep(A, acme, 50000, "DEP-A1"); await dep(A, beta, 5000, "DEP-A2", beta.closing); await dep(B, acme, 40000, "DEP-B1"); await dep(B, beta, 20000, "DEP-B2"); await dep(B, beta, 6000, "DEP-B3", beta.closing); await dep(D, beta, 20000, "DEP-D1"); await dep(D2, beta, 5000, "DEP-D2"); await dep(L, beta, 5000, "DEP-L1");
for (const [a, n] of [[A, 2], [B, 4]]) { let bal = 0; const rows = ["2026-11-01,Opening Balance,,0.00,0.00"]; for (let i = 1; i <= n; i++) { bal += 300 + i; rows.push(`2026-11-03,CASH DEPOSIT BRANCH 00${i},,${300 + i}.00,${bal}.00`); }
  const f = new FormData(); f.append("file", new Blob([["Standard Bank Trust Account", "Date,Description,Reference,Amount,Balance", ...rows].join("\n") + "\n"], { type: "text/csv" }), "u.csv"); const s = await ok("alice", "POST", `/api/trust-accounts/${a.id}/bank-statements`, undefined, { form: f, quiet: true }); const sd = await ok("alice", "GET", `/api/bank-statements/${s.id}`, undefined, q);
  for (const l of sd.lines.filter((x) => Number(x.amount) > 300)) await ok("alice", "POST", `/api/bank-statement-lines/${l.id}/record`, { classification: "UNIDENTIFIED_DEPOSIT", notes: "obs" }, q); }
Object.assign(st, { acme, beta, B, C, D, D2, L, I3, I4 }); state.put(st);
const r = await fetch("http://localhost:8081/internal/orgs/provision", { method: "POST", headers: { "Content-Type": "application/json", "X-API-KEY": "e2e-test-api-key" }, body: JSON.stringify({ clerkOrgId: "obs-foreign-680a", orgName: "Obs Foreign 680A", verticalProfile: "legal-za" }) }); note("  foreign provision " + r.status);
psql(`select a.account_name, a.account_number, a.status, a.require_dual_approval, a.payment_approval_threshold, count(t.*), sum(cashbook_effect) filter (where posted_at is not null) from ${S}.trust_accounts a left join ${S}.trust_transactions t on t.trust_account_id=a.id group by a.id order by 1`);
psql(`select count(*) from ${S}.unidentified_deposits`);
note(`TOTAL ${results.filter((x) => x.pass).length}/${results.length}`);
