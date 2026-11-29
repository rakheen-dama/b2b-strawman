// Override close auto-resolve (founder ruling 2026-11-29) — OBS through the UI (real Chromium via the
// Playwright library; never the founder's Playwright-MCP Chrome). E2E mock-auth stack: firm app
// :3001, backend :8081, IDP :8090, Mailpit :8026; the portal is this worktree's production build on
// :3002 (NEXT_PUBLIC_PORTAL_API_URL=http://localhost:8081). Adapted from PR #1908's OBS script
// (qa_cycle/evidence/court-date-closed-matter-guard/scripts/obs-round2.cjs) and PR #1901's portal
// sign-in (qa_cycle/evidence/cancelled-hearings/scripts/obs.cjs).
//
// Steps (firm UI as Alice, on Website Redesign / Acme):
//   1. Court dates tab: schedule hearing A (+5 days) and hearing B (+8 days), postpone B to +12
//      (B → POSTPONED, B' SCHEDULED); add a prescription tracker (Running). Diary list (December)
//      shows A and B'. Portal (Mailpit magic link) lists A as upcoming.
//   2. Close matter → gates fail on the court dates + prescription → tick override: the dialog says
//      "Closing will cancel 3 open court dates and stop 1 running prescription tracker. …"; close.
//   3. Court dates tab: A, B, B' CANCELLED with Cancellation reason "Matter closed"; tracker
//      "Stopped – matter closed". Diary list: A and B' gone. Portal: A shows Cancelled.
//   4. Reopen the matter through the UI: A, B, B' stay Cancelled; the tracker stays Stopped and
//      offers no Interrupt.
// Restore: the matter is ACTIVE again (step 4, or reopened in finally). CANCELLED/STOPPED are
// terminal by design, so those rows are residue; the stack is wiped (e2e-down) after OBS.
// No SQL; the only non-UI calls are read-only GETs (matters, court dates, trackers, audit, Mailpit,
// /portal/deadlines).
const path = require("path");
const fs = require("fs");
const { execSync } = require("child_process");

const W = path.resolve(__dirname, "../../../..");
const { chromium } = require(path.join(W, "frontend/node_modules/@playwright/test"));
const APP = "http://localhost:3001";
const API = "http://localhost:8081";
const IDP = "http://localhost:8090";
const PORTAL = "http://localhost:3002";
const MAILPIT = "http://localhost:8026";
const ORG = "e2e-test-org";
const EMAIL = "contact@acme.example.com";
const MATTER = "Website Redesign";
const OUT = path.resolve(__dirname, "..");
const RUN = Date.now().toString(36);
const JUSTIFICATION = `OBS override-close ${RUN}: closing with hearings and a tracker still open.`;
const LINE =
  "Closing will cancel 3 open court dates and stop 1 running prescription tracker. Reopening the matter will not restore them.";

const esc = (t) => t.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
const cell = (page, text) => page.locator("td", { hasText: new RegExp(`^${esc(text)}$`) });
const courtRow = (page, name) => page.getByTestId("court-date-list").locator("tbody").filter({ has: cell(page, name) });
const dateIn = (zone, at) =>
  new Intl.DateTimeFormat("en-CA", { timeZone: zone, year: "numeric", month: "2-digit", day: "2-digit" }).format(at);
const addDays = (iso, n) => {
  const [y, m, d] = iso.split("-").map(Number);
  return new Date(Date.UTC(y, m - 1, d + n)).toISOString().slice(0, 10);
};

const out = { startedAt: new Date().toISOString(), gitHead: execSync("git rev-parse HEAD", { cwd: W }).toString().trim(), run: RUN, steps: [], console: [], checks: [], api: {}, ui: {}, portal: {}, restore: {} };
const check = (name, ok, detail) => out.checks.push({ name, ok: !!ok, detail });
const step = (s) => out.steps.push(`${new Date().toISOString()} ${s}`);
const save = () => fs.writeFileSync(path.join(OUT, "obs.json"), JSON.stringify(out, null, 2));
const shot = (page, name) => page.screenshot({ path: path.join(OUT, `obs-${name}.png`), fullPage: true, animations: "disabled" });

