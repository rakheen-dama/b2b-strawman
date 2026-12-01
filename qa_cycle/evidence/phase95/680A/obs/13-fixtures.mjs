// F-1 after-evidence, fixtures (fresh stack, public API only): ordinary names, amounts up to R 9 999 999,99, single, dual and disabled rows.
import { call, ok, sql, S, acct, state } from "./lib.mjs";
const q = { quiet: true };
const A = (await ok("alice", "GET", "/api/trust-accounts", undefined, q))[0];
async function client(name, m) {
  const c = await ok("alice", "POST", "/api/clients", { name, email: `${name.split(" ")[0].toLowerCase()}@obs.example.com`, phone: "+27110000000", addressLine1: "1 Long Street", city: "Cape Town", postalCode: "8001", country: "ZA", notes: "obs" }, q);
  await ok("alice", "POST", `/api/clients/${c.id}/transition`, { targetStatus: "ONBOARDING", notes: "obs" }, q);
  for (const cl of await ok("alice", "GET", `/api/clients/${c.id}/checklists`, undefined, q)) for (const i of cl.items ?? []) { if (["COMPLETED", "SKIPPED"].includes(i.status)) continue; const r = await call("alice", "PUT", `/api/checklist-items/${i.id}/complete`, { notes: "obs" }, q); if (r.status >= 300) await call("alice", "PUT", `/api/checklist-items/${i.id}/skip`, { reason: "obs" }, q); }
  if ((await ok("alice", "GET", `/api/clients/${c.id}`, undefined, q)).lifecycleStatus !== "ACTIVE") await ok("alice", "POST", `/api/clients/${c.id}/transition`, { targetStatus: "ACTIVE", notes: "obs" }, q);
  return { id: c.id, m: (await ok("alice", "POST", "/api/matters", { name: m, description: "obs", clientId: c.id }, q)).id };
}
const acme = { id: sql(`select id from ${S}.customers where name='Acme Corp'`), m: sql(`select id from ${S}.projects where name='Website Redesign'`) };
const dl = await client("Dlamini Holdings", "Sandton transfer"), nk = await client("Nkosi Properties", "Estate Mokoena");
const open = (o) => ok("alice", "POST", "/api/trust-accounts", acct({ openedDate: "2026-07-01", ...o }), q);
const B = await open({ accountName: "Obs B Trust", accountNumber: "4443332222" });
const D = await open({ accountName: "Obs D Dual Threshold", accountNumber: "7776665555", requireDualApproval: true, paymentApprovalThreshold: 1000 });
const L = await open({ accountName: "Obs L " + "W".repeat(70) + " Attorneys Trust Account", accountNumber: "5550008888" });
const f = new FormData(); f.append("file", new Blob([["Standard Bank Trust Account", "Date,Description,Reference,Amount,Balance", "2026-11-01,Opening Balance,,0.00,0.00", "2026-11-03,CASH DEPOSIT BRANCH,,301.00,301.00"].join("\n") + "\n"], { type: "text/csv" }), "u.csv");
const s = await ok("alice", "POST", `/api/trust-accounts/${B.id}/bank-statements`, undefined, { form: f, quiet: true });
for (const l of (await ok("alice", "GET", `/api/bank-statements/${s.id}`, undefined, q)).lines.filter((x) => Number(x.amount) > 300)) await ok("alice", "POST", `/api/bank-statement-lines/${l.id}/record`, { classification: "UNIDENTIFIED_DEPOSIT", notes: "obs" }, q);
const pay = (u, a, c, amount, reference, d) => ok(u, "POST", `/api/trust-accounts/${a.id}/transactions/payment`, { clientId: c.id, matterId: c.m, amount, reference, description: "obs", transactionDate: d }, q);
await pay("bob", A, acme, 9999999.99, "PAY-2026-0012", "2026-11-20");
await pay("bob", D, dl, 250000, "PAY-2026-0013", "2026-11-21");
const row = (ref) => sql(`select id from ${S}.trust_transactions where reference='${ref}'`);
await ok("alice", "POST", `/api/trust-transactions/${row("PAY-2026-0013")}/approve`, undefined, q); // first of two
await pay("alice", B, nk, 18500, "PAY-2026-0014", "2026-11-22");
const u = ((x) => x.content ?? x)(await ok("bob", "GET", `/api/trust-accounts/${B.id}/unidentified-deposits`, undefined, q)).find((x) => x.status === "HELD");
await ok("bob", "POST", `/api/unidentified-deposits/${u.id}/allocate`, { clientId: dl.id, matterId: dl.m, allocationDate: "2026-11-23", notes: "obs" }, q);
await pay("bob", D, nk, 400, "PAY-2026-0015", "2026-11-24");
await pay("bob", A, dl, 400, "PAY-2026-0016", "2026-11-25");
state.put({ A, B, D, L, acme, dl, nk });
console.log("pending", sql(`select count(*) from ${S}.trust_transactions where status='AWAITING_APPROVAL'`));
