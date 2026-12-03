// FU-95-4 OBS helpers (trimmed from 681B's obs/lib.mjs, common.mjs, docs.mjs): public API + mock IDP,
// read-only psql, poppler in a container. No SQL writes anywhere.
import { execFileSync } from "node:child_process";
import { randomUUID } from "node:crypto";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

export const DIR = path.dirname(fileURLToPath(import.meta.url));
export const BE = "http://localhost:8081", IDP = "http://localhost:8090", FE = "http://localhost:3001";
export const O = `${FE}/org/e2e-test-org`;
const ROLE = { alice: "owner", bob: "admin", carol: "member" };
const STATE = "/tmp/fu95-4-obs-state.json";
export const state = { get: () => JSON.parse(fs.readFileSync(STATE)), put: (o) => fs.writeFileSync(STATE, JSON.stringify(o, null, 1)) };

let logFile = null;
export function openLog(name) { logFile = path.join(DIR, name); fs.writeFileSync(logFile, `# ${name} ${new Date().toISOString()}\n`); }
export function note(s) { console.log(s); if (logFile) fs.appendFileSync(logFile, s + "\n"); }

const results = [];
export function check(id, label, pass, observed) {
  results.push(pass);
  note(`${pass ? "PASS" : "FAIL"} [${id}] ${label}${observed !== undefined ? " :: " + (typeof observed === "string" ? observed : JSON.stringify(observed)) : ""}`);
}
export const eq = (id, label, got, want) => check(id, label, JSON.stringify(got) === JSON.stringify(want), JSON.stringify(got) === JSON.stringify(want) ? got : { got, want });
/** Ends the script: non-zero when any check failed. */
export function done() {
  const failed = results.filter((r) => !r).length;
  note(`\n${results.length - failed} PASS, ${failed} FAIL`);
  process.exit(failed ? 1 : 0);
}

const tokens = {};
export async function token(u) {
  if (tokens[u]) return tokens[u];
  const r = await fetch(`${IDP}/token`, { method: "POST", headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ userId: `user_e2e_${u}`, orgId: "e2e-test-org", orgSlug: "e2e-test-org", orgRole: ROLE[u] }) });
  return (tokens[u] = (await r.json()).access_token);
}
export async function call(user, method, p, body) {
  const headers = { Authorization: `Bearer ${await token(user)}` };
  if (method !== "GET") headers["Idempotency-Key"] = randomUUID();
  if (body !== undefined) headers["Content-Type"] = "application/json";
  const r = await fetch(BE + p, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) });
  const text = await r.text();
  let data = null; try { data = text ? JSON.parse(text) : null; } catch { data = text; }
  return { status: r.status, data };
}
export async function ok(user, method, p, body) {
  const r = await call(user, method, p, body);
  if (r.status >= 300) throw new Error(`${method} ${p} -> ${r.status} ${JSON.stringify(r.data)}`);
  return r.data;
}
export function sql(q) {
  return execFileSync("docker", ["exec", "e2e-postgres", "psql", "-U", "postgres", "-d", "app", "-At", "-F", " | ",
    "-c", "SET default_transaction_read_only = on", "-c", q]).toString().replace(/^SET\n/, "").trim();
}
export const S = () => sql("select schema_name from public.org_schema_mapping where external_org_id='e2e-test-org'");

export const acct = (over) => ({ bankName: "Standard Bank", branchCode: "051001", accountType: "GENERAL", requireDualApproval: false, openedDate: "2026-01-01", ...over });
export async function client(name, matter) {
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

export async function pdfOf(user, url) { // authorised redirect, then the presigned link
  const r = await fetch(BE + url, { headers: { Authorization: `Bearer ${await token(user)}` }, redirect: "manual" });
  if (r.status !== 302) return { status: r.status };
  const f = await fetch(r.headers.get("location"));
  return { status: f.status, bytes: Buffer.from(await f.arrayBuffer()) };
}
/** SoA through the public API: POST statements, then the stored PDF. */
export async function soa(user, matter, from, to) {
  const r = await ok(user, "POST", `/api/matters/${matter}/statements`, { periodStart: from, periodEnd: to });
  const p = await pdfOf(user, `/api/generated-documents/${r.id}/download`);
  if (p.status !== 200) throw new Error(`PDF of ${r.id} -> ${p.status}`);
  return { id: r.id, html: r.htmlPreview, pdf: p.bytes, summary: r.summary };
}
export function pdfText(file) {
  const d = path.dirname(file);
  return execFileSync("docker", ["run", "--rm", "-v", `${d}:/w`, "-w", "/w", "poppler-fu954", "pdftotext", "-layout", path.basename(file), "-"]).toString();
}
export function save(dir, name, d) {
  fs.mkdirSync(dir, { recursive: true });
  fs.writeFileSync(path.join(dir, name + ".html"), d.html);
  const f = path.join(dir, name + ".pdf");
  fs.writeFileSync(f, d.pdf);
  const t = pdfText(f);
  fs.writeFileSync(path.join(dir, name + ".pdf.txt"), t);
  return t;
}
/** The body only, the volatile bits out (generation date, SoA reference). */
export const norm = (t) => t.replace(/SOA-[0-9a-f]{8}-\d{8}/g, "SOA-x").replace(/(<strong>Generated: <\/strong>)[^<]*/g, "$1x");
/** PDF text with the layout spaces folded, one line per line. */
export const flat = (t) => t.replace(/[  ]/g, " ").split("\n").map((l) => l.replace(/\s+/g, " ").trim()).filter(Boolean);