async function firmToken() {
  const r = await fetch(`${IDP}/token`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ userId: "user_e2e_alice", orgId: "org_e2e_test", orgSlug: ORG, orgRole: "org:owner" }),
  });
  return (await r.json()).access_token;
}
let TOKEN = null;
async function apiGet(p) {
  const r = await fetch(`${API}${p}`, { headers: { Authorization: `Bearer ${TOKEN}` } });
  if (!r.ok) throw new Error(`GET ${p} -> ${r.status}`);
  return r.json();
}
const watch = (page, tag) => {
  page.on("console", (m) => m.type() === "error" && out.console.push(`[${tag}] ${m.text().slice(0, 300)}`));
  page.on("pageerror", (e) => out.console.push(`[${tag}] ${String(e).slice(0, 300)}`));
};

async function firmLogin(browser) {
  const ctx = await browser.newContext({ viewport: { width: 1440, height: 900 }, timezoneId: "Africa/Johannesburg" });
  const page = await ctx.newPage();
  watch(page, "firm");
  await page.goto(`${APP}/mock-login`, { waitUntil: "load" });
  await page.getByRole("button", { name: "Sign In", exact: true }).click();
  await page.waitForURL(/\/org\/.*\/dashboard/, { timeout: 60000 });
  return page;
}

const mailIds = async () => {
  const r = await fetch(`${MAILPIT}/api/v1/search?query=${encodeURIComponent(`to:${EMAIL}`)}`);
  return ((await r.json()).messages || []).map((m) => ({ id: m.ID, subject: m.Subject }));
};
async function portalLogin(browser) {
  const ctx = await browser.newContext({ viewport: { width: 1280, height: 1400 }, timezoneId: "Africa/Johannesburg" });
  const page = await ctx.newPage();
  watch(page, "portal");
  const before = (await mailIds()).map((m) => m.id);
  await page.goto(`${PORTAL}/login`, { waitUntil: "load" });
  await page.getByLabel("Email address").fill(EMAIL);
  const resP = page.waitForResponse((r) => r.request().method() === "POST" && r.url().endsWith("/portal/auth/request-link"));
  await page.getByRole("button", { name: "Send Magic Link" }).click();
  const res = await resP;
  if (res.status() !== 200) throw new Error(`request-link -> ${res.status()} (429 = per-email cap)`);
  await page.getByText("Check your email.").waitFor({ timeout: 15000 });
  let mail = null;
  for (let i = 0; i < 30 && !mail; i++) {
    mail = (await mailIds()).find((m) => !before.includes(m.id) && m.subject.startsWith("Your portal access link from"));
    if (!mail) await page.waitForTimeout(1000);
  }
  if (!mail) throw new Error("no magic-link email in Mailpit");
  const detail = await (await fetch(`${MAILPIT}/api/v1/message/${mail.id}`)).json();
  const href = (detail.HTML.match(/href="([^"]*\/auth\/exchange\?[^"]+)"/) || [])[1].replace(/&amp;/g, "&");
  const u = new URL(href);
  await page.goto(`${PORTAL}${u.pathname}${u.search}`);
  await page.getByRole("heading", { name: "Your matters" }).waitFor({ timeout: 30000 });
  step(`portal sign-in via /login + Mailpit message ${mail.id} → /matters`);
  out.portal.mailpitMessageId = mail.id;
  return page;
}

/** Portal Diary dates with the given Status filter value; returns the rendered rows. */
async function portalRows(portal, filterLabel, tag) {
  const isGet = (r) => new URL(r.url()).pathname === "/portal/deadlines" && r.request().method() === "GET";
  const firstP = portal.waitForResponse(isGet, { timeout: 30000 });
  await portal.goto(`${PORTAL}/deadlines`, { waitUntil: "load" });
  await portal.getByRole("heading", { level: 1, name: "Diary dates" }).waitFor();
  await firstP;
  if (filterLabel) {
    const resP = portal.waitForResponse(isGet, { timeout: 30000 });
    await portal.locator("#deadline-status-filter").selectOption({ label: filterLabel });
    await resP;
  }
  await portal.waitForTimeout(1500);
  const rows = await portal.locator('[data-testid^="deadline-row-"]').evaluateAll((els) =>
    els.map((e) => ({ testid: e.getAttribute("data-testid"), text: e.innerText.replace(/\s+/g, " ").trim() })),
  );
  await shot(portal, `portal-${tag}`);
  return rows;
}

