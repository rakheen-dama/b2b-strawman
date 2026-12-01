import { call, ok, sql, psql, S, note, openLog, check, eq, problem, acct, state, primaries, results } from "./lib.mjs";
openLog("01-api.log");
const audits = (type, n = 5) => psql(`select event_type, entity_id, details::text from ${S}.audit_events where event_type='${type}' order by occurred_at desc limit ${n}`);

note("== (1) V40");
eq("1a", "Flyway V40 applied", sql(`select version||' '||success from ${S}.flyway_schema_history where version='40'`), "40 true");
check("1b", "chk_trust_account_primary_banking", true, psql(`select pg_get_constraintdef(c.oid) from pg_constraint c join pg_namespace n on n.oid=c.connamespace where conname='chk_trust_account_primary_banking' and nspname='${S}'`));
check("1c", "uq_trust_accounts_one_primary", /UNIQUE INDEX .* WHERE is_primary/.test(sql(`select indexdef from pg_indexes where schemaname='${S}' and indexname='uq_trust_accounts_one_primary'`)), psql(`select indexdef from pg_indexes where schemaname='${S}' and tablename='trust_accounts'`));
eq("1d", "old index idx_trust_accounts_primary_general gone", sql(`select count(*) from pg_indexes where schemaname='${S}' and indexname='idx_trust_accounts_primary_general'`), "0");
eq("1e", "is_primary default", psql(`select column_default from information_schema.columns where table_schema='${S}' and table_name='trust_accounts' and column_name='is_primary'`), "false");

note("== (2) create");
const A = (await ok("alice", "GET", "/api/trust-accounts"))[0];
const B = await ok("alice", "POST", "/api/trust-accounts", acct({ accountName: "Obs B Trust", accountNumber: "5550002222" }));
eq("2a", "B created, not primary (isPrimary omitted, A is primary)", [B.isPrimary, B.accountNumberLast4], [false, "2222"]);
problem("2b", "duplicate primary create", await call("alice", "POST", "/api/trust-accounts", acct({ accountName: "Dup", accountNumber: "5550009999", isPrimary: true })), 409, "This firm already has a primary trust account", 'Create the account without "Set as primary", then use Make primary on it.', "PRIMARY_EXISTS");
problem("2c", "investment with isPrimary true", await call("alice", "POST", "/api/trust-accounts", acct({ accountName: "Inv X", accountNumber: "5550008888", accountType: "INVESTMENT", investmentBasis: "CLIENT_INSTRUCTION", isPrimary: true })), 400, "Investment accounts can't be primary", "Only a trust banking account (general or section 86) can be the primary account.");
const C = await ok("alice", "POST", "/api/trust-accounts", acct({ accountName: "Obs C Section 86", accountNumber: "5550003333", accountType: "SECTION_86", openedDate: "2026-08-01", isPrimary: false }));
const I = await ok("alice", "POST", "/api/trust-accounts", acct({ accountName: "Obs I Investment", accountNumber: "5550004444", accountType: "INVESTMENT", investmentBasis: "CLIENT_INSTRUCTION" }));
eq("2d", "refused creates left no row", sql(`select count(*) from ${S}.trust_accounts`), "4");
audits("trust_account.created", 3);

note("== (3) make primary");
const mp = await call("alice", "POST", `/api/trust-accounts/${B.id}/make-primary`, { expectedPrimaryId: A.id });
eq("3a", "make B primary", [mp.status, mp.data.isPrimary, mp.data.isDefault], [200, true, true]);
eq("3b", "exactly one primary in DB", primaries(), "1:Obs B Trust");
const pc = audits("trust_account.primary_changed", 1);
check("3c", "audit trust_account.primary_changed from A to B reason user", pc.includes(A.id) && pc.includes(B.id) && /"reason": "user"/.test(pc), pc);

note("== (4) stale / null / others");
problem("4a", "stale expectedPrimaryId", await call("alice", "POST", `/api/trust-accounts/${C.id}/make-primary`, { expectedPrimaryId: A.id }), 409, "The primary account has changed", "Someone else changed the primary trust account. Reload to see the current primary.", "PRIMARY_CHANGED");
problem("4b", "null expectedPrimaryId while a primary exists", await call("alice", "POST", `/api/trust-accounts/${C.id}/make-primary`, { expectedPrimaryId: null }), 409, "The primary account has changed", "Someone else changed the primary trust account. Reload to see the current primary.", "PRIMARY_CHANGED");
problem("4c", "empty body {} while a primary exists", await call("alice", "POST", `/api/trust-accounts/${C.id}/make-primary`, {}), 409, "The primary account has changed", undefined, "PRIMARY_CHANGED");
eq("4d", "already primary -> 200, idempotent", (await call("alice", "POST", `/api/trust-accounts/${B.id}/make-primary`, { expectedPrimaryId: A.id })).status, 200);
eq("4e", "no second audit row", sql(`select count(*) from ${S}.audit_events where event_type='trust_account.primary_changed'`), "1");
problem("4f", "investment make-primary", await call("alice", "POST", `/api/trust-accounts/${I.id}/make-primary`, { expectedPrimaryId: B.id }), 400, "Investment accounts can't be primary", "Investment accounts can't be primary.");
eq("4g", "B still the only primary", primaries(), "1:Obs B Trust");
await ok("alice", "POST", `/api/trust-accounts/${A.id}/make-primary`, { expectedPrimaryId: B.id });
eq("4h", "back to A", primaries(), "1:" + A.accountName);

