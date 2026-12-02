// 684A OBS (684.4) in the browser (library Playwright; the Playwright MCP has a profile lock), on the
// two-accounts run-of-record stack, after the spec. Reads only: navigation, previews, report runs
// and exports, statement downloads. Screenshots to shots/, downloads to docs/.
// Usage: node 03-browser.mjs   (state from /tmp/684A-qa/state.json; month November 2026)
import { execFileSync } from "node:child_process";
import fs from "node:fs";
import path from "node:path";
import { DIR, FE, note, openLog, check, state, results } from "./lib.mjs";
import { launch, login, shot, txt, consoleLog } from "./browser.mjs";

const st = state.get();
const BASE = `${FE}/org/e2e-test-org`;
const M1 = "2026-11-01", M31 = "2026-11-30";
const A = "Mathebula & Partners Trust Account · ••••6789";
const B = "Second Banking Trust Account · ••••9911";
const I = "Section 86(4) investment — Mlambo · ••••0077";
const SHOTS = path.join(DIR, "shots"), DOCS = path.join(DIR, "docs");
fs.mkdirSync(SHOTS, { recursive: true }); fs.mkdirSync(DOCS, { recursive: true });
openLog("03-browser.txt");
note(`# 684A OBS 03 — browser (${new Date().toISOString()})`);

await launch();
const alice = await login("Alice (Owner)", { acceptDownloads: true });
const sh = (n) => shot(alice, path.join(SHOTS, `${n}.png`));
// knownLimit: the check reproduces a known stack limit (D-242) — printed KNOWN-LIMIT, never PASS
async function item(id, label, fn, { knownLimit = false } = {}) {
  try {
    const obs = await fn();
    if (knownLimit) { results.push({ id, label, pass: true, knownLimit, observed: obs }); note(`KNOWN-LIMIT [${id}] ${label} :: ${obs}`); }
    else check(id, label, true, obs);
  }
  catch (e) { check(id, label, false, e.message.split("\n")[0].slice(0, 300)); await sh(`FAIL-${id}`).catch(() => {}); }
}
const norm = (s) => s.replace(/\s+/g, " ").trim(); // NBSP / narrow NBSP of the en-ZA rand format → " "
const must = (cond, msg) => { if (!cond) throw new Error(msg); };
async function go(p, ready) { await alice.goto(`${BASE}${p}`); await ready.waitFor({ timeout: 45000 }); await alice.waitForLoadState("networkidle"); }
const chip = () => alice.getByTestId("trust-account-chip");
const notice = () => alice.getByTestId("trust-account-notice");
const pdfText = (f) => execFileSync("/tmp/684A-qa/venv/bin/python", [path.join(DIR, "pdftext.py"), f, f.replace(/\.pdf$/, ".pdf.txt")]).toString().trim();
async function download(trigger, name) {
  const [dl] = await Promise.all([alice.waitForEvent("download", { timeout: 60000 }), trigger()]);
  const f = path.join(DOCS, name); await dl.saveAs(f); return f;
}