async function openCourtTab(firm, matterId) {
  await firm.goto(`${APP}/org/${ORG}/matters/${matterId}?tab=court-dates`, { waitUntil: "load" });
  await firm.getByTestId("project-court-dates-tab").waitFor({ timeout: 30000 });
  // The list renders only once the matter has a court date (else the empty state).
  await firm.getByTestId("prescription-tracker-list").waitFor({ timeout: 30000 });
  await firm.waitForTimeout(1000);
}
async function createHearing(firm, date, courtName) {
  await firm.getByTestId("create-court-date-trigger").click();
  const dialog = firm.getByTestId("create-court-date-dialog");
  await dialog.waitFor();
  const matterSelect = dialog.getByLabel("Matter");
  await matterSelect.locator("option", { hasText: MATTER }).first().waitFor({ state: "attached", timeout: 15000 });
  const opt = await matterSelect.locator("option").evaluateAll((os, name) => os.map((o) => o.textContent).find((t) => t.includes(name)), MATTER);
  await matterSelect.selectOption({ label: opt });
  await dialog.getByLabel("Type").selectOption("HEARING");
  await dialog.getByLabel("Date", { exact: true }).fill(date);
  await dialog.getByLabel("Court Name").fill(courtName);
  await dialog.getByRole("button", { name: "Schedule Court Date" }).click();
  await dialog.waitFor({ state: "hidden", timeout: 15000 });
  await courtRow(firm, courtName).first().waitFor({ timeout: 15000 });
}
async function postponeHearing(firm, courtName, newDate) {
  const row = courtRow(firm, courtName).first();
  await row.getByRole("button", { name: "Actions" }).click();
  await firm.getByRole("menuitem", { name: "Postpone" }).click();
  const dlg = firm.getByTestId("postpone-dialog");
  await dlg.waitFor();
  await dlg.getByLabel("New Date").fill(newDate);
  await dlg.getByLabel("Reason").fill(`OBS ${RUN}: judge unavailable`);
  await dlg.getByRole("button", { name: "Postpone", exact: true }).click();
  await dlg.waitFor({ state: "hidden", timeout: 15000 });
  await courtRow(firm, courtName).nth(1).waitFor({ timeout: 15000 });
}
async function createTracker(firm, causeDate) {
  await firm.getByTestId("prescription-tracker-list").getByTestId("create-prescription-trigger").click();
  const dialog = firm.getByTestId("create-prescription-dialog");
  await dialog.waitFor();
  await dialog.getByLabel("Cause of Action Date").fill(causeDate);
  await dialog.getByLabel("Prescription Type").selectOption("GENERAL_3Y");
  await dialog.getByRole("button", { name: "Create Tracker" }).click();
  await dialog.waitFor({ state: "hidden", timeout: 15000 });
}
async function uncheck(scope, testId) {
  const box = scope.getByTestId(testId);
  if ((await box.count()) && (await box.getAttribute("data-state")) === "checked") await box.click();
}
async function matterStatus(id) {
  return (await apiGet(`/api/matters/${id}`)).status;
}
async function courtDates(matterId) {
  const page = await apiGet(`/api/court-dates?matterId=${matterId}&size=100`);
  return page.content;
}
async function trackers(matterId) {
  const page = await apiGet(`/api/prescription-trackers?matterId=${matterId}&size=100`);
  return page.content;
}
/** What the Court dates tab shows for a court date: status cell text + the outcome line. */
async function uiCourtDate(firm, id) {
  const body = firm.getByTestId("court-date-list").locator("tbody").filter({ has: firm.getByTestId(`court-date-outcome-${id}`) });
  const outcome = firm.getByTestId(`court-date-outcome-${id}`);
  return {
    outcome: (await outcome.count()) ? (await outcome.innerText()).replace(/\s+/g, " ").trim() : null,
    row: (await body.count()) ? (await body.first().innerText()).replace(/\s+/g, " ").trim() : null,
  };
}
async function uiTracker(firm, id) {
  const row = firm.getByTestId(`prescription-tracker-row-${id}`);
  return {
    text: (await row.innerText()).replace(/\s+/g, " ").trim(),
    interrupt: await row.getByRole("button", { name: "Interrupt" }).count(),
  };
}
async function diaryCourtRows(firm, from, names) {
  await firm.goto(`${APP}/org/${ORG}/diary?view=list&from=${from}&feeEarner=all`, { waitUntil: "load" });
  await firm.getByTestId("diary-range").first().waitFor({ timeout: 30000 });
  await firm.waitForTimeout(1500);
  const rows = await firm.locator('[data-testid^="diary-list-row-"]').evaluateAll((els) => els.map((e) => e.innerText.replace(/\s+/g, " ").trim()));
  return names.map((n) => ({ name: n, rows: rows.filter((t) => t.includes(n)).length }));
}

