// RG-d OBS, part M: the attorney-pack wording in the browser, on a FRESH E2E mock-auth stack built
// from this worktree (http://localhost:3001). Built on rg-a/obs/obs.mjs and rg-b/obs/obs.mjs (trust
// steps through the UI) and rg-c/obs (document fixtures for the invested client through the public
// API, stored PDFs fetched through the API redirect). No SQL anywhere.
//
//   node qa_cycle/evidence/rg-d/obs/obs-main.mjs        (exit 1 on any failed check)
//
// Story (L = last month, the current month is the closing month of account Closer):
//   A  accounts One, Two, Closer (General, opened L-01) and Invest (s86(4), opened today); Acme Corp:
//      R 100 into One, R 200 into Two, R 100 into and out of Closer, all in L
//   B  close dialog, ready: Invest shows the final-month reminder only (no rule 54.16.1 — not a
//      trust banking account; dismissed, not closed); Closer shows both reminders and is closed
//   C  Closer's Reconciliation page: the final-reconciliation notice with the refund / Fund sentence
//   D  all accounts, L: Closer "Not locked — its final reconciliation (L) is not complete"; One and Two
//      the plain sentence; the comparison's widened trust-cash sentence
//   E  Closer, One locked; a late R 50 into One dated in L; Two locked: the stored list, its position
//      with the late entry counted ties, so the timing sentence (the three-case selection's tie case)
//   F  documents in the browser: Acme Corp (three accounts) SoA for L and CTS; SoloInvest Client
//      (one account, R 5 000 of R 20 000 invested under s86(4)) SoA for the current month and CTS
// `finally` closes every browser context. The stack is a throwaway one (torn down after the run).
import fs from "node:fs";
import path from "node:path";
import {
  BASE, DIR, call, check, chromium, expect, flat, monthBack, note, ok, openLog, pdfOf, pdfText,
  session, shortDate, shot, summary, today,
} from "./lib.mjs";

const OUT = path.join(DIR, "main");
fs.mkdirSync(OUT, { recursive: true });
openLog("obs-main.txt");
const L = monthBack(1);
const CUR = monthBack(0);
if (today === CUR.end) throw new Error("Run on any day but a month's last day (the current month would be reconcilable)");
note(`RG-d OBS part M ${new Date().toISOString()} — today ${today}; last month ${L.name}; closing month ${CUR.name}`);

const bank = { bank: "Standard Bank", branch: "051001" };
const ONE = { ...bank, name: "RG-d Account One", number: "6200007711" };
const TWO = { ...bank, name: "RG-d Account Two", number: "6200007722" };
const CLOSER = { ...bank, name: "RG-d Closer", number: "6200009999" };
const INVEST = { ...bank, name: "RG-d Invest", number: "6200004444", type: "Investment",
  basis: "Section 86(4) — invested on a client's instruction" };
const label = (a) => `${a.name} · ••••${a.number.slice(-4)}`;
const CLIENT = "Acme Corp";
const MATTER = "Website Redesign";

// The strings under test (RG-d)
const FINAL_MONTH_REMINDER = "After the close, record the refund of any bank charge, and any payment to the Fund, before you lock the final month. Once that month is locked they cannot be recorded on this account; explain any balance left on it to your auditor.";
const BANK_REMINDER = "Tell the Legal Practice Council if this changes the banks where you keep trust accounts (rule 54.16.1), and keep the bank's nil-balance confirmation.";
const refundSentence = (m) => `Record the refund of any bank charge, and any payment to the Fund, before you lock ${m}. Once it is locked they cannot be recorded on this account; explain any balance left on it to your auditor.`;
const FINAL_REC_NOTE = (m) => `Not locked — its final reconciliation (${m}) is not complete`;
const LIVE_NOTE = "Not locked — this account's reconciliation for the month is not complete";
const TRUST_CASH = "Trust cash, estate money and other trust assets held outside the trust accounts are not recorded in Kazi. Add them to this comparison yourself.";
const TIMING = "An entry dated in or before this month was recorded after an account's list was locked. The difference shown comes from that timing, not from a shortfall. See 'Entered after a list was locked'.";