// ── 679A / 679B: the account in view on every bank-side screen ──
await item("679-1", "Trust dashboard with no ?account= opens on the default B", async () => {
  await go("/trust-accounting", chip());
  const c = await txt(chip()); must(c.includes(B), `chip "${c}"`);
  await sh("679-1-dashboard-default-B"); return `chip "${c}"`;
});
await item("679-2", "Trust dashboard ?account=A: closed notice, no Record Transaction", async () => {
  await go(`/trust-accounting?account=${st.aId}`, notice());
  const n = await txt(notice()); must(n === `${A} is closed. Its history is read-only.`, `notice "${n}"`);
  const rec = await alice.getByRole("link", { name: "Record Transaction", exact: true }).count();
  must(rec === 0, `Record Transaction links ${rec}`);
  await sh("679-2-dashboard-A-closed"); return `notice "${n}"; Record Transaction links 0`;
});
await item("679-3", "Transactions ?account=A (closed, read-only) → switcher → B", async () => {
  await go(`/trust-accounting/transactions?account=${st.aId}`, notice());
  const before = await txt(chip());
  const rec = await alice.getByTestId("record-transaction-button").count();
  const opt = alice.getByRole("option", { name: /^Second Banking Trust Account · / });
  for (let i = 0; i < 20 && !(await opt.isVisible()); i++) { await alice.getByTestId("trust-account-switcher").click(); await alice.waitForTimeout(500); }
  await sh("679-3a-transactions-A-switcher-open");
  await opt.click();
  await alice.waitForURL(new RegExp(`account=${st.bId}`), { timeout: 20000 });
  await chip().filter({ hasText: B }).waitFor({ timeout: 20000 });
  const after = await txt(chip());
  await alice.getByTestId("record-transaction-button").waitFor({ timeout: 20000 });
  await sh("679-3b-transactions-switched-to-B");
  must(rec === 0, "Record Transaction on closed A");
  return `before "${before}" (Record Transaction 0) → after "${after}" (Record Transaction shown), url ${alice.url().replace(FE, "")}`;
});
await item("679-4", "Client ledgers on B list the client; on A (closed) read-only notice", async () => {
  await go(`/trust-accounting/client-ledgers?account=${st.bId}`, chip());
  const b = await alice.locator("main").innerText(); must(b.includes("Mlambo Family Trust"), "client missing on B");
  await sh("679-4a-client-ledgers-B");
  await go(`/trust-accounting/client-ledgers?account=${st.aId}`, notice());
  await sh("679-4b-client-ledgers-A-closed");
  return `B lists Mlambo Family Trust; A notice "${await txt(notice())}"`;
});
await item("679-5", "Reconciliation history ?account=A: closed notice, November list locked, no New Reconciliation", async () => {
  await go(`/trust-accounting/reconciliation?account=${st.aId}`, notice());
  const locked = await alice.locator('[data-testid^="list-locked-"]').count();
  const nw = await alice.getByTestId("new-reconciliation-btn").count();
  must(locked >= 1 && nw === 0, `list-locked ${locked}, new-btn ${nw}`);
  await sh("679-5-reconciliation-A-closed"); return `list-locked links ${locked}; New Reconciliation ${nw}`;
});
await item("679-6", "Investments ?account=all: All banking accounts, the placement's funding account is B", async () => {
  await go("/trust-accounting/investments?account=all", chip());
  const c = await txt(chip()); const f = await alice.getByTestId("investment-funding-cell").allInnerTexts();
  must(c.includes("All banking accounts") && f.some((x) => x.includes(B)), `chip "${c}" funding ${JSON.stringify(f)}`);
  await sh("679-6-investments-all"); return `chip "${c}"; funding ${JSON.stringify(f)}`;
});

// ── 680A: Awaiting approval (firm-wide) — nothing pending after the spec (Bob rejected PAY-B-002) ──
await item("680-1", "Awaiting approval page empty after the month", async () => {
  await go("/trust-accounting/approvals", alice.getByTestId("approvals-page"));
  const t = await alice.getByTestId("approvals-page").innerText(); must(t.includes("Nothing is awaiting approval."), t.slice(0, 200));
  await sh("680-1-approvals-empty"); return "Nothing is awaiting approval.";
});

