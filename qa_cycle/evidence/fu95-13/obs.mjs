// FU-95-13 OBS — the take-on report CSV, produced and downloaded through the app (mock-auth stack, :3001).
//
// Precondition: on a FRESH e2e stack, the take-on capstone spec has run steps 0–7 unmodified
// (accounts G / I3 / I4, clients, matters, the trust position validated, Alice's sign-off), with
// TAKE_ON_EVIDENCE_DIR=<dir>, so <dir>/state.json names the trust batch:
//   cd frontend && TAKE_ON_EVIDENCE_DIR=<dir> PLAYWRIGHT_BASE_URL=http://localhost:3001 \
//     pnpm exec playwright test --config e2e/playwright.legal-lifecycle.config.ts --project take-on --grep " [0-7] · "
//
// Then this script, in the browser only (no SQL, no direct API calls):
//   1. Alice renames G to a crafted name on Settings → Fees → Trust accounting (Edit account);
//   2. Bob commits the signed-off trust batch on its Results step and downloads the CSV there;
//   3. Alice downloads the same CSV from Trust → Reports (take-on reports card);
//   4. the raw first lines are recorded and checked; finally Alice renames G back.
// The report snapshot keeps the account name as at the commit, so the rename comes before it.
//
//   node qa_cycle/evidence/fu95-13/obs.mjs before <dir>   # stack whose backend is main's renderer
//   node qa_cycle/evidence/fu95-13/obs.mjs after  <dir>   # stack built from this branch
//
// Exits non-zero when any check fails. Output: obs-<mode>.txt, raw/<mode>-*.csv, shots/ here.
import fs from "node:fs";
import path from "node:path";
import crypto from "node:crypto";
import { execFileSync } from "node:child_process";
import { fileURLToPath } from "node:url";

const DIR = path.dirname(fileURLToPath(import.meta.url));
const ROOT = path.resolve(DIR, "../../..");
// Playwright from this checkout's frontend; a worktree without node_modules falls back to the
// main checkout that owns it (git common dir's parent).
const local = path.join(ROOT, "frontend/node_modules/@playwright/test/index.mjs");
const shared = path.join(
  path.dirname(
    execFileSync("git", ["-C", ROOT, "rev-parse", "--path-format=absolute", "--git-common-dir"])
      .toString()
      .trim()
  ),
  "frontend/node_modules/@playwright/test/index.mjs"
);
const { chromium } = await import(fs.existsSync(local) ? local : shared);

const FE = process.env.PLAYWRIGHT_BASE_URL ?? "http://localhost:3001";
const BASE = `${FE}/org/e2e-test-org`;
const [mode, runDir] = process.argv.slice(2);
if (!["before", "after"].includes(mode) || !runDir) {
  console.error("usage: node obs.mjs before|after <take-on evidence dir>");
  process.exit(2);
}
const RAW = path.join(DIR, "raw");
const SHOTS = path.join(DIR, "shots");
fs.mkdirSync(RAW, { recursive: true });
fs.mkdirSync(SHOTS, { recursive: true });

// The take-on spec's G (frontend/e2e/tests/legal-lifecycle/take-on.spec.ts)
const G = { name: "Take-on Trust Banking Account", number: "6570001" };
const CRAFTED = 'x,=HYPERLINK("http://evil","click")';
const COLUMNS = "Section,Group,Client,Matter,Reference,Date,Amount";
const FORMULA = /^[=+\-@\t\r]/;
const PLAIN_NUMBER = /^-?\d+(\.\d+)?$/;
const label = (name) => `${name} · ••••${G.number.slice(-4)}`;

const out = [];
let failed = 0;
const note = (s) => {
  out.push(s);
  console.log(s);
};
const check = (id, what, pass, observed) => {
  if (!pass) failed++;
  note(`${pass ? "PASS" : "FAIL"} [${id}] ${what} :: ${observed}`);
};

/**
 * RFC 4180 reader; strict: text after a closing quote is an error, else joined (as a spreadsheet
 * reads it). Also returns the first physical line of every record (the lines that start a row).
 */