// ── UI helpers (rg-a / rg-b) ──────────────────────────────────────────────────────────────────
async function createAccount(page, a, opened) {
  await page.goto(`${BASE}/settings/fees?tab=trust-accounting`);
  const section = page.getByTestId("trust-accounts-section");
  await expect(section).toBeVisible({ timeout: 30_000 });
  await page.getByTestId("add-trust-account-button").click();
  const dialog = page.getByTestId("create-trust-account-dialog");
  await expect(dialog).toBeVisible();
  await dialog.getByLabel("Account Name", { exact: true }).fill(a.name);
  await dialog.getByLabel("Bank Name", { exact: true }).fill(a.bank);
  await dialog.getByLabel("Branch Code", { exact: true }).fill(a.branch);
  await dialog.getByLabel("Account Number", { exact: true }).fill(a.number);
  for (const [testId, value] of [["trust-account-type-select", a.type], ["trust-account-basis-select", a.basis]]) {
    if (!value) continue;
    const trigger = dialog.getByTestId(testId);
    await trigger.click();
    await page.getByRole("option", { name: value, exact: true }).click();
    await expect(trigger).toContainText(value);
  }
  await dialog.getByLabel("Opened Date", { exact: true }).fill(opened);
  await dialog.getByRole("button", { name: "Create Account", exact: true }).click();
  await expect(dialog).toBeHidden({ timeout: 20_000 });
  await page.reload();
  const row = section.locator('[data-testid^="trust-account-row-"]').filter({ hasText: a.name });
  await expect(row).toHaveCount(1, { timeout: 15_000 });
  return (await row.getAttribute("data-testid")).replace("trust-account-row-", "");
}

async function openTransactions(page, accountId, date) {
  await page.goto(`${BASE}/trust-accounting/transactions?account=${accountId}&dateFrom=${date}&dateTo=${date}`);
  await expect(page.getByRole("heading", { level: 1, name: "Transactions" })).toBeVisible({ timeout: 30_000 });
}
async function record(page, a, accountId, kind, amount, reference, date) {
  await openTransactions(page, accountId, date);
  await page.getByTestId("record-transaction-button").click();
  await page.getByRole("menuitem", { name: `Record ${kind}`, exact: true }).click();
  const dialog = page.getByRole("dialog", { name: `Record ${kind}` });
  await expect(dialog).toBeVisible();
  await expect(dialog.getByTestId("dialog-account-line")).toHaveText(`${kind === "Deposit" ? "Into" : "From"}: ${label(a)}`);
  const k = kind.toLowerCase();
  await dialog.getByTestId(`trust-${k}-customer-trigger`).click();
  await page.getByRole("option", { name: new RegExp(`^${CLIENT}(\\s|$)`) }).click();
  const matter = dialog.getByTestId(`trust-${k}-matter-trigger`);
  await expect(matter).toBeEnabled({ timeout: 15_000 });
  await matter.click();
  await page.getByRole("option", { name: new RegExp(MATTER) }).click();
  await dialog.getByLabel("Amount", { exact: true }).fill(amount);
  await dialog.getByLabel("Reference", { exact: true }).fill(reference);
  await dialog.getByLabel("Transaction Date").fill(date);
  await dialog.getByRole("button", { name: `Record ${kind}`, exact: true }).click();
  await expect(dialog).toBeHidden({ timeout: 20_000 });
}
async function approve(page, accountId, reference, date) {
  await openTransactions(page, accountId, date);
  const row = page.locator('[data-testid^="transaction-row-"]').filter({ hasText: reference });
  await expect(row).toContainText("AWAITING APPROVAL", { timeout: 15_000 });
  const txId = (await row.getAttribute("data-testid")).replace("transaction-row-", "");
  await page.getByTestId(`approval-actions-${txId}`).getByRole("button", { name: "Approve", exact: true }).click();
  await expect(page.getByText("Transaction approved", { exact: true })).toBeVisible({ timeout: 20_000 });
}

