// FU-95-6 OBS (D-130 / F-681A-1): on a fresh E2E stack built from the PR branch, the firm API calls
// the trust screens make (mock IDP token, Idempotency-Key, the same JSON bodies) post client money
// to an INVESTMENT trust account -> refused, nothing moved; a section 86(4) placement from the
// banking account into the same investment account still works. Fixtures through the public API
// only; psql is read-only (default_transaction_read_only). Exits non-zero on a failed check.
// Run: node qa_cycle/evidence/fu95-6/obs/obs.mjs   (writes obs.txt next to it)
import { execFileSync } from "node:child_process";
import { randomUUID } from "node:crypto";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const DIR = path.dirname(fileURLToPath(import.meta.url));
const BE = "http://localhost:8081", IDP = "http://localhost:8090";
const ROLE = { alice: "owner", bob: "admin" };
const LOG = path.join(DIR, "obs.txt");
fs.writeFileSync(LOG, `# obs.mjs ${new Date().toISOString()}\n`);
const note = (s) => { console.log(s); fs.appendFileSync(LOG, s + "\n"); };
const results = [];
const check = (id, label, pass, observed) => {
  results.push(pass);
  note(`${pass ? "PASS" : "FAIL"} [${id}] ${label}${observed === undefined ? "" : " :: " + (typeof observed === "string" ? observed : JSON.stringify(observed))}`);
};

const tokens = {};
async function token(u) {
  if (tokens[u]) return tokens[u];
  const r = await fetch(`${IDP}/token`, { method: "POST", headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ userId: `user_e2e_${u}`, orgId: "e2e-test-org", orgSlug: "e2e-test-org", orgRole: ROLE[u] }) });
  return (tokens[u] = (await r.json()).access_token);
}
async function call(user, method, p, body) {
  const headers = { Authorization: `Bearer ${await token(user)}` };
  if (method !== "GET") headers["Idempotency-Key"] = randomUUID();
  if (body !== undefined) headers["Content-Type"] = "application/json";
  const r = await fetch(BE + p, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) });
  const text = await r.text();
  let data = null; try { data = text ? JSON.parse(text) : null; } catch { data = text; }
  return { status: r.status, data };
}
async function ok(user, method, p, body) {
  const r = await call(user, method, p, body);
  if (r.status >= 300) throw new Error(`${method} ${p} -> ${r.status} ${JSON.stringify(r.data)}`);
  return r.data;
}
const sql = (q) => execFileSync("docker", ["exec", "e2e-postgres", "psql", "-U", "postgres", "-d", "app", "-At", "-F", " | ",
  "-c", "SET default_transaction_read_only = on", "-c", q]).toString().replace(/^SET\n/, "").trim();
const schema = sql("select schema_name from public.org_schema_mapping where external_org_id='e2e-test-org'");

async function client(name, matter) {
  const c = await ok("alice", "POST", "/api/clients", { name, email: `${name.replace(/\W+/g, ".").toLowerCase()}@obs.example.com`, phone: "+27110000000", addressLine1: "1 Long Street", city: "Cape Town", postalCode: "8001", country: "ZA", notes: "obs" });
  await ok("alice", "POST", `/api/clients/${c.id}/transition`, { targetStatus: "ONBOARDING", notes: "obs" });
  for (const cl of await ok("alice", "GET", `/api/clients/${c.id}/checklists`)) for (const i of cl.items ?? []) {
    if (["COMPLETED", "SKIPPED"].includes(i.status)) continue;
    const r = await call("alice", "PUT", `/api/checklist-items/${i.id}/complete`, { notes: "obs" });
    if (r.status >= 300) await call("alice", "PUT", `/api/checklist-items/${i.id}/skip`, { reason: "obs" });
  }
  if ((await ok("alice", "GET", `/api/clients/${c.id}`)).lifecycleStatus !== "ACTIVE") await ok("alice", "POST", `/api/clients/${c.id}/transition`, { targetStatus: "ACTIVE", notes: "obs" });
  return { id: c.id, name, m: (await ok("alice", "POST", "/api/matters", { name: matter, description: "obs", clientId: c.id })).id };
}
/** What the account holds, read-only: rows, cashbook, CLIENT and CLIENT_INVESTMENT ledgers. */
const books = (accountId) => sql(`select count(*), coalesce(sum(cashbook_effect) filter (where posted_at is not null),0),
  coalesce(sum(ledger_effect) filter (where posted_at is not null and ledger='CLIENT'),0),
  coalesce(sum(ledger_effect) filter (where posted_at is not null and ledger='CLIENT_INVESTMENT'),0)
  from ${schema}.trust_transactions where trust_account_id='${accountId}'`);

