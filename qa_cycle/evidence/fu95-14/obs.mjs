// FU-95-14 OBS — a report deep link without the report's own capability, observed in the browser
// (mock-auth stack on :3001). UI only: no SQL, no API writes.
//
// Carol (system Member: VIEW_TRUST, no FINANCIAL_VISIBILITY, no MANAGE_TRUST) is given a
// +Financial Visibility override by Alice through Team → Carol → Capabilities, so she passes the
// Reports gate but lacks MANAGE_TRUST, which the Section 35 data pack requires. The override is
// removed again in a `finally`.
//
//   node qa_cycle/evidence/fu95-14/obs.mjs before   # main's page.tsx: expects the crash panel
//   node qa_cycle/evidence/fu95-14/obs.mjs after    # this branch: expects the access-denied page
//
// Exits non-zero when any check fails. Output: obs-<mode>.txt and shots/obs-<mode>-*.png here.
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const DIR = path.dirname(fileURLToPath(import.meta.url));
const ROOT = path.resolve(DIR, "../../..");
const { chromium } = await import(
  path.join(ROOT, "frontend/node_modules/@playwright/test/index.mjs")
);
const FE = process.env.PLAYWRIGHT_BASE_URL ?? "http://localhost:3001";
const BASE = `${FE}/org/e2e-test-org`;
const mode = process.argv[2];
if (!["before", "after"].includes(mode)) {
  console.error("usage: node obs.mjs before|after");
  process.exit(2);
}
const SHOTS = path.join(DIR, "shots");
fs.mkdirSync(SHOTS, { recursive: true });
const out = [];
let failed = 0;
const note = (s) => {
  out.push(s);
  console.log(s);
};
const check = (id, label, pass, observed) => {
  if (!pass) failed++;
  note(`${pass ? "PASS" : "FAIL"} [${id}] ${label} :: ${observed}`);
};
const visible = (loc, timeout = 20000) =>
  loc.first().waitFor({ state: "visible", timeout }).then(
    () => true,
    () => false
  );

const DENIED = "You don't have access to Reports";
const CRASH = "Something went wrong";

note(`# FU-95-14 OBS (${mode}) — ${new Date().toISOString()} — ${FE}`);

async function signIn(browser, label) {
  const ctx = await browser.newContext({
    viewport: { width: 1280, height: 800 },
    locale: "en-ZA",
    timezoneId: "Africa/Johannesburg",
  });
  const page = await ctx.newPage();
  await page.goto(`${FE}/mock-login`);
  await page.getByLabel("Select User").selectOption({ label });
  await page.getByRole("button", { name: "Sign In", exact: true }).click();
  await page.waitForURL(/\/org\/e2e-test-org\/dashboard/, { timeout: 60000 });
  return { ctx, page };
}

/** Alice sets Carol's Financial Visibility checkbox to `want` in Team → Carol; returns its prior state. */
async function setCarolFinancialVisibility(page, want) {
  await page.goto(`${BASE}/team`);
  const open = page.getByRole("button", { name: /^Carol/ }).first();
  await open.waitFor({ timeout: 30000 });
  await open.click();
  const panel = page.getByRole("dialog", { name: "Member Detail" });
  await panel.waitFor({ timeout: 15000 });
  const box = panel.getByTestId("member-capability-FINANCIAL_VISIBILITY");
  await box.waitFor({ timeout: 15000 });
  // The panel loads the member's capabilities after it opens.
  await panel.getByText("Loading capabilities...").waitFor({ state: "hidden", timeout: 15000 });
  const before = (await box.getAttribute("data-state")) === "checked";
  if (before !== want) {
    await box.click();
    const now = (await box.getAttribute("data-state")) === "checked";
    if (now !== want) throw new Error(`checkbox did not toggle (still ${now})`);
  }
  await panel.getByRole("button", { name: "Save", exact: true }).click();
  await panel.waitFor({ state: "hidden", timeout: 15000 });
  return before;
}