note("== (9) openedDate, before any entry");
problem("9a", "future", await call("alice", "PUT", `/api/trust-accounts/${B.id}`, { openedDate: "2027-01-15" }), 400, "Cannot update trust account", "The opened date can't be in the future.");
const od = await call("alice", "PUT", `/api/trust-accounts/${B.id}`, { openedDate: "2026-07-01" });
eq("9b", "earlier accepted", [od.status, od.data.openedDate], [200, "2026-07-01"]);
const up = audits("trust_account.updated", 1);
check("9c", "audit opened_date_from / to", /"opened_date_from": "2026-09-01"/.test(up) && /"opened_date_to": "2026-07-01"/.test(up), up);
eq("9d", "later accepted while no entries", (await call("alice", "PUT", `/api/trust-accounts/${B.id}`, { openedDate: "2026-08-15" })).data.openedDate, "2026-08-15");

note("== fixtures: clients and matters (public API)");
const clients = await ok("alice", "GET", "/api/clients?size=200", undefined, { quiet: true });
const acme = (Array.isArray(clients) ? clients : clients.content).find((c) => c.name === "Acme Corp");
const matter = (await ok("alice", "GET", "/api/matters", undefined, { quiet: true })).find((m) => m.name === "Website Redesign");
async function mk(name) {
  const c = await ok("alice", "POST", "/api/clients", { name, email: name.toLowerCase().replace(/[^a-z]+/g, ".") + "@obs.test", phone: "+27-11-555-0199", addressLine1: "12 Rivonia Road", city: "Sandton", postalCode: "2196", country: "ZA" }, { quiet: true });
  await ok("alice", "POST", `/api/clients/${c.id}/transition`, { targetStatus: "ONBOARDING", notes: "obs" }, { quiet: true });
  for (const cl of await ok("alice", "GET", `/api/clients/${c.id}/checklists`, undefined, { quiet: true })) {
    const skipped = new Set();
    for (const i of cl.items ?? []) {
      if (i.requiresDocument || (i.dependsOnItemId && skipped.has(i.dependsOnItemId))) { skipped.add(i.id); await ok("alice", "PUT", `/api/checklist-items/${i.id}/skip`, { reason: "obs" }, { quiet: true }); }
      else await ok("alice", "PUT", `/api/checklist-items/${i.id}/complete`, { notes: "obs" }, { quiet: true });
    }
  }
  let g = await ok("alice", "GET", `/api/clients/${c.id}`, undefined, { quiet: true });
  if (g.lifecycleStatus !== "ACTIVE") await ok("alice", "POST", `/api/clients/${c.id}/transition`, { targetStatus: "ACTIVE", notes: "obs" }, { quiet: true });
  const m = await ok("alice", "POST", "/api/matters", { name: `${name} matter`, description: "obs", clientId: c.id }, { quiet: true });
  note(`  fixture client ${name} ${c.id} matter ${m.id}`);
  return { id: c.id, name, m: m.id };
}
const zed = await mk("Zed Naidoo"), bee = await mk("bee Estates");
const P = { acme: { id: acme.id, m: matter.id, name: acme.name }, zed, bee };
const dep = (a, p, amount, ref, date) => ok("alice", "POST", `/api/trust-accounts/${a}/transactions/deposit`, { clientId: p.id, matterId: p.m, amount, reference: ref, description: "obs", transactionDate: date });

note("== (5) close blocked");
const d1 = await dep(B.id, P.acme, 1000, "OBS-D1", "2026-09-10");
const c1 = await call("alice", "GET", `/api/trust-accounts/${B.id}/close-check`);
eq("5a", "CLIENT_BALANCES names the client, CASHBOOK the amount", c1.data.blockers.map((b) => [b.kind, b.count, b.message]), [
  ["CLIENT_BALANCES", 1, "1 client still holds money on this account: Acme Corp. Each client ledger must be zero."],
  ["CASHBOOK", 1, c1.data.blockers.at(-1).message]]);