async function closeMatterInUi(firm, matterId) {
  await firm.goto(`${APP}/org/${ORG}/matters/${matterId}`, { waitUntil: "load" });
  await firm.getByTestId("close-matter-btn").click();
  const dialog = firm.getByTestId("matter-closure-dialog");
  await dialog.getByTestId("matter-closure-step-1").waitFor();
  await dialog.getByTestId("matter-closure-report").waitFor({ timeout: 30000 });
  out.ui.closureGateFails = await dialog.locator("[data-testid^='matter-closure-gate-fail-']").evaluateAll((els) => els.map((e) => e.getAttribute("data-testid")));
  await shot(firm, "2a-close-matter-gates");
  await dialog.getByTestId("matter-closure-next-btn").click();
  const step2 = dialog.getByTestId("matter-closure-step-2");
  await step2.waitFor();
  await uncheck(step2, "matter-closure-generate-letter-checkbox");
  await uncheck(step2, "matter-closure-generate-soa-checkbox");
  out.ui.lineBeforeOverride = await step2.getByTestId("matter-closure-override-auto-resolve").count();
  await step2.getByTestId("matter-closure-override-toggle").click();
  const line = step2.getByTestId("matter-closure-override-auto-resolve");
  await line.waitFor({ timeout: 10000 });
  out.ui.dialogLine = (await line.innerText()).trim();
  await step2.getByTestId("matter-closure-override-justification-input").fill(JUSTIFICATION);
  await line.scrollIntoViewIfNeeded();
  await shot(firm, "2b-close-matter-override-line");
  await step2.getByTestId("matter-closure-confirm-close-btn").click();
  await dialog.waitFor({ state: "hidden", timeout: 30000 });
  await firm.getByTestId("reopen-matter-btn").waitFor({ timeout: 15000 });
}
async function reopenMatterInUi(firm, matterId) {
  await firm.goto(`${APP}/org/${ORG}/matters/${matterId}`, { waitUntil: "load" });
  await firm.getByTestId("reopen-matter-btn").click();
  const dialog = firm.getByTestId("matter-reopen-dialog");
  await dialog.waitFor();
  await dialog.getByTestId("matter-reopen-notes-input").fill(`OBS override-close ${RUN}: reopened to check nothing is restored.`);
  await dialog.getByTestId("matter-reopen-confirm-btn").click();
  await dialog.waitFor({ state: "hidden", timeout: 30000 });
  await firm.getByTestId("close-matter-btn").waitFor({ timeout: 30000 });
}

