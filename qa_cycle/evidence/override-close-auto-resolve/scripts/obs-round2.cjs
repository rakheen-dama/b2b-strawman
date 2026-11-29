// Override close auto-resolve — OBS round 2 (fix round on PR #1913, founder ruling 2026-11-29: a
// tracker past its last day becomes EXPIRED, an in-date one STOPPED; Days left "—" on finished
// trackers). Through the firm UI as Alice on Website Redesign, E2E mock-auth stack (:3001/:8081).
// Helpers copied from obs.cjs (round 1).
//   1. Court dates tab: schedule one hearing (+5 days) and add one in-date General (3yr) tracker
//      (cause of action a year ago). Also try a second tracker whose cause of action is 3 years and
//      10 days ago: the create stores it RUNNING (only the daily job flips stored status), and its
//      last day to serve has passed, so the API already reports it EXPIRED (computed) while the
//      gate counts it (stored RUNNING) — the past-dated stored-RUNNING case, reached through the UI.
//   2. Close matter with override: the dialog says "Closing will cancel 1 open court date, stop 1
//      prescription tracker and mark 1 as expired (its last day has passed). Reopening …".
//   3. The hearing reads Cancelled ("Matter closed"); the in-date tracker "Stopped – matter closed"
//      with Days left "—" (no countdown colour) and no Interrupt; audit prescription_tracker.stopped.
//      The prescribed one reads Expired, audit prescription_tracker.expired.
//   4. Reopen through the UI: ACTIVE; the tracker stays Stopped with Days left "—"; the Expired one
//      still offers Interrupt (service on or before its last day).
// No SQL; non-UI calls are read-only GETs.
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
const LINE_UNUSED =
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
const save = () => fs.writeFileSync(path.join(OUT, "obs-r2.json"), JSON.stringify(out, null, 2));
const shot = (page, name) => page.screenshot({ path: path.join(OUT, `obs-r2-${name}.png`), fullPage: true, animations: "disabled" });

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