// ── 681A: the client — hero tile and Trust tab after A was emptied and closed ──
await item("681-1", "Client page: hero tile and Trust tab (B 45 000,00; A closed 0,00)", async () => {
  await go(`/clients/${st.clientId}?tab=trust`, alice.getByTestId("trust-balance-card"));
  const tile = await alice.getByRole("group", { name: "Trust balance", exact: true }).innerText();
  const total = await txt(alice.getByTestId("trust-balance-primary"));
  const rows = await alice.locator('[data-testid="trust-balance-card"] [data-testid^="trust-account-row-"]').allInnerTexts();
  await sh("681-1-client-trust-tab-after-close");
  const rowsN = rows.map(norm);
  must(norm(tile).includes("R 45 000,00") && norm(tile).includes(B), `tile "${norm(tile)}"`);
  must(norm(total) === "R 45 000,00", `Total held in trust "${norm(total)}"`);
  must(rowsN.length === 2, `rows ${rowsN.length}`);
  must(rowsN.some((r) => r.includes(B) && r.includes("General balance R 25 000,00") && r.includes("Invested (section 86(4)) R 20 000,00") && r.includes("Total held in trust R 45 000,00")), `B row ${JSON.stringify(rowsN)}`);
  must(rowsN.some((r) => r.includes(A) && r.includes("Closed") && r.includes("General balance R 0,00") && r.includes("Total held in trust R 0,00")), `A row ${JSON.stringify(rowsN)}`);
  return `tile "${tile.replace(/\s+/g, " ")}"; Total held in trust "${total}"; rows ${JSON.stringify(rows.map((r) => r.replace(/\s+/g, " ")))}`;
});

// ── 681B: the November SoA (saved by the spec) downloaded from the matter's Statements tab; CTS PDF ──
await item("681-2", "SoA November: the spec's saved statement on the matter's Statements tab; browser download", async () => {
  await go(`/matters/${st.matterId}?tab=statements`, alice.getByTestId("project-statements-tab"));
  const rows = alice.locator('[data-testid^="statement-row-"]');
  await rows.first().waitFor({ timeout: 30000 });
  await sh("681-2a-matter-statements-tab");
  // Known on the e2e stack: the browser download never arrives (presigned host localhost:4567 is
  // unreachable from the e2e-frontend container; test.fixme in day-30-45-soa-writeoff.spec.ts). The
  // PDF is taken over the API in 04-soa-pdf.mjs instead (681B route).
  const [dl] = await Promise.all([alice.waitForEvent("download", { timeout: 30000 }).catch(() => null), rows.first().locator('[data-testid^="statement-download-"]').click()]);
  must(dl === null, "a download arrived: take it here instead of 04-soa-pdf.mjs");
  const row = (await rows.first().innerText()).replace(/\s+/g, " ");
  return `KNOWN e2e-stack limit: no download in 30 s from the Statements tab (PDF via 04-soa-pdf.mjs); row "${row}"`;
}, { knownLimit: true }); // not an observed download (D-242)
await item("681-3", "CTS: Generate Document → Client Trust Statement → Download PDF", async () => {
  await go(`/clients/${st.clientId}`, alice.getByRole("heading", { level: 1, name: "Mlambo Family Trust" }));
  await alice.getByRole("button", { name: "Generate Document", exact: true }).first().click();
  await alice.getByRole("menuitem", { name: "Client Trust Statement", exact: true }).click();
  const dlg = alice.getByRole("dialog", { name: "Generate: Client Trust Statement" });
  await dlg.waitFor({ timeout: 20000 });
  const next = dlg.getByRole("button", { name: "Next: Preview", exact: true });
  await dlg.locator('iframe[title="Document Preview"]').or(next).first().waitFor({ timeout: 30000 });
  if (await next.isVisible()) await next.click();
  await dlg.frameLocator('iframe[title="Document Preview"]').locator("body").getByText("Client Trust Statement").first().waitFor({ timeout: 60000 });
  await sh("681-3a-cts-preview-after-close");
  const f = await download(() => dlg.getByRole("button", { name: "Download PDF", exact: true }).click(), "cts-mlambo.pdf");
  const pages = pdfText(f); const t = fs.readFileSync(f.replace(/\.pdf$/, ".pdf.txt"), "utf8").replace(/\s+/g, " ");
  must(t.includes(B) && t.includes(A), "account labels missing in the CTS PDF");
  await alice.keyboard.press("Escape");
  return `${pages}; ${fs.statSync(f).size} bytes; both accounts named; "${(t.match(/Total held in trust, all accounts: R[\d\u00a0\u202f ]+,\d\d/) ?? [""])[0]}"`;
});