/** Statement upload → auto-match → balanced → complete; the wizard is already on its first step. */
async function importMatchComplete(page, a, lines, matched) {
  await page.getByTestId("step-next-btn").click();
  const csv = [`Standard Bank Trust Account - ${a.name}`, "Date,Description,Reference,Amount,Balance",
    `${L.d(1)},Opening Balance,,0.00,0.00`, ...lines].join("\n") + "\n";
  const csvName = `statement-${a.number.slice(-4)}.csv`;
  fs.writeFileSync(path.join(OUT, csvName), csv);
  const upload = page.getByTestId("bank-statement-upload");
  await expect(upload).toBeVisible({ timeout: 15_000 });
  await upload.getByTestId("file-input").setInputFiles({ name: csvName, mimeType: "text/csv", buffer: Buffer.from(csv) });
  await expect(page.getByTestId("upload-result")).toContainText("Statement imported successfully", { timeout: 30_000 });
  await page.getByTestId("step-next-btn").click();
  await page.getByTestId("step-auto-match").getByTestId("auto-match-btn").click();
  await expect(page.getByTestId("auto-match-result")).toContainText(`Auto-matched ${matched}`, { timeout: 30_000 });
  await page.getByTestId("step-auto-match").getByTestId("step-next-btn").click();
  await expect(page.getByTestId("balance-summary")).toContainText("Reconciliation is balanced", { timeout: 30_000 });
  const complete = page.getByTestId("complete-reconciliation-btn");
  await expect(complete).toBeEnabled({ timeout: 30_000 });
  await complete.click();
  const locked = page.getByTestId("step-complete").getByTestId("monthly-list-locked");
  await expect(locked).toContainText(`${L.name} list locked —`, { timeout: 30_000 });
  return (await locked.textContent()).trim();
}
async function reconcileOpen(page, a, accountId, lines, matched) {
  await page.goto(`${BASE}/trust-accounting/reconciliation/new?account=${accountId}`);
  await expect(page.getByTestId("step-select")).toBeVisible({ timeout: 30_000 });
  await page.getByTestId("period-end-input").fill(L.end);
  return importMatchComplete(page, a, lines, matched);
}
async function reconcileClosed(page, a, accountId, lines, matched) {
  await page.goto(`${BASE}/trust-accounting/reconciliation?account=${accountId}`);
  await page.getByTestId("final-reconciliation-btn").click({ timeout: 30_000 });
  await expect(page.getByTestId("final-month-select")).toBeVisible({ timeout: 30_000 });
  await page.getByTestId("final-month-select").selectOption(L.end);
  return importMatchComplete(page, a, lines, matched);
}

