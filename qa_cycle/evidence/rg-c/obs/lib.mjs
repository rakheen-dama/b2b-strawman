// RG-c OBS helpers (adapted from qa_cycle/evidence/fu95-4/obs/lib.mjs): public API + mock IDP only,
// no SQL at all; poppler (pdftotext) on the host; Playwright resolved relative to this checkout.
import { execFileSync } from "node:child_process";
import { randomUUID } from "node:crypto";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath, pathToFileURL } from "node:url";

export const DIR = path.dirname(fileURLToPath(import.meta.url));
export const ROOT = path.resolve(DIR, "../../../..");
export const BE = "http://localhost:8081", IDP = "http://localhost:8090", FE = "http://localhost:3001";
export const O = `${FE}/org/e2e-test-org`;
const ROLE = { alice: "owner", bob: "admin", carol: "member" };
const STATE = path.join(DIR, "state.json");
export const state = { get: () => JSON.parse(fs.readFileSync(STATE)), put: (o) => fs.writeFileSync(STATE, JSON.stringify(o, null, 1)) };

/** Playwright from this checkout's frontend (pnpm install at the repo root). */
export async function playwright() {
  const entry = path.join(ROOT, "frontend/node_modules/@playwright/test/index.mjs");
  return import(pathToFileURL(entry).href);
}

let logFile = null;
export function openLog(name) { logFile = path.join(DIR, name); fs.writeFileSync(logFile, `# ${name} ${new Date().toISOString()}\n`); }
export function note(s) { console.log(s); if (logFile) fs.appendFileSync(logFile, s + "\n"); }

const results = [];
export function check(id, label, pass, observed) {
  results.push(pass);
  note(`${pass ? "PASS" : "FAIL"} [${id}] ${label}${observed !== undefined ? " :: " + (typeof observed === "string" ? observed : JSON.stringify(observed)) : ""}`);
}
/** Ends the script: non-zero when any check failed (or none ran). */
export function done() {
  const failed = results.filter((r) => !r).length;
  note(`\n${results.length - failed} PASS, ${failed} FAIL`);
  process.exit(failed || results.length === 0 ? 1 : 0);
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

export async function pdfOf(user, url) { // authorised redirect, then the presigned link (fetched from the host)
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
  return { id: r.id, html: r.htmlPreview, pdf: p.bytes };
}
export function pdfText(file) {
  return execFileSync("pdftotext", ["-layout", file, "-"]).toString();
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
/** PDF text with the layout spaces folded, one line per line; volatile lines out. */
export const flat = (t) => t.replace(/[  ]/g, " ").split("\n").map((l) => l.replace(/\s+/g, " ").trim()).filter(Boolean);
export const flatStable = (t) => flat(t).filter((l) => !/^Reference: SOA-|^Generated: /.test(l));
/** The summary's trust lines. */
export const TRUST_LINE = /Trust balance held|General trust money|Total held in trust|Invested on your instruction|Of the total held in trust/;