// --- fixtures: the primary banking account, a new s86(4) investment account, two funded clients
const A = (await ok("alice", "GET", "/api/trust-accounts")).find((a) => a.isDefault) ?? (await ok("alice", "GET", "/api/trust-accounts"))[0];
note(`banking: ${A.accountName} ${A.accountType} (${A.id})`);
const I4 = await ok("alice", "POST", "/api/trust-accounts", { accountName: "FU95-6 Invest", bankName: "Nedbank", branchCode: "198765", accountNumber: "6660009999", accountType: "INVESTMENT", investmentBasis: "CLIENT_INSTRUCTION", requireDualApproval: false, openedDate: "2026-01-01" });
note(`investment: ${I4.accountName} ${I4.accountType} (${I4.id})`);
const a = await client("Mokoena Client", "Mokoena Matter");
const b = await client("Naidoo Client", "Naidoo Matter");
for (const c of [a, b]) {
  const d = await call("alice", "POST", `/api/trust-accounts/${A.id}/transactions/deposit`, { clientId: c.id, matterId: c.m, amount: 10000, reference: `FU956-${c.name[0]}`, description: "obs", transactionDate: "2026-11-02" });
  check("B", `client deposit on the banking account still posts (${c.name})`, d.status === 201 && d.data.status === "RECORDED", { status: d.status, rowStatus: d.data?.status });
}

// --- the bug: client postings to the investment account, as the deposit/payment/refund/transfer/fee dialogs send them
const before = books(I4.id);
note(`investment account before (rows | cashbook | CLIENT | CLIENT_INVESTMENT): ${before}`);
const money = (c, ref) => ({ clientId: c.id, matterId: c.m, amount: 500, reference: ref, description: "obs", transactionDate: "2026-11-03" });
const refusals = [
  ["deposit", money(a, "FU956-DEP"), "Cannot record deposit", "A client deposit is recorded on a trust banking account, not on an investment account. To invest a client's money, place an investment from the banking account."],
  ["payment", money(a, "FU956-PAY"), "Cannot record payment", "A payment is made from a trust banking account, not from an investment account. To pay out invested money, withdraw the investment first."],
  ["refund", money(a, "FU956-REF"), "Cannot record refund", "A refund is made from a trust banking account, not from an investment account. To refund invested money, withdraw the investment first."],
  ["transfer", { sourceClientId: a.id, sourceMatterId: a.m, targetClientId: b.id, targetMatterId: b.m, amount: 500, reference: "FU956-TRF", description: "obs", transactionDate: "2026-11-03" }, "Cannot record transfer", "A transfer between clients is recorded on a trust banking account, not on an investment account. To move invested money, withdraw the investment first."],
  // no fee note exists on this stack for the client: the account-type rule answers before the fee note is read
  ["fee-transfer", { clientId: a.id, invoiceId: randomUUID(), amount: 500, reference: "FU956-FT" }, "Cannot record fee transfer", "A fee transfer is made from a trust banking account, not from an investment account. To use invested money for fees, withdraw the investment first."],
];
for (const [kind, body, title, detail] of refusals) {
  const r = await call("alice", "POST", `/api/trust-accounts/${I4.id}/transactions/${kind}`, body);
  check("R", `${kind} on the investment account -> 400 "${title}"`, r.status === 400 && r.data?.title === title && r.data?.detail === detail, { status: r.status, title: r.data?.title, detail: r.data?.detail });
}
const after = books(I4.id);
note(`investment account after  (rows | cashbook | CLIENT | CLIENT_INVESTMENT): ${after}`);
check("N", "nothing recorded or moved on the investment account (psql)", after === before, { before, after });
check("N", "no row anywhere carries the refused references (psql)", sql(`select count(*) from ${schema}.trust_transactions where reference like 'FU956-%' and reference not in ('FU956-M','FU956-N')`) === "0");

// --- still valid: a section 86(4) placement from the banking account into the investment account
const placed = await call("alice", "POST", `/api/trust-accounts/${A.id}/investments`, { investmentAccountId: I4.id, institution: "Nedbank", accountNumber: "INV-66600099", principal: 4000, interestRate: 0.07, depositDate: "2026-11-04", notes: "obs", investmentBasis: "CLIENT_INSTRUCTION", clientId: a.id, matterId: a.m });
check("P", "s86(4) placement requested -> 201", placed.status === 201, { status: placed.status, detail: placed.data?.detail });
const approved = await call("bob", "POST", `/api/trust-transactions/${placed.data.depositTransactionId}/approve`);
check("P", "placement approved by a second member -> 200", approved.status === 200 && approved.data?.status === "APPROVED", { status: approved.status, rowStatus: approved.data?.status });
const invested = books(I4.id);
note(`investment account after the placement: ${invested}`);
check("P", "the investment account holds 4 000 invested (1 INV_RECEIVE row, CLIENT ledger still 0) (psql)",
  invested === `${+before.split(" | ")[0] + 1} | 4000.00 | 0 | 4000.00`, invested);
check("P", "the placement's receive leg is an INV_RECEIVE on the CLIENT_INVESTMENT ledger (psql)",
  sql(`select transaction_type || ' ' || ledger || ' ' || status from ${schema}.trust_transactions where trust_account_id='${I4.id}'`) === "INV_RECEIVE CLIENT_INVESTMENT APPROVED");

const failed = results.filter((r) => !r).length;
note(`\n${results.length - failed} PASS, ${failed} FAIL`);
process.exit(failed ? 1 : 0);
