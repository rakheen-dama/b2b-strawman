// 684A OBS (684.4): figures on the two-accounts run-of-record stack, read-only. Public GET APIs as
// Alice + read-only psql (SET default_transaction_read_only = on). Every total is re-added here from
// the ledger rows and compared with the surface that prints it. No writes of any kind.
// Usage (after `pnpm test:e2e:two-accounts` on a fresh stack): node 01-figures.mjs 2026-11-30
import fs from "node:fs";
import { call, ok, note, openLog, psql, sql, S, check, eq, state } from "./lib.mjs";

const pe = process.argv[2] ?? "2026-11-30";
const st = state.get();
openLog("01-figures.txt");
note(`# 684A OBS 01 — figures, read-only (${new Date().toISOString()}); periodEnd ${pe}; tenant ${S}`);
note(`state ${JSON.stringify(st)}`);
const r2 = (x) => Math.round(Number(x) * 100) / 100;
const sum = (xs) => r2(xs.reduce((s, x) => s + Number(x ?? 0), 0));

// 1. Accounts (678A): A closed, B primary/default, I investment
const accts = await ok("alice", "GET", "/api/trust-accounts?includeClosed=true", undefined, { quiet: true });
for (const a of accts)
  note(`  account ${a.accountName} ••••${a.accountNumberLast4} ${a.accountType} ${a.status} primary=${a.isPrimary} default=${a.isDefault} opened=${a.openedDate} closed=${a.closedDate ?? ""}`);
const byId = Object.fromEntries(accts.map((a) => [a.id, a]));
eq("678A-1", "A closed, not primary", [byId[st.aId].status, byId[st.aId].isPrimary], ["CLOSED", false]);
eq("678A-2", "B active, primary and the default", [byId[st.bId].status, byId[st.bId].isPrimary, byId[st.bId].isDefault], ["ACTIVE", true, true]);
eq("678A-3", "I investment (s86(4)), active", [byId[st.iId].accountType, byId[st.iId].investmentBasis, byId[st.iId].status], ["INVESTMENT", "CLIENT_INSTRUCTION", "ACTIVE"]);

// 2. The firm-wide month (683A/683B) — API vs the per-account ledgers re-added by hand
const fw = (await call("alice", "GET", `/api/trust-creditors/all-accounts?periodEnd=${pe}`, undefined, { quiet: true })).data;
note(`\n== /api/trust-creditors/all-accounts?periodEnd=${pe}: fullyLocked=${fw.fullyLocked}`);
for (const a of fw.accounts) note(`  ${a.accountName} ••••${a.accountNumberLast4} ${a.status} source=${a.source} lockedOn=${a.lockedOn} creditorTotal=${a.creditorTotal} moneySide=${a.moneySide}`);
note(`  comparison ${JSON.stringify(fw.comparison)}`);
for (const r of fw.rows.content) note(`  row ${r.creditorName ?? r.name} | ${r.kind} | ${r.accountName ?? ""} | general ${r.generalBalance ?? r.general} | invested ${r.invested ?? r.investedBalance} | total ${r.total}`);
const rowsTotal = sum(fw.rows.content.map((r) => r.total));
note(`  by hand: Σ rows.total = ${rowsTotal}; Σ accounts.creditorTotal = ${sum(fw.accounts.map((a) => a.creditorTotal))}; Σ accounts.moneySide = ${sum(fw.accounts.map((a) => a.moneySide))}`);
eq("683-1", "firm month fully locked (A, B, I)", fw.fullyLocked, true);
eq("683-2", "Σ rows = trust creditors = 146 500,00", [rowsTotal, r2(fw.comparison.trustCreditors ?? fw.comparison.creditorTotal)], [146500, 146500]);

// Stored firm list (683B)
const lists = (await call("alice", "GET", `/api/trust-firm-monthly-lists`, undefined, { quiet: true })).data;
note(`\n== /api/trust-firm-monthly-lists -> ${JSON.stringify(lists).slice(0, 900)}`);

// 3. Per-account monthly lists (locked) — creditor totals
for (const [k, id] of [["A", st.aId], ["B", st.bId], ["I", st.iId]]) {
  const ml = (await call("alice", "GET", `/api/trust-accounts/${id}/monthly-lists`, undefined, { quiet: true })).data;
  const items = Array.isArray(ml) ? ml : ml?.content ?? [];
  note(`  monthly lists ${k}: ${items.map((m) => `${m.periodEnd} total=${m.creditorTotal ?? m.total} locked=${m.lockedAt ?? m.locked}`).join("; ")}`);
}

