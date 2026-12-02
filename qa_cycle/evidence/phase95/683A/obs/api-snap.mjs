// 683A OBS: the firm-wide API as each user + per-account cross-checks + read-only psql. Usage: node api-snap.mjs <label> [periodEnd]
import { call, note, openLog, psql, S } from "./lib.mjs";
const [label, pe = "2026-11-30"] = process.argv.slice(2);
openLog(`${label}-api.log`);
const ids = { A: "967c9e55-2634-42f2-9c2a-48757463f595", B: "acfeb259-76a0-4d53-8be7-bdbaca0625b0", C: "158420aa-21f1-455f-998c-5aad17b17f17", D: "b70b398d-b3f5-45b1-b34b-5030254bec67" };
const r = await call("alice", "GET", `/api/trust-creditors/all-accounts?periodEnd=${pe}`);
const d = r.data;
const sum = (xs) => Math.round(xs.reduce((s, x) => s + Number(x ?? 0), 0) * 100) / 100;
note(`\n== summary periodEnd=${d.periodEnd} fullyLocked=${d.fullyLocked}`);
for (const a of d.accounts) note(`  account ${a.accountName} ••••${a.accountNumberLast4} ${a.status} source=${a.source} lockedOn=${a.lockedOn} list=${a.monthlyListId} moneySide=${a.moneySide} bankKnown=${a.bankKnown} creditorTotal=${a.creditorTotal}`);
note(`  comparison ${JSON.stringify(d.comparison)}`);
note(`  rows total=${d.rows.page.totalElements} Σrows.total=${sum(d.rows.content.map((x) => x.total))} Σaccounts.creditorTotal=${sum(d.accounts.map((a) => a.creditorTotal))} Σaccounts.moneySide=${sum(d.accounts.map((a) => a.moneySide))}`);
note(`  afterLock=${JSON.stringify(d.afterLock)} interAccountNote=${d.interAccountNote}`);
note(`\n== firm-wide client-trust-balances report as at ${pe}`);
const fw = await call("alice", "POST", "/api/report-definitions/client-trust-balances/execute", { parameters: { asOfDate: pe }, page: 0, size: 200 }, { quiet: true });
note(`  -> ${fw.status} summary ${JSON.stringify({ creditorTotal: fw.data?.summary?.creditorTotal, bankTotal: fw.data?.summary?.bankTotal, investmentAccountTotal: fw.data?.summary?.investmentAccountTotal, difference: fw.data?.summary?.difference, fullyLocked: fw.data?.summary?.fullyLocked, accounts: (fw.data?.summary?.accounts ?? []).map((x) => x.accountName ?? x.trustAccountName ?? JSON.stringify(x).slice(0, 120)) })}`);
for (const [k, id] of Object.entries(ids)) {
  const pa = await call("alice", "POST", "/api/report-definitions/client-trust-balances/execute", { parameters: { trust_account_id: id, asOfDate: pe }, page: 0, size: 200 }, { quiet: true });
  note(`  per-account ${k}: -> ${pa.status} creditorTotal=${pa.data?.summary?.creditorTotal} bankTotal=${pa.data?.summary?.bankTotal} source=${pa.data?.summary?.source ?? ""} rows=${(pa.data?.rows ?? []).map((x) => `${x.clientName}:${x.balance}`).join(", ")}`);
}
const lists = await call("alice", "GET", `/api/trust-monthly-lists?periodEnd=${pe}`, undefined, { quiet: true });
note(`\n== stored monthly lists (GET /api/trust-monthly-lists?periodEnd) -> ${lists.status} ${JSON.stringify(lists.data).slice(0, 1500)}`);
note("\n== psql (read-only)");
psql(`select a.account_name, a.status, a.opened_date, a.closed_date, coalesce(sum(t.cashbook_effect) filter (where t.posted_at is not null and t.transaction_date <= '${pe}'),0) cashbook_to_pe from ${S}.trust_accounts a left join ${S}.trust_transactions t on t.trust_account_id=a.id group by 1,2,3,4 order by 1`);
psql(`select a.account_name, l.period_end, l.creditor_total, l.locked_at from ${S}.trust_monthly_lists l join ${S}.trust_accounts a on a.id=l.trust_account_id order by 2,1`);
psql(`select c.name, a.account_name, sum(t.cashbook_effect) from ${S}.trust_transactions t join ${S}.trust_accounts a on a.id=t.trust_account_id left join ${S}.customers c on c.id=t.customer_id where t.posted_at is not null and t.transaction_date <= '${pe}' group by 1,2 order by 1,2`);
psql(`select a.account_name, r.period_end, r.status, r.bank_balance, r.adjusted_bank_balance, r.cashbook_balance from ${S}.trust_reconciliations r join ${S}.trust_accounts a on a.id=r.trust_account_id order by 2,1`);
import fs from "node:fs"; fs.writeFileSync(new URL(`./${label}-api.json`, import.meta.url), JSON.stringify(d, null, 1));