// ── 682A: R&P all banking accounts; Section 35 firm-level — run, export CSV + PDF ──
async function report(id, slug, dates, stem, expectIn) {
  await item(id, `${slug} firm-level (picker untouched): run, Export CSV, Export PDF`, async () => {
    await alice.goto(`${BASE}/reports/${slug}`);
    const run = alice.getByRole("button", { name: "Run Report" }); await run.waitFor({ timeout: 30000 });
    // Known transient (helpers/trust-balanced-month.ts runReport, found F-652E-7): the freshly loaded
    // page can briefly hold two `#param-…` forms — wait for the one form first
    for (let i = 0; i < 30 && (await alice.locator("#param-trust_account_id").count()) !== 1; i++) await alice.waitForTimeout(500);
    const picker = await txt(alice.locator("#param-trust_account_id"));
    for (const [k, v] of Object.entries(dates)) { await alice.locator(`#param-${k}`).fill(v); }
    await run.click();
    await alice.locator("main table").first().waitFor({ timeout: 60000 });
    await alice.waitForLoadState("networkidle");
    await alice.screenshot({ path: path.join(SHOTS, `${stem}-run.png`), fullPage: true });
    const csv = await download(() => alice.getByRole("button", { name: "Export CSV", exact: true }).click(), `${stem}.csv`);
    const pdf = await download(() => alice.getByRole("button", { name: "Export PDF", exact: true }).click(), `${stem}.pdf`);
    pdfText(pdf);
    const c = fs.readFileSync(csv, "utf8");
    const missing = expectIn.filter((s) => !c.includes(s)); must(missing.length === 0, `CSV lacks ${JSON.stringify(missing)}`);
    return `picker "${picker}"; CSV ${c.split("\n").length} lines incl. ${JSON.stringify(expectIn)}; PDF ${fs.statSync(pdf).size} bytes`;
  });
}
await report("682-1", "trust-receipts-payments", { dateFrom: M1, dateTo: M31 }, "682-rp-all-banking", [A, B]);
await report("682-2", "section-35-data-pack", { financial_year_end: M31 }, "682-s35-firm", [A, B, I, "Trust creditors, all accounts", "146500.00"]);

// ── 683A / 683B: Trust creditors, all accounts — the stored firm list ──
await item("683-1", "Trust creditors, all accounts (Nov): stored, comparison ties", async () => {
  await go(`/trust-accounting/reconciliation/all-accounts?periodEnd=${M31}`, alice.getByTestId("firm-creditor-list-page"));
  const stored = await txt(alice.getByTestId("firm-list-stored"));
  const cmp = (await alice.getByTestId("firm-creditor-comparison").innerText()).replace(/\s+/g, " ");
  const strip = (await alice.getByTestId("firm-creditor-status-strip").innerText()).replace(/\s+/g, " ");
  await alice.screenshot({ path: path.join(SHOTS, "683-1-all-accounts-november.png"), fullPage: true });
  const DAY = String.raw`\d{2} [A-Z][a-z]{2} \d{4}`; // the lock date is the run's day (02 Dec 2026 on the recorded run)
  must(new RegExp(`^Locked ${DAY}$`).test(norm(stored)), `stored "${stored}"`);
  for (const f of ["Trust creditors R 146 500,00", "Trust banking accounts R 126 500,00", "Investment accounts R 20 000,00", "Difference R 0,00"]) must(norm(cmp).includes(f), `comparison lacks "${f}"`);
  const lockedN = (norm(strip).match(new RegExp(`Reconciled and locked ${DAY}`, "g")) ?? []).length;
  must([A, B, I].every((l) => strip.includes(l)) && lockedN === 3, `strip "${strip}"`);
  return `stored "${stored}"; comparison "${cmp}"; strip "${strip}"`;
});

note(`\nconsole/http problems (${consoleLog.length}):\n  ${consoleLog.slice(0, 40).join("\n  ")}`);
note(`checks: ${JSON.stringify(results.map((r) => `${r.id}:${r.knownLimit ? "KNOWN-LIMIT" : r.pass ? "PASS" : "FAIL"}`))}`);
process.exit(0);
