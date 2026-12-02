// Fixtures through public APIs only, on stack M (main). Stage 1: one account in the firm; documents captured before a second account exists.
import { call, ok, sql, psql, S, note, openLog, acct, state } from "./lib.mjs"; import * as K from "./common.mjs"; import * as D from "./docs.mjs"; const { q } = K;
openLog("01-fixtures.txt");
const A = (await ok("alice", "GET", "/api/trust-accounts", undefined, q))[0]; note(JSON.stringify({ ...A, accountNumber: "…" }));
const tx = (a, kind, c, amount, reference, date, extra = {}) => ok(kind === "deposit" ? "alice" : "bob", "POST", `/api/trust-accounts/${a.id}/transactions/${kind}`, { clientId: c.id, matterId: c.m, amount, reference, description: "obs " + reference, transactionDate: date, ...extra }, q);
const pay = async (...a) => { const t = await tx(a[0], "payment", ...a.slice(1)); await ok("alice", "POST", `/api/trust-transactions/${t.id}/approve`, undefined, q); return t; };
const rev = (t, date, by = "alice") => ok(by, "POST", `/api/trust-transactions/${t.id}/reverse`, { reason: "INTERNAL-REASON must not print", reversalDate: date }, q);
const place = async (a, inv, c, principal, date, institution = "Investec") => { const p = await ok("alice", "POST", `/api/trust-accounts/${a.id}/investments`, { investmentAccountId: inv.id, institution, accountNumber: "INV-99887766", principal, interestRate: 0.07, depositDate: date, notes: "obs", investmentBasis: "CLIENT_INSTRUCTION", clientId: c.id, matterId: c.m }, q); const t = sql(`select id from ${S}.trust_transactions where status='AWAITING_APPROVAL' and customer_id='${c.id}' order by created_at desc limit 1`); await ok("bob", "POST", `/api/trust-transactions/${t}/approve`, undefined, q); return p; };
const interest = (p, gross, date) => ok("alice", "POST", `/api/trust-investments/${p.id}/interest`, { entryDate: date, grossAmount: gross, presentation: "NET" }, q);
const stage = process.argv[2];
if (stage === "1") {
  const I4 = await ok("alice", "POST", "/api/trust-accounts", acct({ openedDate: "2026-01-01", accountName: "Obs I4 Invest", accountNumber: "5550004444", accountType: "INVESTMENT", investmentBasis: "CLIENT_INSTRUCTION" }), q);
  const solo = await K.client("Solo Client", { m: "Solo Matter" }), plain = await K.client("Plain Client", { m: "Plain Matter" }), none = await K.client("Nothing Client", { m: "Nothing Matter" });
  await tx(A, "deposit", solo, 50000, "SO-DEP-1", "2026-08-05"); await rev(await pay(A, solo, 400, "SO-PAY-1", "2026-08-10"), "2026-08-20");
  await pay(A, solo, 1250.5, "SO-PAY-2", "2026-09-02"); const p = await place(A, I4, solo, 30000, "2026-09-05"); await interest(p, 100, "2026-09-10"); await interest(p, 200, "2026-10-10");
  const w = await call("alice", "POST", `/api/trust-investments/${p.id}/withdraw`, { withdrawalDate: "2026-10-20" }, q); note("withdraw " + w.status + JSON.stringify(w.data).slice(0, 200));
  const t = sql(`select id from ${S}.trust_transactions where status='AWAITING_APPROVAL' limit 1`); if (t) await ok("bob", "POST", `/api/trust-transactions/${t}/approve`, undefined, q);
  await tx(A, "deposit", plain, 1000, "PL-DEP", "2026-08-11");
  state.put({ A, I4, solo, plain, none });
}
if (stage === "2") {
  const st = state.get(); const { I4 } = st; const open = (accountName, accountNumber, o = {}) => ok("alice", "POST", "/api/trust-accounts", acct({ openedDate: "2026-01-01", accountName, accountNumber, ...o }), q);
  const B = await open("Obs B Trust", "4443332222"), E = await open("Old Emptied Trust", "6660003131", { openedDate: "2026-01-02" }), C = await open("Closed Since Trust", "6660007777", { openedDate: "2026-01-03" });
  const H = await open("Tom & Jerry <b>Bold</b> O'Brien \"Q\"", "7770001212", { openedDate: "2026-01-04" });
  const L = await open("The Very Long Named Attorneys Conveyancers Notaries and Administrators of Estates Trust Account Cape", "8880005656", { openedDate: "2026-01-05" });
  const W = await open("X".repeat(60) + " Y", "8880006767", { openedDate: "2026-01-06" }); const s86 = await open("Obs S Section 86", "8880009999", { accountType: "SECTION_86", openedDate: "2026-01-07" });
  const c = async (n) => K.client(n, { m: n.replace("Client", "Matter") });
  const dl = await c("Dlamini Client"); await tx(A, "deposit", dl, 142000, "DL-A1", "2026-11-02"); await tx(B, "deposit", dl, 8000, "DL-B1", "2026-11-05"); await place(A, I4, dl, 100000, "2026-11-10", "Nedbank");
  await pay(B, dl, 500, "DL-B2", "2026-11-11"); await rev(await pay(B, dl, 300, "DL-B3", "2026-11-12"), "2026-11-13"); await tx(B, "payment", dl, 999, "DL-PEND", "2026-11-20");
  const oneB = await c("OneB Client"); await tx(B, "deposit", oneB, 3300, "OB-B1", "2026-11-03"); await pay(B, oneB, 120.25, "OB-B2", "2026-11-04");
  const old = await c("Old Client"); await tx(E, "deposit", old, 5000, "OLD-E1", "2026-03-05"); await pay(E, old, 5000, "OLD-E2", "2026-03-20"); await tx(C, "deposit", old, 700, "OLD-C1", "2026-04-05"); await pay(C, old, 700, "OLD-C2", "2026-04-20"); await tx(A, "deposit", old, 10000, "OLD-A1", "2026-10-05"); note("close C " + (await call("alice", "POST", `/api/trust-accounts/${C.id}/close`, undefined, q)).status);
  const esc = await c("Escape Client"); await tx(A, "deposit", esc, 11, "ESC-A", "2026-11-03"); await tx(H, "deposit", esc, 22.5, "ESC-H", "2026-11-04", { description: "desc <i>it</i> & 'x'" });
  const big = await c("Large Client"); await tx(L, "deposit", big, 12345678.9, "BIG-L1", "2026-11-03", { description: "Deposit on instruction of the purchaser in terms of clause 3.2 of the deed of sale, Erf 1234 Constantia" }); await tx(A, "deposit", big, 9999999.99, "BIG-A1", "2026-11-03"); await tx(W, "deposit", big, 123456789.01, "BIG-W1-REFERENCE-LONG-0001", "2026-11-04"); await pay(L, big, 1000000, "BIG-L2", "2026-11-06"); await place(L, I4, big, 10000000, "2026-11-07", "Absa");
  const two = await c("TwoInvest Client"); await tx(A, "deposit", two, 20000, "TW-A1", "2026-08-03"); await tx(B, "deposit", two, 30000, "TW-B1", "2026-08-03"); const pA = await place(A, I4, two, 5000, "2026-08-10"), pB = await place(B, I4, two, 7000, "2026-08-10", "Absa"); await interest(pB, 70, "2026-08-31"); await interest(pA, 50, "2026-09-30"); await interest(pB, 71.33, "2026-09-30"); await pay(A, two, 100, "TW-A2", "2026-09-15"); await pay(B, two, 200, "TW-B2", "2026-09-14"); await tx(A, "deposit", two, 300, "TW-A3", "2026-09-16");
  const gone = await c("Gone Client"); await tx(A, "deposit", gone, 60, "GO-A1", "2026-02-03"); await pay(A, gone, 60, "GO-A2", "2026-02-04"); await tx(B, "deposit", gone, 70, "GO-B1", "2026-05-03"); await pay(B, gone, 70, "GO-B2", "2026-05-04");
  const rv = await c("Reversed Client"); await rev(await tx(B, "deposit", rv, 55, "RV-B1", "2026-11-03"), "2026-11-05");
  const rv2 = await c("ReversedTwo Client"); await tx(A, "deposit", rv2, 900, "R2-A1", "2026-11-03"); await rev(await tx(B, "deposit", rv2, 55, "R2-B1", "2026-11-03"), "2026-11-05");
  const fut = await c("Future Client"); await tx(A, "deposit", fut, 100, "FU-A", "2026-11-03"); const f = await call("alice", "POST", `/api/trust-accounts/${B.id}/transactions/deposit`, { clientId: fut.id, matterId: fut.m, amount: 900, reference: "FU-B", description: "x", transactionDate: "2027-03-15" }, q); note("future " + f.status + " " + JSON.stringify(f.data).slice(0, 160));
  const closing = await c("Closing Client"); await tx(A, "deposit", closing, 1250.75, "CL-A1", "2026-11-03"); await tx(B, "deposit", closing, 2000.5, "CL-B1", "2026-11-04"); await pay(A, closing, 1250.75, "CL-A2", "2026-11-20"); await pay(B, closing, 2000.5, "CL-B2", "2026-11-21");
  const onlyS = await c("SecEightySix Client"); await tx(s86, "deposit", onlyS, 400, "S8-S1", "2026-11-03"); await tx(A, "deposit", onlyS, 500, "S8-A1", "2026-11-03");
  state.put({ ...st, B, E, C, H, L, W, s86, dl, oneB, old, esc, big, two, gone, rv, rv2, fut, closing, onlyS });
}
psql(`select c.name, a.account_name, t.ledger, t.status, t.transaction_type, t.transaction_date, t.ledger_effect, t.reference from ${S}.trust_transactions t join ${S}.customers c on c.id=t.customer_id join ${S}.trust_accounts a on a.id=t.trust_account_id where t.ledger like 'CLIENT%' order by 1,2,6,t.created_at`);