// 4. The client (681A): per-account balances now (after A was emptied today) — API and by hand
const cb = (await call("alice", "GET", `/api/clients/${st.clientId}/trust-balances`, undefined, { quiet: true })).data;
note(`\n== /api/clients/{client}/trust-balances -> ${JSON.stringify(cb)}`);

// 5. Read-only psql: the ledgers the totals come from
note("\n== psql (read-only)");
psql(`select a.account_name, a.account_type, a.status, a.is_primary, a.opened_date, a.closed_date from ${S}.trust_accounts a order by a.created_at`);
psql(`select a.account_name, t.reference, t.transaction_type, t.amount, t.status, t.transaction_date from ${S}.trust_transactions t join ${S}.trust_accounts a on a.id=t.trust_account_id order by t.transaction_date, t.created_at`);
const perAcct = psql(`select a.account_name, coalesce(sum(t.cashbook_effect) filter (where t.posted_at is not null and t.transaction_date <= '${pe}'),0) from ${S}.trust_accounts a left join ${S}.trust_transactions t on t.trust_account_id=a.id group by 1 order by 1`);
const perClient = psql(`select coalesce(c.name,'(no client)'), a.account_name, t.transaction_type, sum(t.cashbook_effect) from ${S}.trust_transactions t join ${S}.trust_accounts a on a.id=t.trust_account_id left join ${S}.customers c on c.id=t.customer_id where t.posted_at is not null and t.transaction_date <= '${pe}' group by 1,2,3 order by 1,2,3`);
psql(`select a.account_name, r.period_end, r.status, r.bank_balance, r.adjusted_bank_balance, r.cashbook_balance from ${S}.trust_reconciliations r join ${S}.trust_accounts a on a.id=r.trust_account_id order by 2,1`);
psql(`select a.account_name, l.period_end, l.creditor_total, l.locked_at from ${S}.trust_monthly_lists l join ${S}.trust_accounts a on a.id=l.trust_account_id order by 2,1`);
psql(`select period_end, creditor_total, bank_total, investment_account_total, difference, locked_at from ${S}.trust_firm_monthly_lists order by 1`);
psql(`select t.reference, i.principal, i.investment_basis, i.status, fa.account_name funding, ia.account_name invested_in from ${S}.trust_investments i left join ${S}.trust_transactions t on t.id=i.deposit_transaction_id left join ${S}.trust_accounts fa on fa.id=i.trust_account_id left join ${S}.trust_accounts ia on ia.id=i.investment_account_id`);

// 6. By hand, from the psql cashbook rows (as at periodEnd)
const cash = Object.fromEntries(perAcct.split("\n").map((l) => l.split(" | ")).map(([n, v]) => [n, r2(v)]));
note(`\n== by hand (as at ${pe})`);
note(`  cashbook A = ${cash["Mathebula & Partners Trust Account"]}; B = ${cash["Second Banking Trust Account"]}; I = ${cash["Section 86(4) investment — Mlambo"]}`);
note(`  banking = A + B = ${r2(cash["Mathebula & Partners Trust Account"] + cash["Second Banking Trust Account"])}; investment = I = ${cash["Section 86(4) investment — Mlambo"]}`);
eq("H-1", "cashbook A / B / I as at the month end", [cash["Mathebula & Partners Trust Account"], cash["Second Banking Trust Account"], cash["Section 86(4) investment — Mlambo"]], [100000, 26500, 20000]);
eq("H-2", "banking + investment = 146 500,00 = trust creditors (difference 0,00)", r2(cash["Mathebula & Partners Trust Account"] + cash["Second Banking Trust Account"] + cash["Section 86(4) investment — Mlambo"]), 146500);
note(`  per client/account/type rows:\n    ${perClient.split("\n").join("\n    ")}`);

fs.writeFileSync(new URL("./01-all-accounts.json", import.meta.url), JSON.stringify(fw, null, 1));
fs.writeFileSync(new URL("./01-client-trust-balances.json", import.meta.url), JSON.stringify(cb, null, 1));
note(`\nchecks: ${JSON.stringify((await import("./lib.mjs")).results.map((r) => `${r.id}:${r.pass ? "PASS" : "FAIL"}`))}`);