const LINE2 = "Closing will cancel 1 open court date, stop 1 prescription tracker and mark 1 as expired (its last day has passed). Reopening the matter will not restore them.";
async function daysLeft(firm, id) {
  const span = firm.getByTestId(`prescription-tracker-row-${id}`).getByRole("cell").nth(4).locator("span");
  const cls = (await span.getAttribute("class")) || "";
  return { text: (await span.innerText()).trim(), countdownColour: /text-(red|amber)-600/.test(cls), cls };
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
    const A = `OBS2-A Court ${RUN}`;
    const dA = addDays(today, 5);
    out.dates = { today, dA };

    firm = await firmLogin(browser);
    await openCourtTab(firm, matter.id);
    await createHearing(firm, dA, A);
    const existing = new Set((await trackers(matter.id)).map((t) => t.id));
    await createTracker(firm, addDays(today, -365));
    await createTracker(firm, addDays(addDays(today, -10), -3 * 365 - 1));
    step("created hearing A, an in-date tracker and a prescribed one (firm UI)");
    const hA = (await courtDates(matter.id)).find((c) => c.courtName === A);
    const mine = (await trackers(matter.id)).filter((t) => !existing.has(t.id));
    out.api.before = { hearing: hA && { id: hA.id, status: hA.status }, newTrackers: mine.map((t) => ({ id: t.id, status: t.status, prescriptionDate: t.prescriptionDate })) };
    const T = mine.find((t) => t.prescriptionDate >= today);
    const X = mine.find((t) => t.prescriptionDate < today);
    check("before: hearing SCHEDULED; one in-date tracker (Running/Warned), one past its last day (computed EXPIRED)", hA?.status === "SCHEDULED" && T && /RUNNING|WARNED/.test(T.status) && X && X.status === "EXPIRED", out.api.before);
    await openCourtTab(firm, matter.id);
    out.ui.trackerBefore = { ...(await uiTracker(firm, T.id)), daysLeft: await daysLeft(firm, T.id) };
    await shot(firm, "1-court-dates-before");
    check("before: tracker Running with a numeric Days left", /Running/.test(out.ui.trackerBefore.text) && /^\d+$/.test(out.ui.trackerBefore.daysLeft.text), out.ui.trackerBefore);
    const ev = await apiGet(`/api/matters/${matter.id}/closure/evaluate`);
    out.api.prescriptionGate = ev.gates.find((g) => g.code === "NO_OPEN_PRESCRIPTIONS");
    check("evaluate: prescription gate counts both (stored RUNNING): count 2, expiredCount 1", out.api.prescriptionGate && !out.api.prescriptionGate.passed && out.api.prescriptionGate.detail.count === 2 && out.api.prescriptionGate.detail.expiredCount === 1, out.api.prescriptionGate);

    await closeMatterInUi(firm, matter.id);
    out.matter.afterClose = await matterStatus(matter.id);
    check("dialog: no line before override is ticked", out.ui.lineBeforeOverride === 0, out.ui.lineBeforeOverride);
    check("dialog: cancel 1 court date, stop 1 tracker, mark 1 as expired", out.ui.dialogLine === LINE2, out.ui.dialogLine);
    check("closed with override: CLOSED", out.matter.afterClose === "CLOSED", out.matter.afterClose);

    await openCourtTab(firm, matter.id);
    await shot(firm, "3-court-dates-after-close");
    out.ui.afterClose = { A: await uiCourtDate(firm, hA.id), T: await uiTracker(firm, T.id), daysLeft: await daysLeft(firm, T.id) };
    check('after close: hearing Cancelled, reason "Matter closed"', /Cancelled/.test(out.ui.afterClose.A.row || "") && /Matter closed/.test(out.ui.afterClose.A.outcome || ""), out.ui.afterClose.A);
    check("after close: tracker 'Stopped – matter closed', no Interrupt", /Stopped – matter closed/.test(out.ui.afterClose.T.text) && out.ui.afterClose.T.interrupt === 0, out.ui.afterClose.T);
    check('after close: Days left "—", no countdown colour', out.ui.afterClose.daysLeft.text === "—" && !out.ui.afterClose.daysLeft.countdownColour, out.ui.afterClose.daysLeft);
    out.api.trackerAfterClose = (await apiGet(`/api/prescription-trackers/${T.id}`)).status;
    check("after close (API): tracker STOPPED", out.api.trackerAfterClose === "STOPPED", out.api.trackerAfterClose);
    out.api.auditStopped = (await apiGet(`/api/audit-events?entityType=prescription_tracker&entityId=${T.id}&eventType=prescription_tracker.stopped`)).content.map((e) => e.details);
    out.api.auditExpired = (await apiGet(`/api/audit-events?entityType=prescription_tracker&entityId=${T.id}&eventType=prescription_tracker.expired`)).content.map((e) => e.details);
    check("audit: in-date tracker has one prescription_tracker.stopped row, no expired row", out.api.auditStopped.length === 1 && out.api.auditStopped[0].reason === "Matter closed" && out.api.auditExpired.length === 0, { stopped: out.api.auditStopped, expired: out.api.auditExpired });
    out.ui.expiredAfterClose = { ...(await uiTracker(firm, X.id)), daysLeft: await daysLeft(firm, X.id) };
    check('after close: prescribed tracker reads Expired, Days left "—"', /Expired/.test(out.ui.expiredAfterClose.text) && out.ui.expiredAfterClose.daysLeft.text === "—" && !out.ui.expiredAfterClose.daysLeft.countdownColour, out.ui.expiredAfterClose);
    out.api.auditX = {
      expired: (await apiGet(`/api/audit-events?entityType=prescription_tracker&entityId=${X.id}&eventType=prescription_tracker.expired`)).content.map((e) => e.details),
      stopped: (await apiGet(`/api/audit-events?entityType=prescription_tracker&entityId=${X.id}&eventType=prescription_tracker.stopped`)).content.map((e) => e.details),
    };
    check('audit: prescribed tracker has one prescription_tracker.expired row ("Prescribed before matter closed"), no stopped row', out.api.auditX.expired.length === 1 && out.api.auditX.expired[0].reason === "Prescribed before matter closed" && out.api.auditX.expired[0].closure_log_id && out.api.auditX.stopped.length === 0, out.api.auditX);

    await reopenMatterInUi(firm, matter.id);
    out.matter.afterReopen = await matterStatus(matter.id);
    check("reopened through the UI: ACTIVE", out.matter.afterReopen === "ACTIVE", out.matter.afterReopen);
    await openCourtTab(firm, matter.id);
    await shot(firm, "4-court-dates-after-reopen");
    out.ui.afterReopen = { A: await uiCourtDate(firm, hA.id), T: await uiTracker(firm, T.id), daysLeft: await daysLeft(firm, T.id) };
    check('after reopen: hearing Cancelled, tracker Stopped, Days left "—", no Interrupt', /Cancelled/.test(out.ui.afterReopen.A.row || "") && /Stopped – matter closed/.test(out.ui.afterReopen.T.text) && out.ui.afterReopen.T.interrupt === 0 && out.ui.afterReopen.daysLeft.text === "—", out.ui.afterReopen);
    out.ui.expiredAfterReopen = await uiTracker(firm, X.id);
    check("after reopen: the Expired tracker still offers Interrupt", /Expired/.test(out.ui.expiredAfterReopen.text) && out.ui.expiredAfterReopen.interrupt === 1, out.ui.expiredAfterReopen);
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
    console.log(`OBS-R2 ${out.passed}/${out.total}${out.error ? " ERROR " + out.error.split("\n")[0] : ""}`);
    process.exit(out.error || out.passed !== out.total ? 1 : 0);
  }
})();
