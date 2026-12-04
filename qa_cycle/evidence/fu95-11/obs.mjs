// FU-95-11 OBS — the firm Statements tab, observed in the browser (mock-auth stack on :3001).
// UI only: Alice generates a Statement of Account from the matter's Statements tab, then the new
// row's "Trust balance held" cell is read and screenshotted. No SQL, no API writes.
//
//   node qa_cycle/evidence/fu95-11/obs.mjs two   # after the two-accounts suite (Mlambo, 2 accounts)
//   node qa_cycle/evidence/fu95-11/obs.mjs one   # after the legal-lifecycle suite (Moroka, 1 account)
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
if (!["one", "two"].includes(mode)) {
  console.error("usage: node obs.mjs one|two");
  process.exit(2);
}
const SHOTS = path.join(DIR, "shots");
fs.mkdirSync(SHOTS, { recursive: true });
const out = [];
let failed = 0;
const note = (s) => { out.push(s); console.log(s); };
const check = (id, label, pass, observed) => {
  if (!pass) failed++;
  note(`${pass ? "PASS" : "FAIL"} [${id}] ${label} :: ${observed}`);
};
const norm = (s) => s.replace(/[\s  ]+/g, " ").trim();
// The rand amount printed after `label` ("R 1 500,00" / "R1 500,00"), as "R 1 500,00"
const amountAfter = (text, label) => {
  const m = norm(text).match(new RegExp(`${label}:? ?R ?(\\d{1,3}(?: \\d{3})*,\\d{2})`));
  return m ? `R ${m[1]}` : null;
};

// SA calendar: two = the previous month (the two-accounts fixture's month M); one = 90 days back
// to today (the legal-lifecycle chain's span).
const today = new Intl.DateTimeFormat("en-CA", { timeZone: "Africa/Johannesburg" }).format(new Date());
const [y, m] = today.split("-").map(Number);
const iso = (d) => d.toISOString().slice(0, 10);
const period =
  mode === "two"
    ? { start: iso(new Date(Date.UTC(y, m - 2, 1))), end: iso(new Date(Date.UTC(y, m - 1, 0))) }
    : { start: iso(new Date(Date.parse(today) - 90 * 86400000)), end: today };
const MATTER = mode === "two" ? /^Mlambo — property transfer/ : /^Estate Late Peter Moroka/;

note(`# FU-95-11 OBS (${mode}) — ${new Date().toISOString()} — ${FE} — period ${period.start}..${period.end}`);

