// 684A OBS helpers (copied from 681A): public API + mock IDP + read-only psql. No SQL writes anywhere.
import { execFileSync } from "node:child_process";
import { randomUUID } from "node:crypto";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
export const DIR = path.dirname(fileURLToPath(import.meta.url));
export const BE = "http://localhost:8081", IDP = "http://localhost:8090", FE = "http://localhost:3001";
const ROLE = { alice: "owner", bob: "admin", carol: "member" };
const tokens = {};
export async function token(u, orgSlug = "e2e-test-org") {
  const k = u + orgSlug;
  if (tokens[k]) return tokens[k];
  const r = await fetch(`${IDP}/token`, { method: "POST", headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ userId: `user_e2e_${u}`, orgId: orgSlug, orgSlug, orgRole: ROLE[u] }) });
  return (tokens[k] = (await r.json()).access_token);
}
export const log = [];
let logFile = null;
export function openLog(name) { logFile = path.join(DIR, name); fs.writeFileSync(logFile, ""); }
export function note(s) { console.log(s); if (logFile) fs.appendFileSync(logFile, s + "\n"); }
export async function call(user, method, p, body, { quiet = false, form, org } = {}) {
  const headers = {};
  if (user) headers.Authorization = `Bearer ${await token(user, org)}`;
  if (method !== "GET") headers["Idempotency-Key"] = randomUUID();
  if (body !== undefined && !form) headers["Content-Type"] = "application/json";
  const r = await fetch(BE + p, { method, headers, body: form ?? (body === undefined ? undefined : JSON.stringify(body)) });
  const text = await r.text();
  let data = null; try { data = text ? JSON.parse(text) : null; } catch { data = text; }
  if (!quiet) {
    const shown = typeof data === "string" ? data : JSON.stringify(data);
    note(`  ${user ?? "(no session)"} ${method} ${p} ${body !== undefined && !form ? JSON.stringify(body) : ""}\n    -> ${r.status} ${(shown ?? "").slice(0, 2200)}`);
  }
  return { status: r.status, data };
}
export async function ok(user, method, p, body, o) {
  const r = await call(user, method, p, body, o);
  if (r.status >= 300) throw new Error(`${method} ${p} -> ${r.status} ${JSON.stringify(r.data)}`);
  return r.data;
}
export function sql(q) {
  return execFileSync("docker", ["exec", "e2e-postgres", "psql", "-U", "postgres", "-d", "app", "-At", "-F", " | ",
    "-c", "SET default_transaction_read_only = on", "-c", q]).toString().replace(/^SET\n/, "").trim();
}
export function psql(q) { const out = sql(q); note(`  psql> ${q}\n    ${out.split("\n").join("\n    ")}`); return out; }
export const S = sql("select schema_name from public.org_schema_mapping where external_org_id='e2e-test-org'");
export const results = [];
export function check(id, label, pass, observed) {
  results.push({ id, label, pass, observed });
  note(`${pass ? "PASS" : "FAIL"} [${id}] ${label}${observed !== undefined ? " :: " + (typeof observed === "string" ? observed : JSON.stringify(observed)) : ""}`);
}
export const eq = (id, label, got, want) =>
  check(id, label, JSON.stringify(got) === JSON.stringify(want), JSON.stringify(got) === JSON.stringify(want) ? got : { got, want });
/** ProblemDetail check: status + title + detail + code (undefined = not checked). */
export function problem(id, label, r, status, title, detail, code) {
  const g = { status: r.status, title: r.data?.title, detail: r.data?.detail, code: r.data?.code };
  const w = { status, title: title ?? g.title, detail: detail ?? g.detail, code: code ?? g.code };
  eq(id, label, g, w);
}
export const acct = (over) => ({ bankName: "Standard Bank", branchCode: "051001", accountType: "GENERAL", requireDualApproval: false, openedDate: "2026-09-01", ...over });
export const state = { get: () => JSON.parse(fs.readFileSync("/tmp/684A-qa/state.json")), put: (o) => fs.writeFileSync("/tmp/684A-qa/state.json", JSON.stringify(o, null, 1)) };
export const primaries = () => sql(`select count(*)||':'||coalesce(string_agg(account_name,','),'') from ${S}.trust_accounts where is_primary`);