// ── Documents (rg-c) ──────────────────────────────────────────────────────────────────────────
const collapse = (t) => t.replace(/[  ]/g, " ").replace(/\s+/g, " ");
const list = (d) => (Array.isArray(d) ? d : d?.content ?? []);
const newest = (rows) => rows.reduce((a, b) => (a.generatedAt > b.generatedAt ? a : b));
function savePdf(name, bytes) {
  const f = path.join(OUT, `${name}.pdf`);
  fs.writeFileSync(f, bytes);
  const t = pdfText(f);
  fs.writeFileSync(`${f}.txt`, t);
  return t;
}
/** SoA from the matter's Statements tab; returns { preview, pdf } texts (whitespace collapsed). */
async function soaInBrowser(page, matterId, from, to, slug) {
  await page.goto(`${BASE}/matters/${matterId}?tab=statements`);
  const tab = page.getByTestId("project-statements-tab");
  await expect(tab).toBeVisible({ timeout: 60_000 });
  await tab.getByTestId("open-generate-statement-btn").click();
  const d = page.getByTestId("statement-of-account-dialog");
  await d.getByTestId("statement-period-start-input").fill(from);
  await d.getByTestId("statement-period-end-input").fill(to);
  await d.getByTestId("statement-generate-btn").click();
  await expect(d.getByTestId("statement-download-btn")).toBeVisible({ timeout: 60_000 });
  const body = d.frameLocator("iframe").locator("body");
  await expect(body).toContainText("Total held in trust", { timeout: 60_000 });
  const preview = await body.innerText();
  fs.writeFileSync(path.join(OUT, `${slug}-soa-preview.txt`), preview);
  await body.getByText(/Total held in trust/).last().scrollIntoViewIfNeeded();
  await page.screenshot({ path: path.join(OUT, `${slug}-soa-preview.png`) });
  await page.keyboard.press("Escape");
  const doc = newest(list(await ok("alice", "GET", `/api/matters/${matterId}/statements`)));
  const pdf = await pdfOf("alice", doc.pdfUrl);
  if (pdf.status !== 200) throw new Error(`SoA PDF ${doc.id} -> ${pdf.status}`);
  return { preview: collapse(preview), pdf: collapse(savePdf(`${slug}-soa`, pdf.bytes)) };
}
/** CTS from the client header's Generate Document menu, saved to Documents; returns its texts. */
async function ctsInBrowser(page, clientId, slug) {
  const docsUrl = `/api/generated-documents?entityType=CUSTOMER&entityId=${clientId}`;
  const before = list(await ok("alice", "GET", docsUrl)).length;
  await page.goto(`${BASE}/clients/${clientId}`);
  await page.getByRole("button", { name: "Generate Document", exact: true }).first().click({ timeout: 30_000 });
  await page.getByRole("menuitem", { name: "Client Trust Statement", exact: true }).click();
  const cts = page.getByRole("dialog", { name: "Generate: Client Trust Statement" });
  await expect(cts).toBeVisible({ timeout: 20_000 });
  const next = cts.getByRole("button", { name: "Next: Preview", exact: true });
  const frame = cts.locator('iframe[title="Document Preview"]');
  await expect(frame.or(next).first()).toBeVisible({ timeout: 30_000 });
  if (await next.isVisible()) await next.click();
  const body = cts.frameLocator('iframe[title="Document Preview"]').locator("body");
  await expect(body).toContainText("Client Trust Statement", { timeout: 60_000 });
  const preview = await body.innerText();
  fs.writeFileSync(path.join(OUT, `${slug}-cts-preview.txt`), preview);
  await page.screenshot({ path: path.join(OUT, `${slug}-cts-preview.png`) });
  await cts.getByRole("button", { name: /^(Save to Documents|Save anyway)$/ }).click();
  let rows = [];
  for (let i = 0; i < 30 && rows.length <= before; i++) {
    await page.waitForTimeout(1000);
    rows = list(await ok("alice", "GET", docsUrl));
  }
  if (rows.length <= before) throw new Error("the CTS was not saved to Documents");
  await page.keyboard.press("Escape");
  const doc = newest(rows);
  const pdf = await pdfOf("alice", `/api/generated-documents/${doc.id}/download`);
  if (pdf.status !== 200) throw new Error(`CTS PDF ${doc.id} -> ${pdf.status}`);
  return { preview: collapse(preview), pdf: collapse(savePdf(`${slug}-cts`, pdf.bytes)) };
}
function expectIn(where, text, has, not) {
  for (const s of has) if (!text.includes(s)) throw new Error(`${where}: missing "${s}"`);
  for (const s of not) if (s instanceof RegExp ? s.test(text) : text.includes(s)) throw new Error(`${where}: has "${s}"`);
}
/** An ACTIVE client with a matter, through the public API (rg-c/obs/lib.mjs). */
async function apiClient(name, matter) {
  const c = await ok("alice", "POST", "/api/clients", { name, email: `${name.replace(/\W+/g, ".").toLowerCase()}@obs.example.com`, phone: "+27110000000", addressLine1: "1 Long Street", city: "Cape Town", postalCode: "8001", country: "ZA", notes: "obs" });
  await ok("alice", "POST", `/api/clients/${c.id}/transition`, { targetStatus: "ONBOARDING", notes: "obs" });
  for (const cl of await ok("alice", "GET", `/api/clients/${c.id}/checklists`)) for (const i of cl.items ?? []) {
    if (["COMPLETED", "SKIPPED"].includes(i.status)) continue;
    const r = await call("alice", "PUT", `/api/checklist-items/${i.id}/complete`, { notes: "obs" });
    if (r.status >= 300) await call("alice", "PUT", `/api/checklist-items/${i.id}/skip`, { reason: "obs" });
  }
  if ((await ok("alice", "GET", `/api/clients/${c.id}`)).lifecycleStatus !== "ACTIVE") await ok("alice", "POST", `/api/clients/${c.id}/transition`, { targetStatus: "ACTIVE", notes: "obs" });
  return { id: c.id, m: (await ok("alice", "POST", "/api/matters", { name: matter, description: "obs", clientId: c.id })).id };
}

