// FU-95-2c OBS helpers (copied from fu95-2b/obs/lib.mjs, unchanged below)
// FU-95-2 OBS helpers (after 679B's lib.mjs / browser.mjs). Set-up only through the UI and public
// APIs; psql is read-only evidence (SET default_transaction_read_only = on). No SQL writes.
import { execFileSync } from "node:child_process";
import { randomUUID } from "node:crypto";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

export const DIR = path.dirname(fileURLToPath(import.meta.url));
export const BE = "http://localhost:8081";
export const IDP = "http://localhost:8090";
export const FE = "http://localhost:3001";
export const T = `${FE}/org/e2e-test-org/trust-accounting`;
const ROLE = { alice: "owner", bob: "admin", carol: "member" };
const STATE = path.join(DIR, "state.json");

let logFile = null;
export function openLog(name) {
  logFile = path.join(DIR, name);
  fs.writeFileSync(logFile, "");
}
export function note(s) {
  console.log(s);
  if (logFile) fs.appendFileSync(logFile, s + "\n");
}

const tokens = {};
async function token(u) {
  if (tokens[u]) return tokens[u];
  const r = await fetch(`${IDP}/token`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({
      userId: `user_e2e_${u}`,
      orgId: "e2e-test-org",
      orgSlug: "e2e-test-org",
      orgRole: ROLE[u],
    }),
  });
  return (tokens[u] = (await r.json()).access_token);
}

