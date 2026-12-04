// FU-95-7c observation on the e2e mock-auth stack (frontend :3001, backend :8081, mock IDP :8090).
// Run from the repo root: node qa_cycle/evidence/fu95-7c/observe.mjs
// 1. API: GET /api/take-on/reports as Carol (system Member role: VIEW_TRUST, no MANAGE_TRUST) -> 403
//    ProblemDetail; as Alice (owner) and Bob (admin) -> 200.
// 2. Browser: Carol opens Trust Reports; the page renders, with no take-on reports card, and her
//    browser session makes no take-on report request (the page no longer asks for one).
// Exits non-zero on any failed expectation.
import { createRequire } from "node:module";
import path from "node:path";
import { fileURLToPath } from "node:url";

const here = path.dirname(fileURLToPath(import.meta.url));
const require = createRequire(path.join(here, "../../../frontend/package.json"));
const { chromium } = require("@playwright/test");

const IDP = process.env.MOCK_IDP_URL || "http://localhost:8090";
const API = process.env.BACKEND_URL || "http://localhost:8081";
const WEB = process.env.PLAYWRIGHT_BASE_URL || "http://localhost:3001";
const USERS = {
  alice: { userId: "user_e2e_alice", orgRole: "org:owner" },
  bob: { userId: "user_e2e_bob", orgRole: "org:admin" },
  carol: { userId: "user_e2e_carol", orgRole: "org:member" },
};

let failed = 0;
function check(ok, line) {
  console.log(`${ok ? "PASS" : "FAIL"} ${line}`);
  if (!ok) failed++;
}

async function token(user) {
  const res = await fetch(`${IDP}/token`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ ...USERS[user], orgId: "org_e2e_test", orgSlug: "e2e-test-org" }),
  });
  if (!res.ok) throw new Error(`token ${user}: ${res.status}`);
  return (await res.json()).access_token;
}

for (const [user, expected] of [
  ["carol", 403],
  ["alice", 200],
  ["bob", 200],
]) {
  const res = await fetch(`${API}/api/take-on/reports`, {
    headers: { Authorization: `Bearer ${await token(user)}` },
  });
  const body = await res.text();
  check(res.status === expected, `GET /api/take-on/reports as ${user}: ${res.status} ${body.slice(0, 160)}`);
}

const browser = await chromium.launch();
try {
  const context = await browser.newContext();
  await context.addCookies([
    { name: "mock-auth-token", value: await token("carol"), domain: "localhost", path: "/" },
  ]);
  const page = await context.newPage();
  const page403 = [];
  page.on("response", (r) => {
    if (r.status() === 403) page403.push(r.url());
  });
  await page.goto(`${WEB}/org/e2e-test-org/trust-accounting/reports`);
  await page.getByTestId("trust-reports-page").waitFor({ timeout: 30_000 });
  check(true, "Carol: Trust Reports page rendered");
  check(
    (await page.getByTestId("trust-take-on-reports").count()) === 0,
    "Carol: no take-on reports card"
  );
  check(page403.length === 0, `Carol: no 403 in the browser (${page403.join(", ") || "none"})`);
  await page.screenshot({ path: path.join(here, "carol-trust-reports.png"), fullPage: true });
} finally {
  await browser.close();
}
process.exit(failed ? 1 : 0);
