// In the browser on S (mock login, Alice): matter -> Statements -> Generate Statement of Account, 1-30 November 2026;
// the dialog's preview shows the summary line; "Download PDF" tried and recorded (known e2e-stack limit, see README).
import path from "node:path";
import fs from "node:fs";
import { DIR, FE, O, note, openLog, state, check, done, ok, pdfOf, pdfText, flat } from "./lib.mjs";
const { chromium } = await import("/Users/rakheendama/Projects/2026/b2b-strawman/frontend/node_modules/@playwright/test/index.mjs");
openLog("03-ui.txt");
const st = state.get();
const browser = await chromium.launch();
const ctx = await browser.newContext({ viewport: { width: 1280, height: 900 }, locale: "en-ZA", timezoneId: "Africa/Johannesburg", acceptDownloads: true });
const p = await ctx.newPage();
const errors = [];
p.on("pageerror", (e) => errors.push(e.message.slice(0, 300)));
try {
  await p.goto(`${FE}/mock-login`);
  await p.getByLabel("Select User").selectOption({ label: "Alice (Owner)" });
  await p.getByRole("button", { name: "Sign In", exact: true }).click();
  await p.waitForURL(/\/org\/e2e-test-org\/dashboard/, { timeout: 60000 });
  const cases = [
    { c: st.dl, has: ["Total held in trust, all accounts: R149 500,00", "Of the total held in trust, general trust money: R49 500,00"], not: ["Trust balance held"] },
    { c: st.pl, has: ["Trust balance held: R1 000,00"], not: ["Total held in trust, all accounts", "Of the total held in trust"] },
  ];
  fs.mkdirSync(path.join(DIR, "UI"), { recursive: true });
  for (const { c, has, not } of cases) {
    const slug = c.name.replace(/ /g, "-");
    await p.goto(`${O}/matters/${c.m}?tab=statements`);
    const tab = p.getByTestId("project-statements-tab");
    await tab.waitFor({ timeout: 60000 });
    await p.waitForLoadState("networkidle").catch(() => {});
    await tab.getByTestId("open-generate-statement-btn").click();
    const d = p.getByTestId("statement-of-account-dialog");
    await d.getByTestId("statement-period-start-input").fill("2026-11-01");
    await d.getByTestId("statement-period-end-input").fill("2026-11-30");
    await d.getByTestId("statement-generate-btn").click();
    await d.getByTestId("statement-download-btn").waitFor({ timeout: 60000 });
    const body = d.frameLocator("iframe").locator("body");
    await body.getByText("Unbilled work in progress").waitFor({ timeout: 30000 });
    const text = (await body.innerText()).replace(/[  ]/g, " ");
    const lines = text.split("\n").map((l) => l.trim()).filter((l) => /Total held in trust, all accounts|Trust balance held|Of the total held in trust/.test(l));
    note(`${c.name}: preview lines ${JSON.stringify(lines)}`);
    for (const s of has) check("UI", `${c.name}: the preview shows "${s}"`, text.includes(s));
    for (const s of not) check("UI", `${c.name}: the preview has no "${s}"`, !text.includes(s));
    await body.getByText("Unbilled work in progress").scrollIntoViewIfNeeded();
    await p.screenshot({ path: path.join(DIR, "UI", `${slug}-dialog.png`) });
    const dl = p.waitForEvent("download", { timeout: 30000 }).catch(() => null);
    await d.getByTestId("statement-download-btn").click();
    const x = await dl;
    if (x) { await x.saveAs(path.join(DIR, "UI", `${slug}.pdf`)); note(`${c.name}: Download PDF -> ${x.suggestedFilename()}`); }
    else note(`${c.name}: Download PDF gave no download in the e2e stack (recorded, not a check): ${(await d.innerText()).replace(/\s+/g, " ").slice(-160)}`);
    await p.keyboard.press("Escape");
    // the PDF of the document the dialog just stored: newest on the matter's Statements list, through the API
    const list = (await ok("alice", "GET", `/api/matters/${c.m}/statements`)).content;
    const newest = list.reduce((a, b) => (a.generatedAt > b.generatedAt ? a : b));
    const pdf = await pdfOf("alice", newest.pdfUrl);
    check("UI", `${c.name}: PDF of the document generated in the dialog (${newest.id}) downloads`, pdf.status === 200, pdf.status);
    if (pdf.status === 200) {
      const f = path.join(DIR, "UI", `${slug}-from-dialog.pdf`);
      fs.writeFileSync(f, pdf.bytes);
      const t = pdfText(f);
      fs.writeFileSync(f + ".txt", t);
      const pl = flat(t);
      note(`${c.name}: stored PDF lines ${JSON.stringify(pl.filter((l) => /Total held in trust, all accounts|Trust balance held|Of the total held in trust/.test(l)))}`);
      for (const s of has) check("UI", `${c.name}: the stored PDF prints "${s}"`, pl.some((l) => l.includes(s)));
      for (const s of not) check("UI", `${c.name}: the stored PDF has no "${s}"`, !pl.some((l) => l.includes(s)));
    }
  }
  note(`page errors: ${JSON.stringify(errors)}`);
  check("UI", "no page errors", errors.length === 0);
} finally {
  await browser.close();
}
done();
