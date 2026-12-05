// FU-95-12 OBS — a report CSV downloaded through the app's own export path (mock-auth stack, :3001).
// Alice signs in, runs the Fee Note Aging report on its page and clicks "Export CSV" twice:
//   1. clean   — the parameters the form sends, unchanged;
//   2. crafted — the same click, with the export server action's parameters extended in flight
//                (Playwright request interception of the browser's POST to the Next.js server
//                action) by free-text query parameters, as a crafted export link would carry them.
// The browser download is read and its raw first lines recorded. No SQL, no direct API calls.
//
//   node qa_cycle/evidence/fu95-12/obs.mjs before   # against a stack whose backend is main's
//   node qa_cycle/evidence/fu95-12/obs.mjs after    # against a fresh stack built from this branch
//
// Exits non-zero when any check fails. Output: obs-<mode>.txt, raw/<mode>-*.csv, shots/ here.
import fs from "node:fs";
import path from "node:path";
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
const SLUG = "invoice-aging";
const mode = process.argv[2];
if (!["before", "after"].includes(mode)) {
  console.error("usage: node obs.mjs before|after");
  process.exit(2);
}
const RAW = path.join(DIR, "raw");
const SHOTS = path.join(DIR, "shots");
fs.mkdirSync(RAW, { recursive: true });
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

// The crafted parameters (a crafted export link's free-text query parameters)
const CRAFTED = {
  note: 'a,=HYPERLINK("http://evil","click")\n=1+1',
  memo: "@SUM(1+1),+1+1",
};
const FORMULA = /^[=+\-@\t\r]/;

/** RFC 4180 reader; strict: text after a closing quote is an error, else joined (spreadsheet). */
function parse(csv, strict) {
  const records = [];
  let record = [];
  let field = "";
  let fieldStart = true;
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
  }
  return records;
}

const today = new Intl.DateTimeFormat("en-CA", { timeZone: "Africa/Johannesburg" }).format(
  new Date()
);
note(`# FU-95-12 OBS (${mode}) — ${new Date().toISOString()} — ${FE} — report ${SLUG} asOfDate=${today}`);

const browser = await chromium.launch();
try {
  const ctx = await browser.newContext({
    viewport: { width: 1280, height: 900 },
    locale: "en-ZA",
    timezoneId: "Africa/Johannesburg",
    acceptDownloads: true,
  });
  const page = await ctx.newPage();

  await page.goto(`${FE}/mock-login`);
  await page.getByLabel("Select User").selectOption({ label: "Alice (Owner)" });
  await page.getByRole("button", { name: "Sign In", exact: true }).click();
  await page.waitForURL(/\/org\/e2e-test-org\/dashboard/, { timeout: 60000 });

  await page.goto(`${FE}/org/e2e-test-org/reports/${SLUG}`);
  const dateInputs = page.locator("#param-asOfDate");
  await dateInputs.first().waitFor({ state: "attached" });
  const visibility = await dateInputs.evaluateAll((els) =>
    els.map((e) => e.getClientRects().length > 0)
  );
  note(`#param-asOfDate inputs on the page (visible?): ${JSON.stringify(visibility)}`);
  await page.locator("#param-asOfDate:visible").fill(today);
  await page.getByRole("button", { name: "Run Report", exact: true }).click();
  const exportCsv = page.getByRole("button", { name: "Export CSV", exact: true });
  await exportCsv.waitFor();
  await page.waitForFunction(
    () =>
      [...document.querySelectorAll("button")].some(
        (b) => b.textContent?.trim() === "Export CSV" && !b.disabled
      ),
    null,
    { timeout: 30000 }
  );

  // The export server action is POSTed by the browser as [slug, parameters]; when armed, the
  // crafted parameters are added to it in flight.
  let armed = false;
  let rewritten = 0;
  await page.route(`**/org/e2e-test-org/reports/${SLUG}*`, async (route) => {
    const req = route.request();
    if (!armed || req.method() !== "POST" || !req.headers()["next-action"]) {
      return route.continue();
    }
    const args = JSON.parse(req.postData() ?? "null");
    if (!Array.isArray(args) || args.length !== 2 || args[0] !== SLUG) {
      return route.continue();
    }
    args[1] = { ...args[1], ...CRAFTED };
    rewritten++;
    note(`server-action args sent: ${JSON.stringify(args)}`);
    return route.continue({ postData: JSON.stringify(args) });
  });

  const download = async (label) => {
    const [dl] = await Promise.all([page.waitForEvent("download"), exportCsv.click()]);
    const file = path.join(RAW, `${mode}-${label}.csv`);
    await dl.saveAs(file);
    const text = fs.readFileSync(file, "utf8");
    note(`--- ${label}: raw first lines of the downloaded ${dl.suggestedFilename()} ---`);
    text
      .split("\n")
      .slice(0, 6)
      .forEach((l, i) => note(`  ${i + 1}| ${JSON.stringify(l)}`));
    return text;
  };

  const clean = await download("clean");
  const cleanLines = clean.split("\n");
  check("C1", "clean: the name line", cleanLines[0] === "# Fee Note Aging Report", cleanLines[0]);
  check(
    "C2",
    "clean: the single-parameter line is unchanged",
    cleanLines[2] === `# Parameters: asOfDate=${today}`,
    cleanLines[2]
  );

  armed = true;
  const crafted = await download("crafted");
  armed = false;
  check("X0", "the export request carried the crafted parameters", rewritten === 1, `${rewritten}`);
  const lines = crafted.split("\n");
  const formulaLines = lines.filter((l) => FORMULA.test(l));
  check("X1", "no physical line starts a formula", formulaLines.length === 0, JSON.stringify(formulaLines));
  const cells = parse(crafted, false).flat();
  // A plain number ("-3", "-120.50") is a number, not a formula (G89-F49)
  const formulaCells = cells.filter((c) => FORMULA.test(c) && !/^-?\d+(\.\d+)?$/.test(c));
  check(
    "X2",
    "no cell (as a spreadsheet splits it) starts a formula",
    formulaCells.length === 0,
    JSON.stringify(formulaCells)
  );
  let strict = null;
  try {
    strict = parse(crafted, true);
  } catch (e) {
    check("X3", "the file is well-formed CSV", false, e.message);
  }
  if (strict) {
    const params = strict.filter((r) => r[0].startsWith("# Parameters:"));
    const expected =
      `# Parameters: asOfDate=${today}, note=a,=HYPERLINK("http://evil","click") =1+1,` +
      ` memo=@SUM(1+1),+1+1`;
    check(
      "X3",
      "the Parameters metadata is one record of one cell",
      params.length === 1 && params[0].length === 1 && params[0][0] === expected,
      JSON.stringify(params)
    );
    check(
      "X4",
      "the crafted file has as many lines as the clean one (no planted row)",
      lines.length === cleanLines.length,
      `${lines.length} vs ${cleanLines.length}`
    );
  }
  check("X5", "the name line is unchanged", lines[0] === "# Fee Note Aging Report", lines[0]);
  await page.screenshot({ path: path.join(SHOTS, `obs-${mode}.png`) });
} catch (e) {
  failed++;
  note(`FAIL [run] ${e.stack ?? e}`);
} finally {
  await browser.close();
}

note(`# result: ${failed === 0 ? "ALL PASS" : `${failed} FAILED`}`);
fs.writeFileSync(path.join(DIR, `obs-${mode}.txt`), out.join("\n") + "\n");
process.exit(failed === 0 ? 0 : 1);
