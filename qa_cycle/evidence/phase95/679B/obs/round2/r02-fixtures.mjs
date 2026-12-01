// Fixtures through the public API only (the Organisations: e2e-test-org and a foreign one).
import { call, ok, sql, psql, S, note, openLog, check, eq, acct, state, results } from "../lib.mjs";
openLog("round2/r02-fixtures.log");
const st = state.get(); const { A, B } = st; const q = { quiet: true };
note("== clients Beta and Gamma with a matter each");
async function client(name) {
  const have = (await ok("alice", "GET", "/api/clients?size=200", undefined, q)); const h = (have.content ?? have).find((x) => x.name === name); if (h) return { id: h.id, m: (await ok("alice", "GET", "/api/matters", undefined, q)).find((x) => x.clientId === h.id).id, name };
  const c = await ok("alice", "POST", "/api/clients", { name, email: `${name.split(" ")[0].toLowerCase()}@obs.example.com`, phone: "+27110000000", addressLine1: "1 Long Street", city: "Cape Town", postalCode: "8001", country: "ZA", notes: "obs" }, q);
  await ok("alice", "POST", `/api/clients/${c.id}/transition`, { targetStatus: "ONBOARDING", notes: "obs" }, q);
  for (const cl of await ok("alice", "GET", `/api/clients/${c.id}/checklists`, undefined, q)) for (const i of cl.items ?? []) { if (["COMPLETED", "SKIPPED"].includes(i.status)) continue; const r = await call("alice", "PUT", `/api/checklist-items/${i.id}/complete`, { notes: "obs" }, q); if (r.status >= 300) await call("alice", "PUT", `/api/checklist-items/${i.id}/skip`, { reason: "obs" }, q); }
  if ((await ok("alice", "GET", `/api/clients/${c.id}`, undefined, q)).lifecycleStatus !== "ACTIVE") await ok("alice", "POST", `/api/clients/${c.id}/transition`, { targetStatus: "ACTIVE", notes: "obs" }, q);
  const m = await ok("alice", "POST", "/api/matters", { name: `${name.split(" ")[0]} Matter`, description: "obs", clientId: c.id }, q);
  return { id: c.id, m: m.id, name };
}
const beta = await client("Beta Holdings"), gamma = await client("Gamma Trading");
const acme = { id: st.acme, m: (await ok("alice", "GET", "/api/matters", undefined, q)).find((x) => x.name === "Website Redesign").id, name: "Acme Corp" };
const dep = async (a, c, amount, ref, date) => sql(`select 1 from ${S}.trust_transactions where reference='${ref}'`) ? null : ok("alice", "POST", `/api/trust-accounts/${a}/transactions/deposit`, { clientId: c.id, matterId: c.m, amount, reference: ref, description: "obs", transactionDate: date }, q);
const stmt = async (a, name, rows) => { const old = (await ok("alice", "GET", `/api/trust-accounts/${a}/bank-statements`, undefined, q)).find((x) => x.fileName === name); if (old) return ok("alice", "GET", `/api/bank-statements/${old.id}`, undefined, q); const f = new FormData(); f.append("file", new Blob([["Standard Bank Trust Account", "Date,Description,Reference,Amount,Balance", ...rows].join("\n") + "\n"], { type: "text/csv" }), name); const s = await ok("alice", "POST", `/api/trust-accounts/${a}/bank-statements`, undefined, { form: f, quiet: true }); await ok("alice", "POST", `/api/bank-statements/${s.id}/auto-match`, undefined, q); return ok("alice", "GET", `/api/bank-statements/${s.id}`, undefined, q); };
const recon = async (a, periodEnd, s) => { const r = await ok("alice", "POST", `/api/trust-accounts/${a}/reconciliations`, { periodEnd, bankStatementId: s.id }, q); await ok("alice", "POST", `/api/trust-reconciliations/${r.id}/calculate`, { expectedBankStatementId: s.id }, q); return call("alice", "POST", `/api/trust-reconciliations/${r.id}/complete`, { expectedBankStatementId: s.id }, q); };
const day = (m, n) => `2026-${String(m).padStart(2, "0")}-${String(n).padStart(2, "0")}`;
note("== accounts"); const existing = await ok("alice", "GET", "/api/trust-accounts?includeClosed=true", undefined, q); const open = async (b) => existing.find((x) => x.accountNumber === b.accountNumber) ?? (await ok("alice", "POST", "/api/trust-accounts", b, q));
const I3 = await open(acct({ accountName: "Obs I3 Invest", accountNumber: "5550003333", accountType: "INVESTMENT", investmentBasis: "FIRM_DISCRETION", openedDate: "2026-07-01" }));
const I4 = await open(acct({ accountName: "Obs I4 Invest", accountNumber: "5550004444", accountType: "INVESTMENT", investmentBasis: "CLIENT_INSTRUCTION", openedDate: "2026-07-01" }));
const C = await open(acct({ accountName: "Obs C Closed", accountNumber: "5550007777", openedDate: "2026-08-01" }));
const longName = "Obs L " + "W".repeat(70) + " Attorneys Trust Account";
const L = await open(acct({ accountName: longName, accountNumber: "5550008888", openedDate: "2026-07-01" }));
eq("f0", "long name stored, 100 characters or so", [L.accountName.length, L.accountNumberLast4], [longName.length, "8888"]);
note("== C: in and out in August, reconciled and locked, then closed at zero");
if (!sql(`select 1 from ${S}.trust_transactions where reference='OBS-C-IN'`)) { await dep(C.id, acme, 700, "OBS-C-IN", day(8, 10));
const pc = await ok("alice", "POST", `/api/trust-accounts/${C.id}/transactions/payment`, { clientId: acme.id, matterId: acme.m, amount: 700, reference: "OBS-C-OUT", description: "obs", transactionDate: day(8, 20) }, q);
await ok("bob", "POST", `/api/trust-transactions/${pc.id}/approve`, undefined, q); }
const stmts = await ok("alice", "GET", `/api/trust-accounts/${C.id}/bank-statements`, undefined, q); const sc = stmts[0] ?? await stmt(C.id, "c-aug.csv", [`${day(8, 1)},Opening Balance,,0.00,0.00`, `${day(8, 10)},OBS-C-IN,OBS-C-IN,700.00,700.00`, `${day(8, 20)},OBS-C-OUT,OBS-C-OUT,-700.00,0.00`]);
const rc = sc.status === "RECONCILED" ? { status: "kept", data: {} } : await recon(C.id, day(8, 31), sc); note("  C recon " + rc.status + " " + JSON.stringify(rc.data).slice(0, 300));
const cc = C.status === "CLOSED" ? { data: C } : await call("alice", "POST", `/api/trust-accounts/${C.id}/close`, undefined, q); eq("f1", "C closed", cc.data?.status, "CLOSED"); if (cc.status >= 300) note(JSON.stringify(cc.data));
note("== A: deposits, October reconciled and locked");
await dep(A.id, acme, 50000, "OBS-A1", day(10, 2)); await dep(A.id, gamma, 30000, "OBS-A2", day(10, 15));
const sa = await stmt(A.id, "a-oct.csv", [`${day(10, 1)},Opening Balance,,0.00,0.00`, `${day(10, 2)},OBS-A1,OBS-A1,50000.00,50000.00`, `${day(10, 15)},OBS-A2,OBS-A2,30000.00,80000.00`, `${day(10, 20)},CASH DEPOSIT BRANCH 0099,,33.00,80033.00`]);
const ua = sa.lines.find((l) => Number(l.amount) === 33); if (ua.matchStatus === "UNMATCHED") await ok("alice", "POST", `/api/bank-statement-lines/${ua.id}/record`, { classification: "UNIDENTIFIED_DEPOSIT", notes: "obs" }, q);
const ra = sql(`select 1 from ${S}.trust_monthly_lists where trust_account_id='${A.id}'`) ? { status: 200 } : await recon(A.id, day(10, 31), sa); eq("f2", "A October completed", ra.status, 200); if (ra.status >= 300) note(JSON.stringify(ra.data));
await dep(A.id, acme, 20000, "OBS-A3", day(11, 5));
note("== B: September: 24 deposits, 27 unidentified, 27 interest lines, one charge; reconciled and locked");
let bal = 0; const rows = [`${day(9, 1)},Opening Balance,,0.00,0.00`]; const line = (d, desc, ref, amt) => { bal = Math.round((bal + amt) * 100) / 100; rows.push(`${d},${desc},${ref},${amt.toFixed(2)},${bal.toFixed(2)}`); };
for (let i = 1; i <= 24; i++) { const ref = `OBS-B-S${String(i).padStart(2, "0")}`; await dep(B.id, acme, 1000 + i, ref, day(9, i)); line(day(9, i), ref, ref, 1000 + i); }
for (let i = 1; i <= 27; i++) line(day(9, 25), `CASH DEPOSIT BRANCH ${String(100 + i).padStart(4, "0")}`, "", 70 + i);
for (let i = 1; i <= 27; i++) line(day(9, 28), `CREDIT INTEREST ${i}`, "", 5 + i / 100);
line(day(9, 30), "MONTHLY SERVICE FEE", "", -40);
const sb = await stmt(B.id, "b-sep.csv", rows);
note("  matched " + sb.lines.filter((l) => /MATCHED/.test(l.matchStatus) && l.matchStatus !== "UNMATCHED").length + " of " + sb.lines.length);
for (const l of sb.lines) { if (l.matchStatus !== "UNMATCHED") continue; const amt = Number(l.amount); if (/CASH DEPOSIT/.test(l.description)) await ok("alice", "POST", `/api/bank-statement-lines/${l.id}/record`, { classification: "UNIDENTIFIED_DEPOSIT", notes: "obs" }, q); else if (/CREDIT INTEREST/.test(l.description)) await ok("alice", "POST", `/api/bank-statement-lines/${l.id}/record`, { classification: "FUND_INTEREST", notes: "obs" }, q); else if (amt === -40) await ok("alice", "POST", `/api/bank-statement-lines/${l.id}/record`, { classification: "BANK_CHARGE", notes: "obs", chargeRecoverable: true, chargeVatAmount: 0 }, q); }
const rb = await recon(B.id, day(9, 30), sb); eq("f3", "B September completed", rb.status, 200); if (rb.status >= 300) note(JSON.stringify(rb.data));
note("== B: October and November money, Beta too; a payment awaiting approval; memos on A and B");
await dep(B.id, acme, 25000, "OBS-B-O1", day(10, 5)); await dep(B.id, beta, 8000, "OBS-B-O2", day(10, 6)); await dep(B.id, acme, 15000, "OBS-B-N1", day(11, 20));
const pb = await call("alice", "POST", `/api/trust-accounts/${B.id}/transactions/payment`, { clientId: acme.id, matterId: acme.m, amount: 1234.56, reference: "OBS-B-PAY", description: "obs", transactionDate: day(11, 28) }, q); note("  payment " + pb.status + " " + pb.data.status);
for (const [a, amt] of [[A, 11.11], [B, 22.22]]) { const r = await call("alice", "PUT", `/api/trust-accounts/${a.id}/interest-memos/2026-07`, { grossInterest: amt, grossCharges: 0, chargesVat: 0, sourceNote: "obs memo" }, q); note("  memo " + r.status + (r.status >= 300 ? JSON.stringify(r.data) : "")); }
note("== foreign organisation");
const r = await fetch("http://localhost:8081/internal/orgs/provision", { method: "POST", headers: { "Content-Type": "application/json", "X-API-KEY": "e2e-test-api-key" }, body: JSON.stringify({ clerkOrgId: "obs-foreign-679b", orgName: "Obs Foreign 679B", verticalProfile: "legal-za" }) }); note("  provision " + r.status);
const schema = sql("select schema_name from public.org_schema_mapping where external_org_id='obs-foreign-679b'");
const fp = await call("alice", "POST", "/api/trust-accounts", acct({ accountName: "ForeignFirm Trust", accountNumber: "9998887776" }), { org: "obs-foreign-679b", quiet: true }); note("  foreign account " + fp.status);
const foreign = sql(`select id from ${schema}.trust_accounts`).split("\n")[0];
const lists = sql(`select l.id, l.trust_account_id from ${S}.trust_monthly_lists l`).split("\n").filter(Boolean).map((x) => x.split(" | "));
const lid = (a) => lists.find((x) => x[1] === a.id)?.[0];
Object.assign(st, { I3, I4, C, L, longName, acme, beta, gamma, schema, foreign, listA: lid(A), listB: lid(B), listC: lid(C), payB: pb.data?.id }); state.put(st);
note("  lists " + JSON.stringify(lists)); psql(`select a.account_name, count(t.*), sum(cashbook_effect) filter (where posted_at is not null) from ${S}.trust_accounts a left join ${S}.trust_transactions t on t.trust_account_id=a.id group by 1`);
note(`TOTAL ${results.filter((r) => r.pass).length}/${results.length}`);