(async () => {
  const browser = await chromium.launch();
  let firm = null;
  let matter = null;
  try {
    TOKEN = await firmToken();
    const mb = await apiGet(`/api/matters`);
    matter = (Array.isArray(mb) ? mb : mb.content || []).find((m) => m.name === MATTER);
    out.matter = { id: matter.id, name: matter.name, before: matter.status };
    const today = dateIn("Africa/Johannesburg", new Date());
    const A = `OBS-A Court ${RUN}`;
    const B = `OBS-B Court ${RUN}`;
    const dA = addDays(today, 5);
    const dB = addDays(today, 8);
    const dB2 = addDays(today, 12);
    const diaryFrom = `${dA.slice(0, 7)}-01`;
    out.dates = { today, dA, dB, dB2, diaryFrom };

    // 1. Fixtures through the firm UI.
    firm = await firmLogin(browser);
    await openCourtTab(firm, matter.id);
    await createHearing(firm, dA, A);
    await createHearing(firm, dB, B);
    await postponeHearing(firm, B, dB2);
    await createTracker(firm, addDays(today, -365));
    step("created hearing A, hearing B, postponed B, tracker (firm UI)");
    const cds = (await courtDates(matter.id)).filter((c) => c.courtName === A || c.courtName === B);
    const hA = cds.find((c) => c.courtName === A);
    const hB = cds.find((c) => c.courtName === B && c.status === "POSTPONED");
    const hB2 = cds.find((c) => c.courtName === B && c.status === "SCHEDULED");
    const tr = (await trackers(matter.id)).filter((t) => t.status === "RUNNING" || t.status === "WARNED");
    out.api.before = { courtDates: cds.map((c) => ({ id: c.id, courtName: c.courtName, date: c.scheduledDate, status: c.status })), openTrackers: tr.map((t) => ({ id: t.id, status: t.status })) };
    check("before: A SCHEDULED, B POSTPONED, B' SCHEDULED", hA?.status === "SCHEDULED" && hB && hB2, out.api.before.courtDates);
    check("before: exactly 1 running tracker on the matter", tr.length === 1, out.api.before.openTrackers);
    const T = tr[0];
    await openCourtTab(firm, matter.id);
    await shot(firm, "1a-court-dates-before");
    out.ui.trackerBefore = await uiTracker(firm, T.id);
    check("before: tracker shows Running", /Running/.test(out.ui.trackerBefore.text), out.ui.trackerBefore.text);
    out.ui.diaryBefore = await diaryCourtRows(firm, diaryFrom, [A, B]);
    await shot(firm, "1b-diary-before");
    // The Diary lists open court dates (SCHEDULED and POSTPONED): A once, B twice (B and B').
    check("before: Diary lists A once and B twice (postponed B + B')", out.ui.diaryBefore[0].rows === 1 && out.ui.diaryBefore[1].rows === 2, out.ui.diaryBefore);

    const portal = await portalLogin(browser);
    out.portal.before = await portalRows(portal, null, "1c-before-all");
    const pA = (rows) => rows.find((r) => r.testid === `deadline-row-COURT_DATE-${hA.id}`);
    check("before: portal lists A (not cancelled)", pA(out.portal.before) && !/Cancelled/.test(pA(out.portal.before).text), pA(out.portal.before));

    // 2. Close with override through the UI.
    await closeMatterInUi(firm, matter.id);
    out.matter.afterClose = await matterStatus(matter.id);
    check("dialog: no auto-resolve line before override is ticked", out.ui.lineBeforeOverride === 0, out.ui.lineBeforeOverride);
    check("dialog: states what the override close will do", out.ui.dialogLine === LINE, out.ui.dialogLine);
    check("gates failing include court dates + prescriptions", ["matter-closure-gate-fail-NO_OPEN_COURT_DATES", "matter-closure-gate-fail-NO_OPEN_PRESCRIPTIONS"].every((g) => (out.ui.closureGateFails || []).includes(g)), out.ui.closureGateFails);
    check("closed through the UI (override): CLOSED", out.matter.afterClose === "CLOSED", out.matter.afterClose);

    // 3. Effects.
    await openCourtTab(firm, matter.id);
    await shot(firm, "3a-court-dates-after-close");
    out.ui.afterClose = { A: await uiCourtDate(firm, hA.id), B: await uiCourtDate(firm, hB.id), B2: await uiCourtDate(firm, hB2.id), T: await uiTracker(firm, T.id) };
    for (const [k, v] of Object.entries({ A: out.ui.afterClose.A, B: out.ui.afterClose.B, "B'": out.ui.afterClose.B2 })) {
      check(`after close: ${k} Cancelled, reason "Matter closed" (tab)`, /Cancelled/.test(v.row || "") && /Cancellation reason/.test(v.outcome || "") && /Matter closed/.test(v.outcome || ""), v);
    }
    check("after close: tracker 'Stopped – matter closed', no Interrupt", /Stopped – matter closed/.test(out.ui.afterClose.T.text) && out.ui.afterClose.T.interrupt === 0, out.ui.afterClose.T);
    const after = await courtDates(matter.id);
    out.api.afterClose = after.filter((c) => [hA.id, hB.id, hB2.id].includes(c.id)).map((c) => ({ id: c.id, status: c.status, outcome: c.outcome }));
    check("after close (API): A, B, B' CANCELLED / Matter closed", out.api.afterClose.length === 3 && out.api.afterClose.every((c) => c.status === "CANCELLED" && c.outcome === "Matter closed"), out.api.afterClose);
    out.api.trackerAfterClose = (await apiGet(`/api/prescription-trackers/${T.id}`)).status;
    check("after close (API): tracker STOPPED", out.api.trackerAfterClose === "STOPPED", out.api.trackerAfterClose);
    out.api.audit = {};
    for (const [k, id] of Object.entries({ A: hA.id, B: hB.id, B2: hB2.id })) {
      out.api.audit[k] = (await apiGet(`/api/audit-events?entityType=court_date&entityId=${id}&eventType=court_date.cancelled`)).content.map((e) => e.details);
    }
    out.api.audit.T = (await apiGet(`/api/audit-events?entityType=prescription_tracker&entityId=${T.id}&eventType=prescription_tracker.stopped`)).content.map((e) => e.details);
    check("audit: one row per entry with reason + closure_log_id", Object.values(out.api.audit).every((a) => a.length === 1 && a[0].reason === "Matter closed" && a[0].closure_log_id), out.api.audit);
    out.ui.diaryAfterClose = await diaryCourtRows(firm, diaryFrom, [A, B]);
    await shot(firm, "3b-diary-after-close");
    check("after close: Diary no longer lists A, B or B'", out.ui.diaryAfterClose.every((d) => d.rows === 0), out.ui.diaryAfterClose);
    out.portal.afterAll = await portalRows(portal, null, "3c-after-all");
    out.portal.afterCancelled = await portalRows(portal, "Cancelled", "3d-after-cancelled-filter");
    check("portal: A shows Cancelled (All statuses)", pA(out.portal.afterAll) && /Cancelled/.test(pA(out.portal.afterAll).text), pA(out.portal.afterAll));
    check("portal: A listed under the Cancelled filter", !!pA(out.portal.afterCancelled), pA(out.portal.afterCancelled));
    check("portal: no prescription row for the stopped tracker", !out.portal.afterAll.some((r) => r.testid === `deadline-row-PRESCRIPTION_TRACKER-${T.id}`), out.portal.afterAll.map((r) => r.testid));

    // 4. Reopen: nothing is restored.
    await reopenMatterInUi(firm, matter.id);
    out.matter.afterReopen = await matterStatus(matter.id);
    check("reopened through the UI: ACTIVE", out.matter.afterReopen === "ACTIVE", out.matter.afterReopen);
    await openCourtTab(firm, matter.id);
    await shot(firm, "4-court-dates-after-reopen");
    out.ui.afterReopen = { A: await uiCourtDate(firm, hA.id), B2: await uiCourtDate(firm, hB2.id), T: await uiTracker(firm, T.id) };
    check("after reopen: A and B' stay Cancelled", /Cancelled/.test(out.ui.afterReopen.A.row || "") && /Cancelled/.test(out.ui.afterReopen.B2.row || ""), out.ui.afterReopen);
    check("after reopen: tracker stays Stopped, no Interrupt", /Stopped – matter closed/.test(out.ui.afterReopen.T.text) && out.ui.afterReopen.T.interrupt === 0, out.ui.afterReopen.T);
  } catch (e) {
    out.error = String(e && e.stack ? e.stack : e);
    if (firm) await shot(firm, "error").catch(() => {});
  } finally {
    try {
      if (matter && (await matterStatus(matter.id)) === "CLOSED") {
        await reopenMatterInUi(firm, matter.id);
        out.restore.reopenedInFinally = true;
      }
      out.restore.matterStatus = matter ? await matterStatus(matter.id) : null;
    } catch (e) {
      out.restore.error = String(e);
    }
    out.finishedAt = new Date().toISOString();
    out.passed = out.checks.filter((c) => c.ok).length;
    out.total = out.checks.length;
    save();
    await browser.close();
    console.log(`OBS ${out.passed}/${out.total}${out.error ? " ERROR " + out.error.split("\n")[0] : ""}`);
    process.exit(out.error || out.passed !== out.total ? 1 : 0);
  }
})();
