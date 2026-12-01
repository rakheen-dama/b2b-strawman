// 678.10 demo profile: second org via the provisioning API, PILOT via platform-admin billing, demo reseed twice.
import { call, ok, sql, note, openLog, check, eq, state, results } from "./lib.mjs";
openLog("06-demo.log");
const st = state.get();
const pr = await call("alice", "POST", "/api/platform-admin/demo/provision", { organizationName: "Obs Demo Firm KC", verticalProfile: "legal-za", adminEmail: "demo@obs.test", seedDemoData: true });
note("  demo/provision on this stack: " + pr.status + " " + pr.data?.detail);
const r = await fetch("http://localhost:8081/internal/orgs/provision", { method: "POST", headers: { "Content-Type": "application/json", "X-API-KEY": "e2e-test-api-key" }, body: JSON.stringify({ clerkOrgId: "obs-demo-678a", orgName: "Obs Demo 678A", verticalProfile: "legal-za" }) });
note("  internal/orgs/provision " + r.status + " " + (await r.text()).slice(0, 200));
const t = (await ok("alice", "GET", "/api/platform-admin/billing/tenants", undefined, { quiet: true })).find((x) => x.organizationName === "Obs Demo 678A");
await ok("alice", "PUT", `/api/platform-admin/billing/tenants/${t.organizationId}/status`, { status: "ACTIVE", billingMethod: "PILOT", adminNote: "Demo tenant provisioned by admin obs. Profile: legal-za" });
const schema = sql("select schema_name from public.org_schema_mapping where external_org_id='obs-demo-678a'");
const accts = () => sql(`select account_name, account_type, is_primary, status, opened_date from ${schema}.trust_accounts order by created_at`);
for (const n of [1, 2]) {
  const s = await call("alice", "POST", `/api/platform-admin/demo/${t.organizationId}/reseed`);
  note(`  after seed ${n}:\n    ` + accts().replace(/\n/g, "\n    "));
  eq(`22.${n}a`, `demo (re)seed ${n}`, s.status, 200);
  eq(`22.${n}b`, "exactly one primary, SECTION_86", sql(`select count(*)||' '||max(account_type) from ${schema}.trust_accounts where is_primary`), "1 SECTION_86");
}
eq("22c", "V40 on the second tenant: CHECK + unique index in its own schema", sql(`select (select count(*) from pg_constraint c join pg_namespace n on n.oid=c.connamespace where conname='chk_trust_account_primary_banking' and nspname='${schema}')||' '||(select count(*) from pg_indexes where schemaname='${schema}' and indexname='uq_trust_accounts_one_primary')`), "1 1");
const other = sql(`select id from ${schema}.trust_accounts where is_primary`);
for (const [m, p, b] of [["GET", ""], ["PUT", "", { accountName: "x" }], ["POST", "/make-primary", { expectedPrimaryId: null }], ["GET", "/close-check"], ["POST", "/close"]])
  eq("22d " + m + p, "another tenant's account id -> 404", (await call("alice", m, `/api/trust-accounts/${other}${p}`, b)).status, 404);
eq("22e", "e2e-test-org untouched", sql(`select count(*) from ${(await import("./lib.mjs")).S}.trust_accounts where is_primary`), "1");
note(`TOTAL ${results.filter((x) => x.pass).length}/${results.length}`);
