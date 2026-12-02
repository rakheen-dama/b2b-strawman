// F-681B-19 OBS: Clone & Customize -> edit -> Save -> reload in the template editor, on the E2E
// mock-auth stack (http://localhost:3001). Compares every node's attrs in the stored template before
// and after Save, records the server-action request body ("$T" markers), and renders a document from
// each saved clone next to the same render from its platform template.
//
//   node qa_cycle/evidence/f681b19/obs.mjs <label> [sections]
//   label = unfixed | fixed (output in <label>/); sections = comma list of soa,affidavit (default both)
//
// DB access is read-only psql (SET default_transaction_read_only). Every write goes through the UI,
// except the Statement of Account render (see soaRender): the SoA dialog has no template picker, so
// the clone is rendered with POST /api/matters/{id}/statements { templateId } as the 681B OBS did.
import { execFileSync } from "node:child_process";
import { createRequire } from "node:module";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath, pathToFileURL } from "node:url";

const DIR = path.dirname(fileURLToPath(import.meta.url));
const LABEL = process.argv[2] ?? "run";
const OUT = path.join(DIR, LABEL);
fs.mkdirSync(OUT, { recursive: true });
const FE = "http://localhost:3001", BE = "http://localhost:8081", IDP = "http://localhost:8090";
const ORG = "e2e-test-org";
const req = createRequire(path.resolve(DIR, "../../../frontend/package.json"));
const pw = await import(pathToFileURL(req.resolve("@playwright/test")).href);
const chromium = pw.chromium ?? pw.default.chromium;

const SECTIONS = (process.argv[3] ?? "soa,affidavit").split(",");
const logFile = path.join(OUT, process.argv[3] ? `obs-${SECTIONS.join("-")}.txt` : "obs.txt");
fs.writeFileSync(logFile, "");
const note = (s) => { console.log(s); fs.appendFileSync(logFile, s + "\n"); };
const results = [];
const check = (id, label, pass, observed) => {
  results.push(pass);
  note(`${pass ? "PASS" : "FAIL"} [${id}] ${label}${observed === undefined ? "" : " :: " + (typeof observed === "string" ? observed : JSON.stringify(observed))}`);
};
const sql = (q) => execFileSync("docker", ["exec", "e2e-postgres", "psql", "-U", "postgres", "-d", "app", "-At", "-F", " | ",
  "-c", "SET default_transaction_read_only = on", "-c", q]).toString().replace(/^SET\n/, "").trim();
const S = sql(`select schema_name from public.org_schema_mapping where external_org_id='${ORG}'`);

/** [{ path, type, attrs }] for every node that carries attrs, in document order. */
function attrsOf(content) {
  const out = [];
  const walk = (n, p) => {
    if (n && typeof n === "object" && !Array.isArray(n)) {
      if (n.attrs) out.push({ path: p, type: n.type, attrs: n.attrs });
      (n.content ?? []).forEach((c, i) => walk(c, `${p}/${i}`));
    }
  };
  walk(content, "");
  return out;
}
const stored = (id) => JSON.parse(sql(`select content::text from ${S}.document_templates where id='${id}'`));
const byType = (list) => list.reduce((m, n) => ((m[n.type] = (m[n.type] ?? 0) + 1), m), {});
/** Every attr the node had before Save is still there with the same value. The editor may add defaults. */
function lostAttrs(before, after) {
  const lost = [];
  for (const b of before) {
    const a = after.find((x) => x.path === b.path && x.type === b.type);
    for (const [k, v] of Object.entries(b.attrs)) {
      if (JSON.stringify(a?.attrs?.[k]) !== JSON.stringify(v)) lost.push(`${b.type}${b.path}.${k}`);
    }
  }
  return lost;
}

const browser = await chromium.launch();
const ctx = await browser.newContext({ viewport: { width: 1440, height: 900 }, locale: "en-ZA", timezoneId: "Africa/Johannesburg" });
const page = await ctx.newPage();
const consoleLog = [];
page.on("console", (m) => ["error", "warning"].includes(m.type()) && consoleLog.push(`${m.type()} ${m.text().slice(0, 200)}`));
const actionBodies = [];
page.on("request", (r) => {
  if (r.method() === "POST" && r.headers()["next-action"]) actionBodies.push(r.postData() ?? "");
});
const settle = async () => { await page.waitForLoadState("networkidle").catch(() => {}); await page.waitForTimeout(500); };
const shot = (name) => page.screenshot({ path: path.join(OUT, name), fullPage: false });

async function login() {
  await page.goto(`${FE}/mock-login`);
  await page.getByRole("button", { name: "Sign In", exact: true }).click();
  await page.waitForURL(/\/org\/e2e-test-org\/dashboard/, { timeout: 60000 });
  note(`signed in as the default mock user (Alice, owner) -> ${page.url()}`);
}

