// FU-95-7b observation on the e2e stack (http://localhost:3001, backend :8081, mock IDP :8090).
// Run from the repo root after the legal-lifecycle suite has seeded the firm's trust account:
//   node qa_cycle/evidence/fu95-7b/observe.mjs
// Alice (owner) runs the Section 35 pack and the investment register on the report screen, exports
// the CSV and the PDF through the UI and saves them here; Carol (member) is checked through the UI
// and the API. Exits non-zero on any failed check.
import { createRequire } from "node:module";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const here = path.dirname(fileURLToPath(import.meta.url));
const repo = path.resolve(here, "../../..");
const require = createRequire(path.join(repo, "frontend", "package.json"));
const { chromium } = require("@playwright/test");

const BASE = "http://localhost:3001/org/e2e-test-org";
const BACKEND = "http://localhost:8081";
const IDP = "http://localhost:8090";
const TRUST_ACCOUNT = "Mathebula & Partners Trust Account";
const NOTICE =
  "CONFIDENTIAL — contains full trust bank and investment account numbers. Share only with the firm's trust auditor.";
const USERS = {
  alice: { userId: "user_e2e_alice", orgRole: "org:owner" },
  carol: { userId: "user_e2e_carol", orgRole: "org:member" },
};

const results = [];
function check(name, ok, detail = "") {
  results.push(`${ok ? "PASS" : "FAIL"} ${name}${detail ? ` — ${detail}` : ""}`);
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

async function pageAs(browser, user) {
  const context = await browser.newContext({ acceptDownloads: true, viewport: { width: 1400, height: 1000 } });
  await context.addCookies([
    { name: "mock-auth-token", value: await token(user), domain: "localhost", path: "/", sameSite: "Lax" },
  ]);
  return context.newPage();
}

const today = new Date().toISOString().slice(0, 10);

async function runReport(page, slug, heading, withYearEnd) {
  await page.goto(`${BASE}/trust-accounting/reports`);
  await page.getByTestId("trust-reports-page").waitFor({ timeout: 30_000 });
  await page.getByTestId(`report-card-${slug}`).click();
  await page.getByRole("heading", { level: 1, name: heading }).waitFor({ timeout: 30_000 });
  await page.getByRole("combobox", { name: /Trust Account/ }).click();
  await page.getByRole("option", { name: new RegExp(TRUST_ACCOUNT) }).first().click();
  if (withYearEnd) await page.getByLabel(/Financial Year End/).fill(today);
  await page.getByRole("button", { name: "Run Report" }).click();
  await page.getByRole("button", { name: "Export CSV" }).waitFor({ timeout: 30_000 });
}

async function download(page, button, file) {
  const [dl] = await Promise.all([
    page.waitForEvent("download", { timeout: 60_000 }),
    page.getByRole("button", { name: button }).click(),
  ]);
  const to = path.join(here, file);
  await dl.saveAs(to);
  return to;
}

const browser = await chromium.launch();
try {
  // --- Alice (owner): Section 35 pack -------------------------------------------------------
  const alice = await pageAs(browser, "alice");
  await runReport(alice, "section-35-data-pack", /Section 35/, true);
  const notice = alice.getByTestId("report-confidential-notice");
  await notice.waitFor({ timeout: 15_000 });
  check("Alice: Section 35 on screen shows the notice", (await notice.textContent()) === NOTICE);
  await alice.screenshot({ path: path.join(here, "alice-section-35-screen.png") });
  const s35Csv = await download(alice, "Export CSV", "alice-section-35.csv");
  const s35First = fs.readFileSync(s35Csv, "utf8").split("\n")[0];
  check("Alice: Section 35 CSV first line is the notice", s35First === `# ${NOTICE}`, s35First);
  await download(alice, "Export PDF", "alice-section-35.pdf");
  check("Alice: Section 35 PDF downloaded", fs.statSync(path.join(here, "alice-section-35.pdf")).size > 1000);

  // --- Alice: investment register ------------------------------------------------------------
  await runReport(alice, "investment-register", /Investment Register/, false);
  await alice.getByTestId("report-confidential-notice").waitFor({ timeout: 15_000 });
  check("Alice: investment register on screen shows the notice", true);
  await alice.screenshot({ path: path.join(here, "alice-investment-register-screen.png") });
  const regCsv = await download(alice, "Export CSV", "alice-investment-register.csv");
  const regFirst = fs.readFileSync(regCsv, "utf8").split("\n")[0];
  check("Alice: investment register CSV first line is the notice", regFirst === `# ${NOTICE}`, regFirst);
  await download(alice, "Export PDF", "alice-investment-register.pdf");

  // --- Alice: another trust report is not marked --------------------------------------------
  await alice.goto(`${BASE}/reports/trust-position`);
  await alice.getByRole("heading", { level: 1 }).waitFor({ timeout: 30_000 });
  await alice.getByLabel(/As of Date|As at/i).first().fill(today);
  await alice.getByRole("button", { name: "Run Report" }).click();
  await alice.getByRole("button", { name: "Export CSV" }).waitFor({ timeout: 30_000 });
  await alice.getByRole("table").first().waitFor({ timeout: 30_000 });
  check(
    "Alice: trust position shows no notice",
    (await alice.getByTestId("report-confidential-notice").count()) === 0
  );

  // --- Carol (member) ------------------------------------------------------------------------
  const carolToken = await token("carol");
  const caps = await (
    await fetch(`${BACKEND}/api/me/capabilities`, { headers: { Authorization: `Bearer ${carolToken}` } })
  ).text();
  check("Carol: capabilities read", true, caps.slice(0, 300));
  const carol = await pageAs(browser, "carol");
  await carol.goto(`${BASE}/trust-accounting/reports`);
  await carol.waitForLoadState("networkidle");
  await carol.screenshot({ path: path.join(here, "carol-trust-reports.png") });
  check(
    "Carol: no Section 35 card on the Trust Reports page",
    (await carol.getByTestId("report-card-section-35-data-pack").count()) === 0
  );
  for (const [slug, qs] of [
    ["section-35-data-pack", `financial_year_end=${today}`],
    ["investment-register", ""],
  ]) {
    const res = await fetch(`${BACKEND}/api/report-definitions/${slug}/export/csv?${qs}`, {
      headers: { Authorization: `Bearer ${carolToken}` },
    });
    const body = await res.text();
    check(`Carol: ${slug} CSV refused`, res.status === 403, `${res.status} ${body.slice(0, 220)}`);
  }
} finally {
  await browser.close();
}

const out = results.join("\n");
fs.writeFileSync(path.join(here, "observe-result.txt"), out + "\n");
console.log(out);
process.exit(results.some((r) => r.startsWith("FAIL")) ? 1 : 0);