const browser = await chromium.launch();
let alice;
let carolHadFv = null;
try {
  alice = await signIn(browser, "Alice (Owner)");
  carolHadFv = await setCarolFinancialVisibility(alice.page, true);
  note(`setup: Carol's Financial Visibility was ${carolHadFv ? "on" : "off"}; now on (override)`);

  const carol = await signIn(browser, "Carol (Member)");
  const cp = carol.page;

  // 1. Carol opens the Section 35 deep link.
  const s35 = await cp.goto(`${BASE}/reports/section-35-data-pack`);
  const deniedHeading = cp.getByRole("heading", { name: DENIED });
  const crash = cp.getByText(CRASH);
  const sawDenied = await visible(deniedHeading, mode === "after" ? 20000 : 8000);
  const sawCrash = await visible(crash, mode === "before" ? 20000 : 3000);
  await cp.screenshot({ path: path.join(SHOTS, `obs-${mode}-1-carol-section-35.png`) });
  const h1 = (await cp.getByRole("heading", { level: 1 }).allTextContents()).join(" | ");
  note(`carol /reports/section-35-data-pack: HTTP ${s35?.status()}; h1=[${h1}]`);
  if (mode === "after") {
    check("S35-DENIED", "Carol sees the access-denied page", sawDenied, `heading "${DENIED}" ${sawDenied ? "shown" : "absent"}`);
    check("S35-NO-CRASH", "no crash panel", !sawCrash, `"${CRASH}" ${sawCrash ? "shown" : "absent"}`);
    const back = cp.getByRole("link", { name: /dashboard/i });
    const href = (await visible(back, 3000)) ? await back.first().getAttribute("href") : null;
    check("S35-CTA", "the page links back to the dashboard", href === "/org/e2e-test-org/dashboard", `href=${href}`);
    check("S35-NO-RUNNER", "no Run Report button", !(await visible(cp.getByRole("button", { name: "Run Report" }), 2000)), "absent expected");
  } else {
    check("S35-CRASH", "main: Carol gets the crash panel (the bug)", sawCrash, `"${CRASH}" ${sawCrash ? "shown" : "absent"}`);
    check("S35-NOT-DENIED", "main: no access-denied page", !sawDenied, `heading ${sawDenied ? "shown" : "absent"}`);
  }

  // 2. Carol opens a report she can run (VIEW_TRUST only).
  await cp.goto(`${BASE}/reports/trust-receipts-payments`);
  const runBtn = cp.getByRole("button", { name: "Run Report", exact: true });
  const canRun = await visible(runBtn);
  const h1b = (await cp.getByRole("heading", { level: 1 }).allTextContents()).join(" | ");
  await cp.screenshot({ path: path.join(SHOTS, `obs-${mode}-2-carol-receipts-payments.png`) });
  check("RP-RUNS", "Carol's allowed report renders the runner", canRun && !h1b.includes("access"), `h1=[${h1b}], Run Report ${canRun ? "shown" : "absent"}`);
  if (canRun) {
    // The last 90 SA days to today: the legal-lifecycle chain's trust activity falls inside it.
    const today = new Intl.DateTimeFormat("en-CA", { timeZone: "Africa/Johannesburg" }).format(new Date());
    const from = new Date(Date.parse(today) - 90 * 86400000).toISOString().slice(0, 10);
    await cp.getByLabel("From Date").fill(from);
    await cp.getByLabel("To Date").fill(today);
    await runBtn.click();
    // A result is the data table (a column header) or the explicit no-data line, never the form alone.
    const table = cp.getByRole("columnheader");
    const noData = cp.getByText("No data found for the selected parameters.");
    const ran = await visible(table.or(noData), 30000);
    const headers = ran ? (await table.allTextContents()).slice(0, 6).join(" | ") : "";
    const rows = ran ? (await cp.getByRole("row").count()) - 1 : 0;
    await cp.screenshot({ path: path.join(SHOTS, `obs-${mode}-3-carol-receipts-payments-run.png`) });
    check("RP-RAN", "Carol runs it (" + from + ".." + today + ") and gets a result", ran && !(await visible(crash, 1000)), ran ? (headers ? `table: ${rows} row(s); columns ${headers}` : "no-data line") : "no result");
  }
  await carol.ctx.close();

  // 3. Alice opens the Section 35 deep link.
  const ap = alice.page;
  await ap.goto(`${BASE}/reports/section-35-data-pack`);
  const aRun = await visible(ap.getByRole("button", { name: "Run Report", exact: true }));
  const h1c = (await ap.getByRole("heading", { level: 1 }).allTextContents()).join(" | ");
  await ap.screenshot({ path: path.join(SHOTS, `obs-${mode}-4-alice-section-35.png`) });
  check("S35-ALICE", "Alice (owner) gets the Section 35 runner", aRun && !(await visible(ap.getByRole("heading", { name: DENIED }), 1000)), `h1=[${h1c}], Run Report ${aRun ? "shown" : "absent"}`);
} catch (error) {
  failed++;
  note(`FAIL [SCRIPT] ${error?.stack ?? error}`);
} finally {
  if (alice && carolHadFv === false) {
    try {
      await setCarolFinancialVisibility(alice.page, false);
      // Read back: re-open the panel and confirm the checkbox is off.
      const stillOn = await setCarolFinancialVisibility(alice.page, false);
      check("RESTORE", "Carol's Financial Visibility override removed", stillOn === false, `read back ${stillOn ? "on" : "off"}`);
    } catch (error) {
      failed++;
      note(`FAIL [RESTORE] ${error?.stack ?? error}`);
    }
  }
  await browser.close();
}

note(`# ${failed === 0 ? "ALL PASS" : `${failed} FAILED`}`);
fs.writeFileSync(path.join(DIR, `obs-${mode}.txt`), out.join("\n") + "\n");
process.exit(failed === 0 ? 0 : 1);