note("  CASHBOOK bytes: " + JSON.stringify(c1.data.blockers.at(-1).message));
await dep(B.id, zed, 500, "OBS-D2", "2026-09-12");
await dep(B.id, bee, 250.5, "OBS-D3", "2026-09-12");
const pay = await ok("alice", "POST", `/api/trust-accounts/${B.id}/transactions/payment`, { clientId: zed.id, matterId: zed.m, amount: 500, reference: "OBS-P1", description: "obs", transactionDate: "2026-09-20" });
note(`  payment ${pay.id} status ${pay.status}`);
const c2 = await call("alice", "GET", `/api/trust-accounts/${B.id}/close-check`);
eq("5b", "3 clients by name (case-insensitive); PENDING_APPROVALS; fixed order", c2.data.blockers.map((b) => [b.kind, b.count, b.sample]), [["CLIENT_BALANCES", 3, ["Acme Corp", "bee Estates", "Zed Naidoo"]], ["PENDING_APPROVALS", 1, []], ["CASHBOOK", 1, []]]);
eq("5c", "plural client text", c2.data.blockers[0].message, "3 clients still hold money on this account: Acme Corp, bee Estates, Zed Naidoo. Each client ledger must be zero.");
eq("5d", "pending text (singular, D-8)", c2.data.blockers[1].message, "1 transaction on this account is awaiting approval. Approve or reject it first.");
const cb = await call("alice", "POST", `/api/trust-accounts/${B.id}/close`);
problem("5e", "POST close blocked", cb, 409, "This account can't be closed yet", c2.data.blockers.map((b) => b.message).join(" "), "CLOSE_BLOCKED");
eq("5f", "blockers in the 409 body = close-check blockers", cb.data.blockers, c2.data.blockers);
eq("5g", "B still ACTIVE", sql(`select status from ${S}.trust_accounts where id='${B.id}'`), "ACTIVE");

note("== (5h) two clients +/-: transfer zed->? then reverse the deposit");
const E = await ok("alice", "POST", "/api/trust-accounts", acct({ accountName: "Obs E Offset", accountNumber: "5550005555", openedDate: "2026-09-01" }), { quiet: true });
const ed = await dep(E.id, zed, 100, "OBS-E1", "2026-09-05");
const tr = await call("alice", "POST", `/api/trust-accounts/${E.id}/transactions/transfer`, { sourceClientId: zed.id, sourceMatterId: zed.m, targetClientId: bee.id, targetMatterId: bee.m, amount: 100, reference: "OBS-T1", description: "obs", transactionDate: "2026-09-06" });
const rv = await call("alice", "POST", `/api/trust-transactions/${ed.id}/reverse`, { reason: "obs: try to drive a client negative", reversalDate: "2026-09-07" });
const c3 = await call("alice", "GET", `/api/trust-accounts/${E.id}/close-check`);
note(`  reversal -> ${rv.status}; reachable offset: ${rv.status < 300}`);

note("== (9) openedDate after entries");
problem("9e", "after the first entry", await call("alice", "PUT", `/api/trust-accounts/${B.id}`, { openedDate: "2026-09-11" }), 400, "Cannot update trust account", "The account has entries from 10 September 2026. The opened date can't be after the first entry.");
eq("9f", "= first entry date accepted", (await call("alice", "PUT", `/api/trust-accounts/${B.id}`, { openedDate: "2026-09-10" })).data?.openedDate, "2026-09-10");
eq("9g", "earlier accepted", (await call("alice", "PUT", `/api/trust-accounts/${B.id}`, { openedDate: "2026-09-01" })).data?.openedDate, "2026-09-01");

note("== (10) permissions");
for (const [m, p, b] of [["POST", "make-primary", { expectedPrimaryId: A.id }], ["GET", "close-check"], ["POST", "close"]]) {
  eq("10a " + p, `Carol ${m} ${p}`, (await call("carol", m, `/api/trust-accounts/${B.id}/${p}`, b)).status, 403);
  eq("10b " + p, `no session ${m} ${p}`, (await call(null, m, `/api/trust-accounts/${B.id}/${p}`, b)).status, 401);
  eq("10c " + p, `unknown id ${m} ${p}`, (await call("alice", m, `/api/trust-accounts/00000000-0000-4000-8000-000000000001/${p}`, b)).status, 404);
}
eq("10a PUT", "Carol PUT", (await call("carol", "PUT", `/api/trust-accounts/${B.id}`, { accountName: "x" })).status, 403);
eq("10b PUT", "no session PUT", (await call(null, "PUT", `/api/trust-accounts/${B.id}`, { accountName: "x" })).status, 401);
eq("10c PUT", "unknown id PUT", (await call("alice", "PUT", `/api/trust-accounts/00000000-0000-4000-8000-000000000001`, { accountName: "x" })).status, 404);
eq("10d", "Carol POST create", (await call("carol", "POST", "/api/trust-accounts", acct({ accountName: "c", accountNumber: "12345678" }))).status, 403);
eq("10e", "Bob (admin) close-check allowed", (await call("bob", "GET", `/api/trust-accounts/${B.id}/close-check`, undefined, { quiet: true })).status, 200);
eq("10f", "B unchanged", sql(`select account_name||' '||status||' '||is_primary from ${S}.trust_accounts where id='${B.id}'`), "Obs B Trust ACTIVE false");
state.put({ A, B, C, I, E, P, pay: pay.id, reachableOffset: rv.status < 300 });
note(`TOTAL ${results.filter((r) => r.pass).length}/${results.length}`);