async function cloneInUi(name) {
  await page.goto(`${FE}/org/${ORG}/settings/documents?tab=templates`);
  await settle();
  const row = page.locator("tr").filter({ hasText: name }).filter({ hasText: "Platform" }).first();
  await row.waitFor({ timeout: 30000 });
  await row.locator('button[aria-haspopup="menu"]').first().click();
  await page.getByRole("menuitem", { name: "Clone & Customize" }).click();
  await page.waitForURL(/\/templates\/[0-9a-f-]{36}\/edit/, { timeout: 30000 });
  await settle();
  const id = page.url().match(/templates\/([0-9a-f-]{36})\/edit/)[1];
  note(`cloned "${name}" in the UI -> ${page.url()}`);
  return id;
}

async function editorStats() {
  const ed = page.locator('[contenteditable="true"]').first();
  await ed.waitFor({ timeout: 30000 });
  await page.waitForTimeout(800);
  return ed.evaluate((el) => ({
    variableChips: [...el.querySelectorAll("span")].filter((s) => /^\{[^{}]+\}$/.test(s.textContent ?? "")).length,
    emptyVariableChips: [...el.querySelectorAll("span")].filter((s) => (s.textContent ?? "") === "{}").length,
    headings: { h1: el.querySelectorAll("h1").length, h2: el.querySelectorAll("h2").length, h3: el.querySelectorAll("h3").length },
    tables: el.querySelectorAll("table").length,
  }));
}

/** Edit -> Save -> reload one clone; returns nothing, records checks. */
async function editSaveReload(tag, cloneId, headingText) {
  const before = attrsOf(stored(cloneId));
  note(`[${tag}] stored before Save: ${before.length} nodes with attrs ${JSON.stringify(byType(before))}`);
  const domBefore = await editorStats();
  note(`[${tag}] editor before Save: ${JSON.stringify(domBefore)}`);
  await shot(`${tag}-1-before-save.png`);

  const ed = page.locator('[contenteditable="true"]').first();
  await ed.locator("h1,h2,h3,p").filter({ hasText: headingText }).first().click();
  await page.keyboard.press("End");
  await page.keyboard.type(" OBS");
  const sent = actionBodies.length;
  await page.getByRole("button", { name: /^Save/ }).first().click();
  const outcome = await Promise.race([
    page.getByText("Template saved successfully.").waitFor({ timeout: 20000 }).then(() => "saved"),
    page.locator(".text-destructive").first().waitFor({ timeout: 20000 }).then(async () => "error: " + (await page.locator(".text-destructive").first().innerText())),
  ]).catch((e) => "no outcome: " + e.message.slice(0, 120));
  note(`[${tag}] Save -> ${outcome}`);
  await shot(`${tag}-2-after-save.png`);

  const body = actionBodies.slice(sent).find((b) => b.includes('"content"')) ?? "";
  fs.writeFileSync(path.join(OUT, `${tag}-save-request-body.txt`), body);
  const tMarkers = (body.match(/"\$T"/g) ?? []).length;
  const attrsObjects = (body.match(/"attrs":\{/g) ?? []).length;
  note(`[${tag}] save request body ${body.length} chars; "$T" markers ${tMarkers}; "attrs":{ objects ${attrsObjects} (saved as ${tag}-save-request-body.txt)`);
  check(tag, 'save request carries no "$T" and one attrs object per node', tMarkers === 0 && attrsObjects >= before.length, { tMarkers, attrsObjects, nodes: before.length });

  const afterContent = stored(cloneId);
  const after = attrsOf(afterContent);
  note(`[${tag}] stored after Save: ${after.length} nodes with attrs ${JSON.stringify(byType(after))}`);
  check(tag, "edit stored", JSON.stringify(afterContent).includes(" OBS"));
  const lost = lostAttrs(before, after);
  check(tag, "every node attr stored before Save is stored unchanged after Save", lost.length === 0, lost.length ? `${lost.length} lost, first: ${lost.slice(0, 6).join(", ")}` : `${before.length} nodes compared`);

  await page.reload();
  await settle();
  const domAfter = await editorStats();
  note(`[${tag}] editor after reload: ${JSON.stringify(domAfter)}`);
  await shot(`${tag}-3-after-reload.png`);
  check(tag, "after reload the editor shows the same variable chips, headings and tables", JSON.stringify(domAfter) === JSON.stringify(domBefore), { before: domBefore, after: domAfter });
}

const textOf = (html) => html.replace(/<style[\s\S]*?<\/style>/g, "").replace(/<[^>]+>/g, " ").replace(/&nbsp;/g, " ").replace(/\s+/g, " ").trim();

/** Browser: open the matter with ?generateTemplate=<id> and read the preview iframe text. */
async function matterPreview(matterId, templateId) {
  await page.goto(`${FE}/org/${ORG}/matters/${matterId}?generateTemplate=${templateId}`);
  const frame = page.locator('[role="dialog"] iframe').first();
  await frame.waitFor({ timeout: 45000 });
  await page.waitForTimeout(1000);
  const html = await frame.evaluate((f) => f.contentDocument?.documentElement?.outerHTML ?? f.getAttribute("srcdoc") ?? "");
  return html;
}

async function token() {
  const r = await fetch(`${IDP}/token`, { method: "POST", headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ userId: "user_e2e_alice", orgId: ORG, orgSlug: ORG, orgRole: "owner" }) });
  return (await r.json()).access_token;
}
async function soaRender(matterId, templateId) {
  const r = await fetch(`${BE}/api/matters/${matterId}/statements`, {
    method: "POST",
    headers: { Authorization: `Bearer ${await token()}`, "Content-Type": "application/json", "Idempotency-Key": crypto.randomUUID() },
    body: JSON.stringify({ periodStart: "2026-01-01", periodEnd: "2026-12-31", ...(templateId ? { templateId } : {}) }),
  });
  const data = await r.json();
  return { status: r.status, html: data.htmlPreview ?? "" };
}