const browser = await chromium.launch();
try {
  const ctx = await browser.newContext({
    viewport: { width: 1280, height: 800 },
    locale: "en-ZA",
    timezoneId: "Africa/Johannesburg",
  });
  const page = await ctx.newPage();
  const shot = (n) => page.screenshot({ path: path.join(SHOTS, `obs-${mode}-${n}.png`) });

  await page.goto(`${FE}/mock-login`);
  await page.getByLabel("Select User").selectOption({ label: "Alice (Owner)" });
  await page.getByRole("button", { name: "Sign In", exact: true }).click();
  await page.waitForURL(/\/org\/e2e-test-org\/dashboard/, { timeout: 60000 });

  // The matter, from the Matters list (active first, then Closed)
  await page.goto(`${BASE}/matters`);
  let link = page.getByRole("link", { name: MATTER }).first();
  if (!(await link.waitFor({ timeout: 15000 }).then(() => true, () => false))) {
    await page.getByTestId("project-status-filter").getByRole("link", { name: "Closed" }).click();
    link = page.getByRole("link", { name: MATTER }).first();
    await link.waitFor({ timeout: 15000 });
  }
  const matterName = norm(await link.innerText());
  await link.click();
  await page.waitForURL(/\/matters\/[0-9a-f-]{36}/, { timeout: 30000 });
  note(`matter: ${matterName} (${page.url().replace(FE, "")})`);

  // Finance → Statements
  const group = page.getByTestId("tab-group-finance").filter({ visible: true });
  const item = page.getByTestId("tab-item-statements").filter({ visible: true });
  await group.waitFor({ timeout: 30000 });
  for (let i = 0; i < 3 && !(await item.isVisible()); i++) {
    await group.click();
    await item.waitFor({ timeout: 2000 }).catch(() => {});
  }
  await item.click();
  const tab = page.getByTestId("project-statements-tab");
  await tab.waitFor({ timeout: 30000 });
  await tab.getByText(/Loading statements/).waitFor({ state: "hidden", timeout: 30000 });
  const before = await tab.locator('[data-testid^="statement-row-"]').evaluateAll((els) =>
    els.map((e) => e.getAttribute("data-testid"))
  );

  // Generate from the tab
  await tab.getByTestId("open-generate-statement-btn").click();
  const dialog = page.getByTestId("statement-of-account-dialog");
  await dialog.waitFor({ timeout: 15000 });
  await dialog.getByTestId("statement-period-start-input").fill(period.start);
  await dialog.getByTestId("statement-period-end-input").fill(period.end);
  await dialog.getByTestId("statement-generate-btn").click();
  await dialog.getByTestId("statement-download-btn").waitFor({ timeout: 60000 });
  const preview = dialog
    .getByTestId("statement-preview-container")
    .frameLocator('iframe[title="Document Preview"]')
    .locator("body");
  await preview.getByText("Statement of Account").first().waitFor({ timeout: 30000 });
  const doc = norm(await preview.textContent());
  for (const label of ["Total held in trust, all accounts", "Of the total held in trust", "Trust balance held"]) {
    const at = doc.indexOf(label);
    note(`document text: ${at < 0 ? `no "${label}"` : `"${doc.slice(at, at + label.length + 22)}"`}`);
  }
  await shot("1-preview");
  await dialog.getByRole("button", { name: "Close", exact: true }).first().click();
  await dialog.waitFor({ state: "hidden", timeout: 15000 });

  // The new row
  const rows = tab.locator('[data-testid^="statement-row-"]');
  let newIds = [];
  for (let i = 0; i < 30 && newIds.length === 0; i++) {
    const ids = await rows.evaluateAll((els) => els.map((e) => e.getAttribute("data-testid")));
    newIds = ids.filter((id) => !before.includes(id));
    if (newIds.length === 0) await page.waitForTimeout(500);
  }
  check("row", "a new statement row appears on the tab", newIds.length === 1, `new rows ${JSON.stringify(newIds)}`);
  const row = page.getByTestId(newIds[0]);
  // textContent: the table header is upper-cased by CSS only
  const header = norm(await tab.locator("thead th").nth(2).textContent());
  check("header", 'column header stays "Trust balance held"', header === "Trust balance held", `"${header}"`);
  const cell = row.locator("td").nth(2);
  const cellText = norm(await cell.innerText());
  const noteEl = cell.getByTestId("statement-trust-total-note");
  const noteCount = await noteEl.count();
  await row.scrollIntoViewIfNeeded();
  await shot("2-statements-tab");
  await row.screenshot({ path: path.join(SHOTS, `obs-${mode}-3-row.png`) });

  if (mode === "two") {
    const total = amountAfter(doc, "Total held in trust, all accounts");
    const general = amountAfter(doc, "Of the total held in trust, general trust money");
    check("doc", "document prints the all-accounts total and the general part",
      total === "R 145 000,00" && general === "R 125 000,00",
      `total ${total}; general ${general} (fixture: 145 000,00 / 125 000,00)`);
    const noteText = noteCount ? norm(await noteEl.innerText()) : null;
    check("note", "row names the general part of the document's total",
      noteText === `General part of ${total} total held in trust`, `note "${noteText}"`);
    check("cell", "row cell shows the general figure, then the note",
      cellText === `${general} General part of ${total} total held in trust`, `cell "${cellText}"`);
    const color = noteCount ? await noteEl.evaluate((e) => getComputedStyle(e).color) : null;
    note(`note computed colour: ${color}`);
  } else {
    const held = amountAfter(doc, "Trust balance held");
    check("doc", "one-account document prints Trust balance held, no all-accounts total",
      held !== null && !doc.includes("Total held in trust, all accounts"), `Trust balance held ${held}`);
    check("cell", "row cell is the single figure, as before", cellText === held, `cell "${cellText}"`);
    check("note", "no second line for one account", noteCount === 0, `note elements ${noteCount}`);
    const children = await cell.evaluate((e) => e.children.length);
    check("markup", "cell holds text only (unchanged markup)", children === 0, `child elements ${children}`);
  }
} catch (e) {
  failed++;
  note(`FAIL [run] ${e.message.split("\n")[0]}`);
} finally {
  await browser.close();
  note(`${failed === 0 ? "ALL PASS" : `${failed} FAILED`}`);
  fs.writeFileSync(path.join(DIR, `obs-${mode}.txt`), out.join("\n") + "\n");
}
process.exit(failed === 0 ? 0 : 1);
