// RG-d OBS helpers (from rg-a/obs/obs.mjs and rg-c/obs/lib.mjs): Playwright resolved relative to this
// checkout, the mock IDP for session tokens, the public API for document fixtures and stored PDFs
// (no SQL anywhere), poppler's pdftotext on the host.
import { execFileSync } from "node:child_process";
import { randomUUID } from "node:crypto";
import { createRequire } from "node:module";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath, pathToFileURL } from "node:url";

export const DIR = path.dirname(fileURLToPath(import.meta.url));
export const FE = "http://localhost:3001";
export const BE = "http://localhost:8081";
export const IDP = "http://localhost:8090";
export const BASE = `${FE}/org/e2e-test-org`;
const req = createRequire(path.resolve(DIR, "../../../../frontend/package.json"));
const pw = await import(pathToFileURL(req.resolve("@playwright/test")).href);
export const chromium = pw.chromium ?? pw.default.chromium;
export const expect = pw.expect ?? pw.default.expect;

let logFile = null;
export function openLog(name) {
  logFile = path.join(DIR, name);
  fs.writeFileSync(logFile, "");
}
export function note(s) {
  console.log(s);
  if (logFile) fs.appendFileSync(logFile, s + "\n");
}
const results = [];
export async function check(id, label, fn) {
  try {
    const observed = await fn();
    results.push(true);
    note(`PASS [${id}] ${label}${observed === undefined ? "" : " :: " + observed}`);
    return observed;
  } catch (e) {
    results.push(false);
    note(`FAIL [${id}] ${label} :: ${String(e.message ?? e).split("\n").slice(0, 6).join(" | ")}`);
    return undefined;
  }
}
/** 0 when every check passed and at least one ran, else 1. */
export function summary() {
  const failed = results.filter((r) => !r).length;
  note(`\n${results.length - failed}/${results.length} checks passed`);
  return failed === 0 && results.length > 0 ? 0 : 1;
}

// ── Dates (SA calendar) ─────────────────────────────────────────────────────────────────────────
export const MONTHS = ["January", "February", "March", "April", "May", "June", "July", "August",
  "September", "October", "November", "December"];
export const today = new Intl.DateTimeFormat("en-CA", { timeZone: "Africa/Johannesburg" }).format(new Date());
export const pad = (n) => String(n).padStart(2, "0");
/** The month `back` months before the current one: { y, m, d(day), end, name, endLong }. */
export function monthBack(back) {
  const [ty, tm] = today.split("-").map(Number);
  const idx = ty * 12 + (tm - 1) - back;
  const y = Math.floor(idx / 12), m = (idx % 12) + 1;
  const last = new Date(Date.UTC(y, m, 0)).getUTCDate();
  return {
    y, m,
    d: (day) => `${y}-${pad(m)}-${pad(day)}`,
    end: `${y}-${pad(m)}-${pad(last)}`,
    name: `${MONTHS[m - 1]} ${y}`,
    endLong: `${last} ${MONTHS[m - 1]} ${y}`,
  };
}
export const shortDate = (iso) => {
  const [y, m, d] = iso.split("-").map(Number);
  return new Date(y, m - 1, d).toLocaleDateString("en-ZA", { year: "numeric", month: "short", day: "numeric" });
};

// ── Sessions and API ────────────────────────────────────────────────────────────────────────────
const USERS = {
  alice: { userId: "user_e2e_alice", orgId: "org_e2e_test", orgSlug: "e2e-test-org", orgRole: "org:owner" },
  bob: { userId: "user_e2e_bob", orgId: "org_e2e_test", orgSlug: "e2e-test-org", orgRole: "org:admin" },
};
const tokens = {};
export async function token(user) {
  if (tokens[user]) return tokens[user];
  const res = await fetch(`${IDP}/token`, {
    method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(USERS[user]),
  });
  if (!res.ok) throw new Error(`token for ${user}: ${res.status}`);
  return (tokens[user] = (await res.json()).access_token);
}
export async function session(browser, user) {
  const context = await browser.newContext({
    baseURL: FE, timezoneId: "Africa/Johannesburg", locale: "en-ZA", viewport: { width: 1440, height: 900 },
  });
  await context.addCookies([{ name: "mock-auth-token", value: await token(user), domain: "localhost", path: "/", httpOnly: false, sameSite: "Lax" }]);
  return context;
}
export async function call(user, method, p, body) {
  const headers = { Authorization: `Bearer ${await token(user)}` };
  if (method !== "GET") headers["Idempotency-Key"] = randomUUID();
  if (body !== undefined) headers["Content-Type"] = "application/json";
  const r = await fetch(BE + p, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) });
  const text = await r.text();
  let data = null;
  try { data = text ? JSON.parse(text) : null; } catch { data = text; }
  return { status: r.status, data };
}
export async function ok(user, method, p, body) {
  const r = await call(user, method, p, body);
  if (r.status >= 300) throw new Error(`${method} ${p} -> ${r.status} ${JSON.stringify(r.data)}`);
  return r.data;
}
/** A stored document's PDF: the authorised redirect, then the presigned link fetched from the host. */
export async function pdfOf(user, url) {
  const r = await fetch(BE + url, { headers: { Authorization: `Bearer ${await token(user)}` }, redirect: "manual" });
  if (r.status !== 302) return { status: r.status };
  const f = await fetch(r.headers.get("location"));
  return { status: f.status, bytes: Buffer.from(await f.arrayBuffer()) };
}
export function pdfText(file) {
  return execFileSync("pdftotext", ["-layout", file, "-"]).toString();
}
/** Text with the layout spaces folded, one line per line. */
export const flat = (t) => t.replace(/[  ]/g, " ").split("\n").map((l) => l.replace(/\s+/g, " ").trim()).filter(Boolean);
export const shot = (page, dir, name) => page.screenshot({ path: path.join(dir, name), fullPage: true });