// ── The run ───────────────────────────────────────────────────────────────────────────────────
const browser = await chromium.launch();
const contexts = [];
let exitCode = 1;
try {
  const aliceCtx = await session(browser, "alice");
  const bobCtx = await session(browser, "bob");
  contexts.push(aliceCtx, bobCtx);
  const alice = await aliceCtx.newPage();
  const bob = await bobCtx.newPage();
  const ids = {};
  const allAccounts = `${BASE}/trust-accounting/reconciliation/all-accounts?periodEnd=${L.end}`;

  await check("A1", `Settings: One, Two, Closer (General, opened ${L.d(1)}); Invest (s86(4), opened ${today})`, async () => {
    ids.one = await createAccount(alice, ONE, L.d(1));
    ids.two = await createAccount(alice, TWO, L.d(1));
    ids.closer = await createAccount(alice, CLOSER, L.d(1));
    ids.invest = await createAccount(alice, INVEST, today);
    return JSON.stringify(ids);
  });
  if (!ids.one || !ids.two || !ids.closer || !ids.invest) throw new Error("accounts missing: stop");

  await check("A2", `${L.name}: ${CLIENT} R 100 into One, R 200 into Two, R 100 into and out of Closer (Bob approves)`, async () => {
    await record(alice, ONE, ids.one, "Deposit", "100", "RGD-DEP-ONE", L.d(3));
    await record(alice, TWO, ids.two, "Deposit", "200", "RGD-DEP-TWO", L.d(4));
    await record(alice, CLOSER, ids.closer, "Deposit", "100", "RGD-DEP-CLS", L.d(3));
    await record(alice, CLOSER, ids.closer, "Payment", "100", "RGD-PAY-CLS", L.d(20));
    await approve(bob, ids.closer, "RGD-PAY-CLS", L.d(20));
  });

  async function openClose(id) {
    await alice.goto(`${BASE}/settings/fees?tab=trust-accounting`);
    await alice.getByTestId(`close-trust-account-${id}`).click({ timeout: 30_000 });
    const dialog = alice.getByTestId("close-trust-account-dialog");
    await expect(dialog.getByTestId("close-trust-account-confirm")).toBeVisible({ timeout: 30_000 });
    await expect(dialog.getByTestId("close-blockers")).toHaveCount(0);
    return dialog;
  }

  await check("B1", "Close dialog, Invest (s86(4)): the final-month reminder; no rule 54.16.1 reminder; dismissed, not closed", async () => {
    const dialog = await openClose(ids.invest);
    await expect(dialog.getByTestId("close-reminder-final-month")).toHaveText(FINAL_MONTH_REMINDER);
    await expect(dialog.getByTestId("close-reminder-bank")).toHaveCount(0);
    await expect(dialog).not.toContainText("54.16.1");
    await shot(alice, OUT, "02-close-dialog-investment-account.png");
    await alice.keyboard.press("Escape");
    await expect(dialog).toBeHidden({ timeout: 15_000 });
  });

  await check("B2", "Close dialog, Closer (trust banking account): both reminders; then closed", async () => {
    const dialog = await openClose(ids.closer);
    await expect(dialog.getByTestId("close-reminder-final-month")).toHaveText(FINAL_MONTH_REMINDER);
    await expect(dialog.getByTestId("close-reminder-bank")).toHaveText(BANK_REMINDER);
    const warnings = await dialog.getByTestId("close-warning").allInnerTexts();
    await shot(alice, OUT, "01-close-dialog-banking-account.png");
    await dialog.getByTestId("close-trust-account-confirm").click();
    await expect(dialog).toBeHidden({ timeout: 20_000 });
    return `warning shown beside them: ${JSON.stringify(warnings)}`;
  });

  await check("C1", "Closer's Reconciliation page: the final-reconciliation notice ends with the refund / Fund sentence", async () => {
    await alice.goto(`${BASE}/trust-accounting/reconciliation?account=${ids.closer}`);
    const text = `${label(CLOSER)} is closed. Its history is read-only, apart from its final reconciliation: ${L.name} and ${CUR.name} are not locked yet. ${CUR.name} can be reconciled from ${shortDate(CUR.end)}. ${refundSentence(CUR.name)}`;
    await expect(alice.getByTestId("final-reconciliation-notice")).toHaveText(text, { timeout: 30_000 });
    await shot(alice, OUT, "03-final-reconciliation-notice.png");
    return text;
  });

  await check("D1", `All accounts, ${L.name}: Closer names its final reconciliation; One and Two the plain sentence; the trust-cash sentence`, async () => {
    await alice.goto(allAccounts);
    await expect(alice.getByTestId("firm-creditor-list-page")).toBeVisible({ timeout: 30_000 });
    await expect(alice.getByTestId(`firm-creditor-account-${ids.closer}`)).toContainText(FINAL_REC_NOTE(L.name));
    await expect(alice.getByTestId(`firm-creditor-account-${ids.closer}`)).toContainText("Closed");
    for (const id of [ids.one, ids.two]) await expect(alice.getByTestId(`firm-creditor-account-${id}`)).toContainText(LIVE_NOTE);
    await expect(alice.getByTestId("firm-creditor-comparison")).toContainText(TRUST_CASH);
    await expect(alice.getByTestId("firm-creditor-comparison")).not.toContainText("Trust cash is not recorded in Kazi");
    await shot(alice, OUT, "04-all-accounts-final-reconciliation-note.png");
    return (await alice.getByTestId(`firm-creditor-account-${ids.closer}`).innerText()).replace(/\s+/g, " ").trim();
  });

  await check("E1", `Closer's ${L.name} final reconciliation locked; One's ${L.name} locked`, async () => {
    const a = await reconcileClosed(alice, CLOSER, ids.closer,
      [`${L.d(3)},DEPOSIT ACME CORP,RGD-DEP-CLS,100.00,100.00`, `${L.d(20)},EFT PAYMENT ACME CORP,RGD-PAY-CLS,-100.00,0.00`], "2 lines");
    const b = await reconcileOpen(alice, ONE, ids.one, [`${L.d(3)},DEPOSIT ACME CORP,RGD-DEP-ONE,100.00,100.00`], "1 line");
    return `${a} | ${b}`;
  });

  await check("E2", `A late R 50 into One dated ${L.d(10)}, then Two's ${L.name} locked`, async () => {
    await record(alice, ONE, ids.one, "Deposit", "50", "RGD-LATE-ONE", L.d(10));
    return reconcileOpen(alice, TWO, ids.two, [`${L.d(4)},DEPOSIT ACME CORP,RGD-DEP-TWO,200.00,200.00`], "1 line");
  });

  await check("E3", `All accounts, ${L.name}: stored; with the late entry counted it ties, so the timing sentence (no warning); the trust-cash sentence`, async () => {
    await alice.goto(allAccounts);
    await expect(alice.getByTestId("firm-list-stored")).toBeVisible({ timeout: 30_000 });
    const pos = alice.getByTestId("firm-list-late-position");
    await expect(pos).toContainText("With the late entries counted");
    const diff = (await pos.locator('dt:text-is("Difference") + dd').textContent()).replace(/[^\d,-]/g, "");
    if (diff !== "0,00") throw new Error(`difference with the late entry counted: ${diff}`);
    await expect(alice.getByTestId("firm-list-late-note")).toHaveText(TIMING);
    await expect(alice.getByTestId("firm-creditor-list-page").getByRole("alert")).toHaveCount(0);
    await expect(alice.getByTestId("firm-creditor-comparison")).toContainText(TRUST_CASH);
    await shot(alice, OUT, "05-all-accounts-stored-timing-sentence.png");
    return `difference ${diff}; ${(await alice.getByTestId("firm-list-late-note").textContent()).trim()}`;
  });

  // ── F: documents ──
  const acme = list(await ok("alice", "GET", "/api/clients")).find((c) => c.name === CLIENT);
  const matter = list(await ok("alice", "GET", "/api/matters")).find((m) => m.name === MATTER && (!m.clientId || m.clientId === acme?.id));
  note(`${CLIENT} ${acme?.id}; ${MATTER} ${matter?.id}`);

  await check("F1", `${CLIENT} (three accounts) SoA for ${L.name}: "Opening general balance"; the summary's "held in the trust banking accounts (not invested)"`, async () => {
    const t = await soaInBrowser(alice, matter.id, L.d(1), L.end, "acme");
    const summaryLine = /Of the total held in trust, held in the trust banking accounts \(not invested\): R ?350,00/;
    expectIn("preview", t.preview, ["Opening general balance", "Total held in trust, all accounts"], ["Opening balance", /general trust money/i]);
    if (!summaryLine.test(t.preview)) throw new Error("preview: summary line missing");
    expectIn("stored PDF", t.pdf, ["Opening general"], [/general trust money/i]);
    if (!summaryLine.test(t.pdf)) throw new Error("stored PDF: summary line missing");
    return t.preview.match(summaryLine)[0];
  });

  await check("F2", `${CLIENT} CTS: header "Trust accounts: {n}, listed below", no "Section 86(2) trust account"; "Opening general balance"`, async () => {
    const t = await ctsInBrowser(alice, acme.id, "acme");
    const header = /Trust accounts: \d+, listed below/;
    for (const [w, s] of [["preview", t.preview], ["stored PDF", t.pdf]]) {
      if (!header.test(s)) throw new Error(`${w}: header missing`);
      expectIn(w, s, [], ["Section 86(2) trust account", /general trust money/i]);
    }
    expectIn("preview", t.preview, ["Opening general balance"], ["Opening balance"]);
    return t.preview.match(header)[0];
  });

  const solo = {};
  await check("F3", `SoloInvest Client (API fixtures): R 20 000 into the primary account, R 5 000 placed in Invest under s86(4), ${today}`, async () => {
    const accounts = await ok("alice", "GET", "/api/trust-accounts");
    const A = accounts.find((a) => a.isPrimary ?? a.primary);
    Object.assign(solo, await apiClient("SoloInvest Client", "SoloInvest Matter"));
    await ok("alice", "POST", `/api/trust-accounts/${A.id}/transactions/deposit`, { clientId: solo.id, matterId: solo.m, amount: 20000, reference: "RGD-SI-A1", description: "obs RGD-SI-A1", transactionDate: today });
    const placed = await ok("alice", "POST", `/api/trust-accounts/${A.id}/investments`, { investmentAccountId: ids.invest, institution: "Nedbank", accountNumber: "INV-99887766", principal: 5000, interestRate: 0.07, depositDate: today, notes: "obs", investmentBasis: "CLIENT_INSTRUCTION", clientId: solo.id, matterId: solo.m });
    if (placed.awaitingApproval) await ok("bob", "POST", `/api/trust-transactions/${placed.depositTransactionId}/approve`);
    return `primary ${A.accountName}; client ${solo.id}`;
  });

  await check("F4", "SoloInvest SoA (current month): the three lines, the first reading \"Held in the trust banking account (not invested)\"", async () => {
    const t = await soaInBrowser(alice, solo.m, CUR.d(1), today, "soloinvest");
    const has = ["Held in the trust banking account (not invested): R 15 000,00", "Invested on your instruction (section 86(4)): R 5 000,00", "Total held in trust: R 20 000,00"];
    const norm = (s) => s.replace(/R (?=\d)/g, "R ").replace(/R(?=\d)/g, "R ");
    expectIn("preview", norm(t.preview), has, [/general trust money/i, "Trust balance held"]);
    expectIn("stored PDF", norm(t.pdf), has, [/general trust money/i, "Trust balance held"]);
    return has.join(" | ");
  });

  await check("F5", "SoloInvest CTS: the header as printed (one banking account) and no \"general trust money\"", async () => {
    const t = await ctsInBrowser(alice, solo.id, "soloinvest");
    expectIn("preview", t.preview, [], [/general trust money/i]);
    expectIn("stored PDF", t.pdf, [], [/general trust money/i]);
    return (t.preview.match(/Trust Account: .*?trust account|Trust accounts: \d+, listed below/) ?? ["(no header line)"])[0];
  });

  exitCode = summary();
} catch (e) {
  note(`ABORT ${e.stack ?? e}`);
  exitCode = 1;
} finally {
  for (const c of contexts) await c.close().catch(() => {});
  await browser.close().catch(() => {});
}
process.exit(exitCode);
