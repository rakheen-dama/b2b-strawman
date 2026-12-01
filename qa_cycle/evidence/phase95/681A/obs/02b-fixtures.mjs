// 02 stopped at a duplicate fixture e-mail (observer); continued here from what it made.
import { call, ok, sql, psql, S, note, openLog, eq, acct, state, results } from "./lib.mjs"; import { client, dep, q } from "./common.mjs";
openLog("02b-fixtures.log"); const st = state.get(); const { A, d } = st;
const all = await ok("alice", "GET", "/api/trust-accounts?status=ALL", undefined, q).catch(() => []); const byName = async (n) => { const id = sql(`select id from ${S}.trust_accounts where account_name='${n}'`); return { id, accountName: n }; };
const B = await byName("Obs B Trust"), s86 = await byName("Obs S Section 86"), C = await byName("Obs C Closed"); const cl = (n, m) => ({ id: sql(`select id from ${S}.customers where name='${n}'`), name: n, m: sql(`select id from ${S}.projects where name='${m}'`) });
const tie = cl("Tie Client", "Tie Matter"), tieB = cl("TieBS Client", "TieBS Matter"), oneB = cl("OneB Client", "OneB Matter"); const j1 = { ...cl("Joint One", "Joint Matter"), m2: sql(`select id from ${S}.projects where name='Joint One Other'`) };
const j2 = await client("Joint Two", {}); const ln = await call("alice", "POST", `/api/clients/${j2.id}/matters/${j1.m}`, undefined, q); note("   link " + ln.status);
await dep(A, j1, 3000, "J1-A"); await dep(B, j1, 8000, "J1-B"); await dep(A, { ...j2, m: j1.m }, 6000, "J2-A"); await dep(B, { ...j2, m: j1.m }, 1000, "J2-B"); await dep(A, j1, 20000, "J1-O", j1.m2);
const cls = await client("Closing Client", { m: "Closing Matter", arch: "Archived Matter", m3: "Override Matter" }); await dep(A, cls, 1250.75, "CL-A"); await dep(B, cls, 2000.5, "CL-B"); await dep(A, cls, 77, "CL-AR", cls.arch); await dep(B, cls, 88, "CL-OV", cls.m3);
const fut = await client("Future Client", { m: "Future Matter" }); await dep(A, fut, 100, "FU-A"); await dep(B, fut, 900, "FU-B", fut.m, "2027-03-15");
const acme = { id: sql(`select id from ${S}.customers where name='Acme Corp'`), m: sql(`select id from ${S}.projects where name='Website Redesign'`), name: "Acme Corp" }; await dep(A, acme, 5000, "AC-A"); await dep(B, acme, 4000, "AC-B");
const r = await fetch("http://localhost:8081/internal/orgs/provision", { method: "POST", headers: { "Content-Type": "application/json", "X-API-KEY": "e2e-test-api-key" }, body: JSON.stringify({ clerkOrgId: "obs-foreign-681a", orgName: "Obs Foreign 681A", verticalProfile: "legal-za" }) }); note("   foreign provision " + r.status);
state.put({ ...st, B, s86, C, tie, tieB, oneB, j1, j2, cls, fut, acme });
psql(`select a.account_name, right(a.account_number,4), a.account_type, a.status, sum(cashbook_effect) filter (where posted_at is not null) from ${S}.trust_accounts a left join ${S}.trust_transactions t on t.trust_account_id=a.id group by a.id order by 1`);
psql(`select c.name, a.account_name, t.ledger, sum(t.ledger_effect) from ${S}.trust_transactions t join ${S}.customers c on c.id=t.customer_id join ${S}.trust_accounts a on a.id=t.trust_account_id where posted_at is not null group by 1,2,3 order by 1,2,3`);
note(`TOTAL ${results.filter((x) => x.pass).length}/${results.length}`);
