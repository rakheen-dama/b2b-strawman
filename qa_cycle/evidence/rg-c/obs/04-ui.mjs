// Run on stack S, in the browser (mock login, Alice): Matter -> Statements -> Generate Statement of Account,
// 1–30 November 2026, for the client with section 86(4) money and for the one without. The dialog's preview
// is read; "Download PDF" is clicked and whatever happens is recorded; the PDF of the document the dialog
// stored is then fetched (the e2e frontend container cannot reach the presigned host, see README) and its
// text checked. The total is compared with the Client Trust Statement's "Held in trust" (API preview).
import path from "node:path";
import fs from "node:fs";
import { DIR, FE, O, note, openLog, state, check, done, ok, pdfOf, pdfText, flat, TRUST_LINE, playwright } from "./lib.mjs";
const { chromium } = await playwright();
openLog("04-ui.txt");
const st = state.get();
const UI = path.join(DIR, "UI");
fs.mkdirSync(UI, { recursive: true });
const browser = await chromium.launch();
const ctx = await browser.newContext({ viewport: { width: 1280, height: 900 }, locale: "en-ZA", timezoneId: "Africa/Johannesburg", acceptDownloads: true });
const p = await ctx.newPage();
const errors = [];
p.on("pageerror", (e) => errors.push(e.message.slice(0, 300)));
const cases = [
  { c: st.si, has: ["General trust money: R15 000,00", "Invested on your instruction (section 86(4)): R5 000,00", "Total held in trust: R20 000,00"], not: ["Trust balance held", "Total held in trust, all accounts", "Of the total held in trust"], invested: 2 },
  { c: st.pl, has: ["Trust balance held: R1 000,00"], not: ["General trust money", "Total held in trust", "Invested on your instruction"], invested: 0 },
];
try {
  await p.goto(`${FE}/mock-login`);
  await p.getByLabel("Select User").selectOption({ label: "Alice (Owner)" });
  await p.getByRole("button", { name: "Sign In", exact: true }).click();
  await p.waitForURL(/\/org\/e2e-test-org\/dashboard/, { timeout: 60000 });
  for (const { c, has, not, invested } of cases) {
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
    const lines = text.split("\n").map((l) => l.trim()).filter((l) => TRUST_LINE.test(l));
    note(`${c.name}: preview lines ${JSON.stringify(lines)}`);
    for (const s of has) check("UI", `${c.name}: the preview shows "${s}"`, text.includes(s));
    for (const s of not) check("UI", `${c.name}: the preview has no "${s}"`, !text.includes(s));
    await body.getByText("Unbilled work in progress").scrollIntoViewIfNeeded();
    await p.screenshot({ path: path.join(UI, `${slug}-dialog.png`) });
    const dl = p.waitForEvent("download", { timeout: 30000 }).catch(() => null);
    await d.getByTestId("statement-download-btn").click();
    const x = await dl;
    if (x) { await x.saveAs(path.join(UI, `${slug}-downloaded.pdf`)); note(`${c.name}: Download PDF -> ${x.suggestedFilename()}`); }
    else note(`${c.name}: Download PDF gave no download on the e2e stack (recorded, not a check): ${(await d.innerText()).replace(/\s+/g, " ").slice(-160)}`);
    await p.keyboard.press("Escape");
    // the PDF of the document the dialog just stored: newest on the matter's Statements list
    const list = (await ok("alice", "GET", `/api/matters/${c.m}/statements`)).content;
    const newest = list.reduce((a, b) => (a.generatedAt > b.generatedAt ? a : b));
    const pdf = await pdfOf("alice", newest.pdfUrl);
    check("UI", `${c.name}: PDF of the document generated in the dialog (${newest.id}) downloads`, pdf.status === 200, pdf.status);
    if (pdf.status === 200) {
      const f = path.join(UI, `${slug}-from-dialog.pdf`);
      fs.writeFileSync(f, pdf.bytes);
      const t = pdfText(f);
      fs.writeFileSync(f + ".txt", t);
      const pl = flat(t);
      note(`${c.name}: stored PDF lines ${JSON.stringify(pl.filter((l) => TRUST_LINE.test(l)))}`);
      for (const s of has) check("UI", `${c.name}: the stored PDF prints "${s}"`, pl.some((l) => l.includes(s)));
      for (const s of not) check("UI", `${c.name}: the stored PDF has no "${s}"`, !pl.some((l) => l.includes(s)));
      check("UI", `${c.name}: "Invested on your instruction" lines (block + summary)`, pl.filter((l) => l.startsWith("Invested on your instruction")).length === invested, pl.filter((l) => l.startsWith("Invested on your instruction")).length);
    }
  }
  // the Client Trust Statement prints the same total for the invested client (API preview)
  const templates = await ok("alice", "GET", "/api/templates");
  const tpl = templates.find((t) => t.slug === "client-trust-statement" && t.source === "PLATFORM" && !t.sourceTemplateId);
  if (tpl) {
    const html = (await ok("alice", "POST", `/api/templates/${tpl.id}/preview`, { entityId: st.si.id })).html.replace(/&nbsp;| | /g, " ");
    const held = /<strong>Held in trust:<\/strong>\s*([^<]*)</.exec(html)?.[1]?.trim();
    note(`CTS SoloInvest "Held in trust": ${held}`);
    check("UI", "the Client Trust Statement's \"Held in trust\" equals the SoA total R20 000,00", held === "R20 000,00", held);
  } else {
    check("UI", "client trust statement template found", false);
  }
  note(`page errors: ${JSON.stringify(errors)}`);
  check("UI", "no page errors", errors.length === 0);
} finally {
  await browser.close();
}
done();