function parse(csv, strict) {
  const records = [];
  const rowLines = [];
  let record = [];
  let field = "";
  let fieldStart = true;
  let recordStart = 0;
  const endRecord = (next) => {
    const nl = csv.indexOf("\n", recordStart);
    rowLines.push(csv.slice(recordStart, nl < 0 ? csv.length : nl));
    recordStart = next;
  };
  for (let i = 0; i < csv.length; i++) {
    const c = csv[i];
    if (fieldStart && c === '"') {
      i++;
      for (;;) {
        if (i >= csv.length) throw new Error("unterminated quoted field");
        if (csv[i] === '"') {
          if (csv[i + 1] === '"') {
            field += '"';
            i += 2;
            continue;
          }
          break;
        }
        field += csv[i++];
      }
      const next = csv[i + 1];
      if (strict && next !== undefined && next !== "," && next !== "\n" && next !== "\r") {
        throw new Error(`text after a closing quote at offset ${i + 1}`);
      }
      fieldStart = false;
      continue;
    }
    if (c === ",") {
      record.push(field);
      field = "";
      fieldStart = true;
    } else if (c === "\n" || c === "\r") {
      if (c === "\r" && csv[i + 1] === "\n") i++;
      record.push(field);
      records.push(record);
      endRecord(i + 1);
      record = [];
      field = "";
      fieldStart = true;
    } else {
      field += c;
      fieldStart = false;
    }
  }
  if (!fieldStart || field || record.length) {
    record.push(field);
    records.push(record);
    endRecord(csv.length);
  }
  return { records, rowLines };
}

const MONTH = new Intl.DateTimeFormat("en", { month: "long", timeZone: "UTC" });
const longDate = (iso) => {
  const [y, m, d] = iso.split("-").map(Number);
  return `${d} ${MONTH.format(new Date(Date.UTC(y, m - 1, d)))} ${y}`;
};

const state = JSON.parse(fs.readFileSync(path.join(runDir, "state.json"), "utf8"));
const batchId = state.trustBatch;
const cLong = longDate(state.dates.c);
note(`# FU-95-13 OBS (${mode}) — ${new Date().toISOString()} — ${FE} — trust batch ${batchId}, C = ${cLong}`);

async function signIn(browser, user) {
  const ctx = await browser.newContext({
    viewport: { width: 1280, height: 900 },
    locale: "en-ZA",
    timezoneId: "Africa/Johannesburg",
    acceptDownloads: true,
  });
  const page = await ctx.newPage();
  await page.goto(`${FE}/mock-login`);
  await page.getByLabel("Select User").selectOption({ label: user });
  await page.getByRole("button", { name: "Sign In", exact: true }).click();
  await page.waitForURL(/\/org\/e2e-test-org\/dashboard/, { timeout: 60000 });
  return page;
}

/** Settings → Fees → Trust accounting → Edit {from} → Account Name = {to} → Save. */
async function renameG(page, from, to) {
  await page.goto(`${BASE}/settings/fees?tab=trust-accounting`);
  await page.getByTestId("trust-accounts-section").waitFor({ timeout: 60000 });
  await page.getByRole("button", { name: `Edit ${label(from)}`, exact: true }).click();
  const dialog = page.getByTestId("edit-trust-account-dialog");
  await dialog.waitFor();
  const save = dialog.getByTestId("edit-trust-account-save");
  // the form unlocks once the full account number has been read
  await page.waitForFunction(
    () => !document.querySelector('[data-testid="edit-trust-account-save"]')?.disabled,
    null,
    { timeout: 30000 }
  );
  const name = dialog.getByLabel("Account Name", { exact: true });
  await name.fill(to);
  await save.click();
  await dialog.waitFor({ state: "hidden", timeout: 20000 });
  await page.reload();
  await page
    .getByTestId("trust-accounts-section")
    .getByRole("button", { name: `Edit ${label(to)}`, exact: true })
    .waitFor({ timeout: 30000 });
}

async function download(page, button, name) {
  const [dl] = await Promise.all([page.waitForEvent("download", { timeout: 60000 }), button.click()]);
  const file = path.join(RAW, `${mode}-${name}.csv`);
  await dl.saveAs(file);
  const bytes = fs.readFileSync(file);
  const text = bytes.toString("utf8");
  note(`--- ${name}: raw first lines of the downloaded ${dl.suggestedFilename()} (${bytes.length} bytes) ---`);
  text
    .split("\n")
    .slice(0, 6)
    .forEach((l, i) => note(`  ${i + 1}| ${JSON.stringify(l)}`));
  return { text, sha256: crypto.createHash("sha256").update(bytes).digest("hex") };
}

