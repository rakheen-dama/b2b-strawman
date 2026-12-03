// Fixtures through the public API only (run on stack M = main e3e01c542, legal-za v17).
// Two-account clients (with and without section 86(4) money) and one-account clients (with and without).
import { ok, sql, S, note, openLog, acct, state, client, check, done } from "./lib.mjs";
openLog("01-fixtures.txt");
const schema = S();
const A = (await ok("alice", "GET", "/api/trust-accounts"))[0];
note(`primary: ${A.accountName} (${A.id})`);
const B = await ok("alice", "POST", "/api/trust-accounts", acct({ accountName: "Obs B Trust", accountNumber: "4443332222" }));
const I4 = await ok("alice", "POST", "/api/trust-accounts", acct({ accountName: "Obs I4 Invest", accountNumber: "5550004444", accountType: "INVESTMENT", investmentBasis: "CLIENT_INSTRUCTION" }));
const tx = (a, kind, c, amount, reference, date) => ok(kind === "deposit" ? "alice" : "bob", "POST", `/api/trust-accounts/${a.id}/transactions/${kind}`, { clientId: c.id, matterId: c.m, amount, reference, description: "obs " + reference, transactionDate: date });
const pay = async (a, c, amount, reference, date) => { const t = await tx(a, "payment", c, amount, reference, date); await ok("alice", "POST", `/api/trust-transactions/${t.id}/approve`); };
async function place(a, c, principal, date) {
  const p = await ok("alice", "POST", `/api/trust-accounts/${a.id}/investments`, { investmentAccountId: I4.id, institution: "Nedbank", accountNumber: "INV-99887766", principal, interestRate: 0.07, depositDate: date, notes: "obs", investmentBasis: "CLIENT_INSTRUCTION", clientId: c.id, matterId: c.m });
  const t = sql(`select id from ${schema}.trust_transactions where status='AWAITING_APPROVAL' and customer_id='${c.id}' order by created_at desc limit 1`);
  await ok("bob", "POST", `/api/trust-transactions/${t}/approve`);
  return p;
}

// two accounts, invested money: A 142 000 (100 000 placed), B 8 000 - 500 -> general 49 500, total 149 500
const dl = await client("Dlamini Client", "Dlamini Matter");
await tx(A, "deposit", dl, 142000, "DL-A1", "2026-11-02");
await tx(B, "deposit", dl, 8000, "DL-B1", "2026-11-05");
await place(A, dl, 100000, "2026-11-10");
await pay(B, dl, 500, "DL-B2", "2026-11-11");
// two accounts, general money only: A 300, B 700 -> general 1 000, total 1 000
const tw = await client("Twofold Client", "Twofold Matter");
await tx(A, "deposit", tw, 300, "TW-A1", "2026-11-03");
await tx(B, "deposit", tw, 700, "TW-B1", "2026-11-04");
// one account, no invested money: A 1 000
const pl = await client("Plain Client", "Plain Matter");
await tx(A, "deposit", pl, 1000, "PL-A1", "2026-11-03");
// one account with invested money: A 20 000, 5 000 placed -> general 15 000
const si = await client("SoloInvest Client", "SoloInvest Matter");
await tx(A, "deposit", si, 20000, "SI-A1", "2026-11-03");
await place(A, si, 5000, "2026-11-06");

state.put({ A, B, I4, dl, tw, pl, si });
const rows = sql(`select c.name, a.account_name, t.ledger, t.transaction_type, t.ledger_effect from ${schema}.trust_transactions t join ${schema}.customers c on c.id=t.customer_id join ${schema}.trust_accounts a on a.id=t.trust_account_id where t.ledger like 'CLIENT%' and t.posted_at is not null and c.name in ('Dlamini Client','Twofold Client','Plain Client','SoloInvest Client') order by 1, 2, t.created_at`);
note(rows);
const fig = (name, ledger) => +sql(`select coalesce(sum(t.ledger_effect),0) from ${schema}.trust_transactions t join ${schema}.customers c on c.id=t.customer_id where c.name='${name}' and t.ledger='${ledger}' and t.posted_at is not null`);
for (const [name, g, i] of [["Dlamini Client", 49500, 100000], ["Twofold Client", 1000, 0], ["Plain Client", 1000, 0], ["SoloInvest Client", 15000, 5000]]) {
  check("F", `${name}: posted general / invested (psql)`, fig(name, "CLIENT") === g && fig(name, "CLIENT_INVESTMENT") === i, [fig(name, "CLIENT"), fig(name, "CLIENT_INVESTMENT")]);
}
done();
