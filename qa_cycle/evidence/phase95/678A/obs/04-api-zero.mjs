// B and E to zero by the product's own flows (approve / reject / allocate / withdraw / pay out / complete).
import { call, ok, sql, note, openLog, check, eq, problem, state, S, results } from "./lib.mjs";
openLog("04-api-zero.log");
const st = state.get(); const { A, B, C, E, I, P } = st;
const pend = (a) => sql(`select id||','||transaction_type||','||amount from ${S}.trust_transactions where trust_account_id='${a}' and status='AWAITING_APPROVAL'`).split("\n").filter(Boolean).map((x) => x.split(","));
const approveAll = async (a) => { for (const [id, t, amt] of pend(a)) await ok("bob", "POST", `/api/trust-transactions/${id}/approve`); };
await ok("bob", "POST", `/api/trust-transactions/${st.pay}/reject`, { reason: "obs" });
await approveAll(B.id);
const w = await call("alice", "POST", `/api/trust-investments/${st.inv}/withdraw`, { withdrawalDate: "2026-10-20" });
note("  withdraw " + w.status); await approveAll(B.id); await approveAll(I.id);
const dep = sql(`select id from ${S}.unidentified_deposits limit 1`);
await ok("alice", "POST", `/api/unidentified-deposits/${dep}/allocate`, { clientId: P.acme.id, matterId: P.acme.m, allocationDate: "2026-10-22", notes: "obs" }); await approveAll(B.id);
await ok("alice", "POST", `/api/trust-reconciliations/${st.rec}/calculate`, { expectedBankStatementId: st.stm });
await ok("alice", "POST", `/api/trust-reconciliations/${st.rec}/complete`, { expectedBankStatementId: st.stm });
const bal = (a) => sql(`select customer_id||','||sum(ledger_effect) from ${S}.trust_transactions where trust_account_id='${a}' and ledger='CLIENT' and posted_at is not null group by customer_id having sum(ledger_effect)<>0`).split("\n").filter(Boolean).map((x) => x.split(","));
await ok("bob", "POST", `/api/trust-transactions/${sql(`select id from ${S}.trust_transactions where reference='REV-OBS-E1'`)}/reject`, { reason: "obs" });
for (const a of [B.id, E.id]) for (const [cid, amt] of bal(a)) {
  const p = Object.values(P).find((x) => x.id === cid);
  await ok("alice", "POST", `/api/trust-accounts/${a}/transactions/payment`, { clientId: cid, matterId: p.m, amount: Number(amt), reference: `OBS-OUT-${cid.slice(0, 4)}-${a.slice(0, 4)}`, description: "obs", transactionDate: "2026-10-25" });
  await approveAll(a);
}
const cb = await call("alice", "GET", `/api/trust-accounts/${B.id}/close-check`);
eq("6a", "B can close; warning text verbatim", [cb.data.canClose, cb.data.blockers, cb.data.warnings], [true, [], ["The account's last reconciliation is for 30 September 2026. Reconcile the final month before you close it."]]);
eq("6b", "E can close; never reconciled -> no warning", await call("alice", "GET", `/api/trust-accounts/${E.id}/close-check`).then((r) => [r.data.canClose, r.data.blockers, r.data.warnings]), [true, [], []]);
note("== (7) successor needed");
const r7 = await call("alice", "POST", `/api/trust-accounts/${C.id}/close`);
problem("7a", "close the primary with 3 other banking accounts open", r7, 409, "Choose a new primary account first", "This is the primary account and 3 other banking accounts are open. Make one of them primary, then close this one.", "PRIMARY_NEEDS_SUCCESSOR");
eq("7b", "activeBankingAccounts property", r7.data.activeBankingAccounts, 3);
note(`TOTAL ${results.filter((r) => r.pass).length}/${results.length}`);