/** Clone text must equal platform text plus the " OBS" edit; numbers/dates that differ per render are masked. */
function compareRender(tag, platformHtml, cloneHtml) {
  const mask = (s) => s.replace(/\b\d{4}-\d{2}-\d{2}\b/g, "<date>").replace(/\b(SOA|STM|DOC)-?[A-Z0-9-]+\b/g, "<ref>");
  const p = mask(textOf(platformHtml)), c = mask(textOf(cloneHtml));
  fs.writeFileSync(path.join(OUT, `${tag}-render-platform.txt`), p);
  fs.writeFileSync(path.join(OUT, `${tag}-render-clone.txt`), c);
  const unresolved = (cloneHtml.match(/\{\{[^}]*\}\}|\{[a-z]+\.[A-Za-z.]+\}/g) ?? []).slice(0, 5);
  note(`[${tag}] render text: platform ${p.length} chars, clone ${c.length} chars; unresolved placeholders in clone ${JSON.stringify(unresolved)}`);
  const c0 = c.replace(/ OBS/g, "");
  const at = [...p].findIndex((ch, i) => ch !== c0[i]);
  check(tag, 'the clone renders the same text as the platform template plus the " OBS" edit', c0 === p && c.includes("OBS"),
    c0 === p ? "identical apart from the edit" : `first difference at char ${at}: platform "…${p.slice(Math.max(0, at - 60), at + 80)}…" clone "…${c0.slice(Math.max(0, at - 60), at + 80)}…"`);
}

try {
  note(`F-681B-19 OBS (${LABEL}) ${new Date().toISOString()} schema ${S}`);
  const matterId = sql(`select id from ${S}.projects where status='ACTIVE' order by created_at limit 1`);
  note(`matter for renders: ${matterId} ${sql(`select name from ${S}.projects where id='${matterId}'`)}`);
  await login();

  // 1. Statement of Account: 98 attrs (variables, conditional blocks, loop tables, headings).
  if (SECTIONS.includes("soa")) {
    const soaClone = await cloneInUi("Statement of Account");
    await editSaveReload("soa", soaClone, "Professional Fees");
    const soaPlatform = await soaRender(matterId);
    const soaCloneDoc = await soaRender(matterId, soaClone);
    note(`[soa] API render status platform ${soaPlatform.status}, clone ${soaCloneDoc.status}`);
    compareRender("soa", soaPlatform.html, soaCloneDoc.html);
  }

  // 2. Founding Affidavit: headings, variables, conditional blocks; generated in the browser from
  // the matter's Generate Document menu (the SoA and closure letter are dedicated-flow templates).
  if (SECTIONS.includes("affidavit")) {
    const platformId = sql(`select id from ${S}.document_templates where slug='founding-affidavit'`);
    const clone = await cloneInUi("Founding Affidavit");
    const firstHeading = await page.locator('[contenteditable="true"] h1, [contenteditable="true"] h2').first().innerText();
    await editSaveReload("affidavit", clone, firstHeading.trim());
    const pHtml = await matterPreview(matterId, platformId);
    await shot("affidavit-4-generate-platform.png");
    const cHtml = await matterPreview(matterId, clone);
    await shot("affidavit-5-generate-clone.png");
    compareRender("affidavit", pHtml, cHtml);
    const docsBefore = sql(`select count(*) from ${S}.generated_documents where template_id='${clone}'`);
    await page.getByRole("dialog").getByRole("button", { name: "Save to Documents" }).click();
    await page.waitForTimeout(4000);
    await shot("affidavit-6-saved-to-documents.png");
    const docsAfter = sql(`select count(*) from ${S}.generated_documents where template_id='${clone}'`);
    check("affidavit", "Save to Documents stores a generated document from the clone", +docsAfter === +docsBefore + 1, { docsBefore, docsAfter });
  }
} catch (e) {
  note("ERROR " + (e.stack ?? e).toString().slice(0, 800));
  results.push(false);
  await shot("error.png").catch(() => {});
} finally {
  note("console " + JSON.stringify([...new Set(consoleLog)]).slice(0, 1200));
  note(`TOTAL ${results.filter(Boolean).length}/${results.length} PASS`);
  await browser.close();
}