/** A public-API call (set-up only). */
export async function api(user, method, p, body) {
  const headers = { Authorization: `Bearer ${await token(user)}` };
  if (method !== "GET") headers["Idempotency-Key"] = randomUUID();
  if (body !== undefined) headers["Content-Type"] = "application/json";
  const r = await fetch(BE + p, {
    method,
    headers,
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  const text = await r.text();
  let data = null;
  try {
    data = text ? JSON.parse(text) : null;
  } catch {
    data = text;
  }
  note(`  api ${user} ${method} ${p} -> ${r.status} ${JSON.stringify(data)?.slice(0, 600)}`);
  return { status: r.status, data };
}

export function sql(q) {
  return execFileSync("docker", [
    "exec", "e2e-postgres", "psql", "-U", "postgres", "-d", "app", "-At", "-F", " | ",
    "-c", "SET default_transaction_read_only = on", "-c", q,
  ])
    .toString()
    .replace(/^SET\n/, "")
    .trim();
}
export function psql(q) {
  const out = sql(q);
  note(`  psql> ${q}\n    ${out.split("\n").join("\n    ")}`);
  return out;
}
export const S = sql(
  "select schema_name from public.org_schema_mapping where external_org_id='e2e-test-org'"
);

export const results = [];
export function check(id, label, pass, observed) {
  results.push({ id, label, pass });
  const shown = observed === undefined ? "" : " :: " + (typeof observed === "string" ? observed : JSON.stringify(observed));
  note(`${pass ? "PASS" : "FAIL"} [${id}] ${label}${shown}`);
}
export const eq = (id, label, got, want) => {
  const same = JSON.stringify(got) === JSON.stringify(want);
  check(id, label, same, same ? got : { got, want });
};
export function total() {
  note(`TOTAL ${results.filter((r) => r.pass).length}/${results.length} PASS`);
}

export const state = {
  get: () => (fs.existsSync(STATE) ? JSON.parse(fs.readFileSync(STATE)) : {}),
  put: (o) => fs.writeFileSync(STATE, JSON.stringify(o, null, 1)),
};

// --- browser ---------------------------------------------------------------------------------

const { chromium } = await import(
  path.join(DIR, "../../../../frontend/node_modules/@playwright/test/index.mjs")
);
export const consoleLog = [];
let browser;
export async function launch() {
  browser = await chromium.launch();
}
export async function close() {
  await browser.close();
}
export async function login(label) {
  const ctx = await browser.newContext({
    viewport: { width: 1280, height: 720 },
    locale: "en-ZA",
    timezoneId: "Africa/Johannesburg",
  });
  const page = await ctx.newPage();
  page.on("console", (m) => {
    if (["error", "warning"].includes(m.type()))
      consoleLog.push(`[${label}] ${m.type()} ${m.text().slice(0, 300)} @ ${page.url()}`);
  });
  page.on("pageerror", (e) => consoleLog.push(`[${label}] pageerror ${e.message.slice(0, 300)}`));
  page.on("response", (r) => {
    if (r.status() >= 400)
      consoleLog.push(`[${label}] http ${r.status()} ${r.request().method()} ${r.url()}`);
  });
  await page.goto(`${FE}/mock-login`);
  await page.getByLabel("Select User").selectOption({ label });
  await page.getByRole("button", { name: "Sign In", exact: true }).click();
  await page.waitForURL(/\/org\/e2e-test-org\/dashboard/, { timeout: 60000 });
  return page;
}
export const shot = (page, name) => page.screenshot({ path: path.join(DIR, name), fullPage: true });
export const settle = async (p) => {
  await p.waitForLoadState("networkidle");
  await p.waitForTimeout(700);
};
export async function go(p, where) {
  await p.goto(where.startsWith("http") ? where : `${T}/${where}`);
  await p.getByRole("heading", { level: 1 }).first().waitFor({ timeout: 60000 });
  await settle(p);
}
export const text = async (l) =>
  (await l.count()) ? (await l.first().innerText()).replace(/\s*\n+\s*/g, " | ").trim() : null;

/** A Standard Bank CSV of the given rows (Date,Description,Reference,Amount,Balance). */
export const csv = (name, rows) => ({
  name,
  mimeType: "text/csv",
  buffer: Buffer.from(
    ["Standard Bank Trust Account", "Date,Description,Reference,Amount,Balance", ...rows].join("\n") + "\n"
  ),
});

/** Wizard steps 1-4 on `account`: period, upload, auto-match, review. */
export async function wizardToReview(p, account, period, file) {
  await go(p, `reconciliation/new?account=${account}`);
  await p.getByTestId("period-end-input").fill(period);
  await p.getByTestId("step-next-btn").click();
  await upload(p, file);
  await p.getByTestId("step-next-btn").click();
  await p.getByTestId("auto-match-btn").click();
  await p.getByTestId("auto-match-result").waitFor({ timeout: 30000 });
  await p.getByTestId("step-next-btn").click();
  await p.getByTestId("reconciliation-split-pane").waitFor({ timeout: 30000 });
  await settle(p);
}
export async function upload(p, file) {
  await p.getByTestId("file-input").setInputFiles(file);
  const outcome = p
    .getByTestId("upload-result")
    .or(p.getByTestId("upload-error"))
    .or(p.getByTestId("replace-statement-dialog"));
  await outcome.first().waitFor({ timeout: 30000 });
  await p.waitForTimeout(500);
}
/** The line id of the first statement line whose text contains `desc`. */
export async function lineId(p, desc) {
  const l = p.locator("[data-testid^=bank-line-]", { hasText: desc }).first();
  return (await l.getAttribute("data-testid")).replace("bank-line-", "");
}
/** Record from statement as Fund interest (647A dialog). */
export async function recordInterest(p, desc) {
  const id = await lineId(p, desc);
  await p.getByTestId(`bank-line-${id}`).click();
  await p.getByTestId(`record-btn-${id}`).click();
  const d = p.getByTestId("record-from-statement-dialog");
  await d.waitFor();
  await d.locator('label[for="classification-FUND_INTEREST"]').click();
  await d.getByTestId("record-submit").click();
  await d.waitFor({ state: "hidden", timeout: 30000 });
  await p.getByTestId(`recorded-badge-${id}`).waitFor({ timeout: 30000 });
  await settle(p);
  return id;
}