const browser = await chromium.launch();
let alice;
let renamed = false;
try {
  alice = await signIn(browser, "Alice (Owner)");
  const bob = await signIn(browser, "Bob (Admin)");

  // 1. Alice gives G the crafted name
  await renameG(alice, G.name, CRAFTED);
  renamed = true;
  note(`Alice renamed "${G.name}" to ${JSON.stringify(CRAFTED)} (Edit account dialog, saved, list re-read)`);

  // 2. Bob commits the signed-off batch on its Results step
  await bob.goto(`${BASE}/settings/matters?tab=take-on&batch=${batchId}`);
  await bob.getByTestId("take-on-wizard").waitFor({ timeout: 60000 });
  const signed = (await bob.getByTestId("take-on-signoff-status").textContent({ timeout: 60000 })) ?? "";
  check("S1", "the batch is signed off by Alice", /Signed off by Alice Owner/.test(signed), signed.trim());
  await bob.getByTestId("take-on-commit").click();
  await bob.getByTestId("take-on-commit-dialog").waitFor();
  note(`commit dialog trust sentence: ${JSON.stringify(await bob.getByTestId("take-on-commit-trust").textContent())}`);
  await bob.getByTestId("take-on-commit-confirm").click();
  await bob.getByTestId("take-on-result-cards").waitFor({ timeout: 240000 });
  const csvButton = bob.getByTestId("take-on-report-downloads").getByTestId("take-on-report-download-csv");
  await csvButton.waitFor({ timeout: 90000 });
  const results = await download(bob, csvButton, "results-step");
  await bob.screenshot({ path: path.join(SHOTS, `obs-${mode}-results.png`), fullPage: true });

  // 3. Alice downloads it from Trust → Reports
  await alice.goto(`${BASE}/trust-accounting/reports`);
  await alice.getByTestId("trust-take-on-reports").waitFor({ timeout: 60000 });
  const item = alice.locator('[data-testid^="trust-take-on-report-"]').filter({ hasText: CRAFTED });
  await item.first().waitFor({ timeout: 30000 });
  const card = await download(alice, item.first().getByTestId("take-on-report-download-csv"), "reports-card");
  await alice.screenshot({ path: path.join(SHOTS, `obs-${mode}-reports.png`), fullPage: true });
  check("D1", "Reports card CSV = Results step CSV (same stored file)", card.sha256 === results.sha256, `${card.sha256} / ${results.sha256}`);

  // 4. The checks, on the downloaded bytes
  const csv = results.text;
  const lines = csv.split("\n");
  const expectedTitle = `# Trust take-on report — ${CRAFTED} at ${cLong}`;
  const { records: loose, rowLines } = parse(csv, false);
  const formulaRows = rowLines.filter((l) => FORMULA.test(l));
  check("X1", "no line that starts a row starts a formula", formulaRows.length === 0, JSON.stringify(formulaRows));
  const formulaCells = loose.flat().filter((c) => FORMULA.test(c) && !PLAIN_NUMBER.test(c));
  check("X2", "no cell (as a spreadsheet splits it) starts a formula", formulaCells.length === 0, JSON.stringify(formulaCells));
  let strict = null;
  try {
    strict = parse(csv, true).records;
  } catch (e) {
    check("X3", "the file is well-formed CSV", false, e.message);
  }
  if (strict) {
    check(
      "X3",
      "the title is the first record: one cell, the expected text",
      strict[0].length === 1 && strict[0][0] === expectedTitle,
      JSON.stringify(strict[0])
    );
    const refs = strict.filter((r) => r[0] === "CREDITOR" && r.length === 7).map((r) => r[4]);
    check(
      "X4",
      "the creditor rows' Reference cell is the account name, one whole cell",
      refs.length > 0 && refs.includes(CRAFTED),
      JSON.stringify([...new Set(refs)])
    );
  }
  check("X5", "line 1 is the title, on one line", lines[0].includes("Trust take-on report") && lines[0].endsWith(`at ${cLong}"`), JSON.stringify(lines[0]));
  check("X6", "line 2 is the generated line", lines[1].startsWith("# Generated "), JSON.stringify(lines[1]));
  check("X7", "line 3 is the column header", lines[2] === COLUMNS, JSON.stringify(lines[2]));
} catch (e) {
  failed++;
  note(`FAIL [run] ${e.stack ?? e}`);
} finally {
  if (renamed && alice) {
    try {
      await renameG(alice, CRAFTED, G.name);
      note(`finally: Alice renamed G back to "${G.name}"`);
    } catch (e) {
      failed++;
      note(`FAIL [restore] renaming G back: ${e.message}`);
    }
  }
  await browser.close();
}

note(`# result: ${failed === 0 ? "ALL PASS" : `${failed} FAILED`}`);
fs.writeFileSync(path.join(DIR, `obs-${mode}.txt`), out.join("\n") + "\n");
process.exit(failed === 0 ? 0 : 1);
