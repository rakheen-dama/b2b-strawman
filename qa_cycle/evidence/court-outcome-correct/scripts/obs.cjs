// D-132 correct a recorded court-date outcome — OBS through the UI (real Chromium via the Playwright
// library; never the founder's Playwright-MCP Chrome). E2E mock-auth stack: firm app :3001, backend
// :8081, IDP :8090, Mailpit :8026; the portal is this worktree's production build on :3002
// (NEXT_PUBLIC_PORTAL_API_URL=http://localhost:8081). Modelled on PR #1901's OBS script
// (qa_cycle/evidence/cancelled-hearings/scripts/obs.cjs).
//
// Fixtures (firm UI, Alice) on Website Redesign (Acme) → Court dates tab, each with firm-only judge and
// description text, journalled as it is created:
//   A "scheduled"  HEARING on SA-today +3 → Record Outcome (firm-only text 1) → Edit Outcome (text 2)
//                  → Reopen → Cancel.       Portal: Due soon → Completed → Completed (unchanged, no
//                  outcome text) → Due soon → Cancelled.
//   B "postponed"  HEARING on SA-today +5 → Postpone to +30 → Record Outcome on the original → Reopen.
//                  Portal: the original never comes back; the replacement row is unchanged.
// Readings: the firm list (status badge, Actions menu items), the Edit Outcome dialog's prefilled
// text, the Reopen confirmation, the firm audit trail (entity filter, expanded details) and the
// matter Activity tab; the portal Diary dates page with each Status filter picked in the UI, the
// detail panel, and the portal API rows (read-only GET) compared by id.
// Restore (finally): open fixtures are cancelled through the UI. CANCELLED is terminal, so the rows
// are residue; the stack is wiped (e2e-down) after OBS. No SQL; the only non-UI calls are read-only
// (GET /api/matters, Mailpit, GET /portal/deadlines).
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
const JUDGE = `Judge FIRMONLY-${RUN}`;
const DESCRIPTION = `FIRMONLY-DESC privileged strategy ${RUN}`;
const OUTCOME_1 = `FIRMONLY-OUTCOME-1 judgment for plaintiff ${RUN}`;
const OUTCOME_2 = `FIRMONLY-OUTCOME-2 absolution from the instance ${RUN}`;
const OUTCOME_B = `FIRMONLY-OUTCOME-B struck from the roll ${RUN}`;
const POSTPONE_REASON = `FIRMONLY-POSTPONE roll full ${RUN}`;
const CANCEL_REASON = `FIRMONLY-CANCEL settled ${RUN}`;
const FIRM_ONLY = [JUDGE, DESCRIPTION, OUTCOME_1, OUTCOME_2, OUTCOME_B, POSTPONE_REASON, CANCEL_REASON];
const LABELS = { ALL: "All statuses", UPCOMING: "Upcoming", DUE_SOON: "Due soon", OVERDUE: "Overdue", COMPLETED: "Completed", CANCELLED: "Cancelled" };

const esc = (t) => t.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
const cell = (page, text) => page.locator("td", { hasText: new RegExp(`^${esc(text)}$`) });
const courtRow = (page, name, date) => {
  let r = page.getByTestId("court-date-list").locator("tr").filter({ has: cell(page, name) });
  if (date) r = r.filter({ has: cell(page, date) });
  return r;
};
const dateIn = (zone, at) =>
  new Intl.DateTimeFormat("en-CA", { timeZone: zone, year: "numeric", month: "2-digit", day: "2-digit" }).format(at);
const addDays = (iso, n) => {
  const [y, m, d] = iso.split("-").map(Number);
  return new Date(Date.UTC(y, m - 1, d + n)).toISOString().slice(0, 10);
};

const out = { startedAt: new Date().toISOString(), gitHead: execSync("git rev-parse HEAD", { cwd: W }).toString().trim(), run: RUN, journal: [], steps: [], console: [], checks: [], readings: [], firm: {}, restore: {}, deferred: [] };
const check = (name, ok, detail) => out.checks.push({ name, ok: !!ok, detail });
const step = (s) => out.steps.push(`${new Date().toISOString()} ${s}`);
const save = () => fs.writeFileSync(path.join(OUT, "obs.json"), JSON.stringify(out, null, 2));
const shot = (page, name) => page.screenshot({ path: path.join(OUT, `obs-${name}.png`), fullPage: true, animations: "disabled" });
const noFirmOnly = (v) => FIRM_ONLY.every((s) => !JSON.stringify(v).includes(s));

async function firmToken() {
  const r = await fetch(`${IDP}/token`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ userId: "user_e2e_alice", orgId: "org_e2e_test", orgSlug: ORG, orgRole: "org:owner" }),
  });
  return (await r.json()).access_token;
}
const watch = (page, tag) => {
  page.on("console", (m) => m.type() === "error" && out.console.push(`[${tag}] ${m.text().slice(0, 300)}`));
  page.on("pageerror", (e) => out.console.push(`[${tag}] ${String(e).slice(0, 300)}`));
};
const mailIds = async () => {
  const r = await fetch(`${MAILPIT}/api/v1/search?query=${encodeURIComponent(`to:${EMAIL}`)}`);
  return ((await r.json()).messages || []).map((m) => ({ id: m.ID, subject: m.Subject }));
};
async function portalDeadlines(jwt, qs = "") {
  const r = await fetch(`${API}/portal/deadlines${qs}`, { headers: { Authorization: `Bearer ${jwt}` } });
  if (!r.ok) throw new Error(`GET /portal/deadlines${qs} -> ${r.status}`);
  return r.json();
}
const keyOf = (d) => `${d.sourceEntity}-${d.id}`;

async function firmLogin(browser) {
  const ctx = await browser.newContext({ viewport: { width: 1440, height: 900 }, timezoneId: "Africa/Johannesburg" });
  const page = await ctx.newPage();
  watch(page, "firm");
  await page.goto(`${APP}/mock-login`, { waitUntil: "load" });
  await page.getByRole("button", { name: "Sign In", exact: true }).click();
  await page.waitForURL(/\/org\/.*\/dashboard/, { timeout: 60000 });
  return page;
}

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
  const jwt = await page.evaluate(() => localStorage.getItem("portal_jwt"));
  return { page, jwt };
}

const isDeadlinesGet = (r) => new URL(r.url()).pathname === "/portal/deadlines" && r.request().method() === "GET";

/** Portal UI: Diary dates with `status` picked in the Status filter; rendered rows + the API rows. */
async function portalReading(portal, status, tag) {
  const firstP = portal.waitForResponse(isDeadlinesGet, { timeout: 30000 });
  await portal.goto(`${PORTAL}/deadlines`, { waitUntil: "load" });
  await portal.getByRole("heading", { level: 1, name: "Diary dates" }).waitFor();
  let res = await firstP;
  if (status !== "ALL") {
    const resP = portal.waitForResponse(isDeadlinesGet, { timeout: 30000 });
    await portal.locator("#deadline-status-filter").selectOption({ label: LABELS[status] });
    res = await resP;
  }
  const api = await res.json();
  if (api.length > 0) await portal.locator('[data-testid^="deadline-row-"]').first().waitFor({ timeout: 20000 });
  else await portal.getByTestId("deadline-list-empty").waitFor({ timeout: 20000 });
  const rows = await portal.locator('[data-testid^="deadline-row-"]').evaluateAll((els) =>
    els.map((e) => ({ testid: e.getAttribute("data-testid"), text: e.innerText.replace(/\s+/g, " ").trim() })),
  );
  await shot(portal, `portal-${tag}`);
  const reading = { tag, status, requestUrl: res.url(), api, rows };
  out.readings.push(reading);
  check(`${tag}: rendered row ids = API row ids (${api.length})`, JSON.stringify(rows.map((x) => x.testid)) === JSON.stringify(api.map((d) => `deadline-row-${keyOf(d)}`)), { rows: rows.map((x) => x.testid), api: api.map(keyOf) });
  save();
  return reading;
}
const uiRow = (reading, id) => reading.rows.find((x) => x.testid === `deadline-row-COURT_DATE-${id}`);
const apiRow = (reading, id) => reading.api.find((d) => d.id === id);

async function readPanel(portal, id, label, tag) {
  await portal.getByTestId(`deadline-row-COURT_DATE-${id}`).click();
  const panel = portal.getByRole("dialog", { name: label });
  await panel.waitFor({ timeout: 15000 });
  const text = (await panel.innerText()).replace(/\s+/g, " ").trim();
  await shot(portal, `panel-${tag}`);
  await panel.getByRole("button", { name: "Close panel" }).click();
  await portal.getByTestId("deadline-detail-panel").and(portal.locator('[data-state="closed"]')).waitFor({ timeout: 10000 });
  return text;
}

/** Polls the portal API until `pred(rows)` holds (the AFTER_COMMIT projection is asynchronous to the UI). */
async function waitPortal(jwt, pred, qs) {
  let rows = [];
  for (let i = 0; i < 30; i++) {
    rows = await portalDeadlines(jwt, qs);
    if (pred(rows)) return rows;
    await new Promise((r) => setTimeout(r, 1000));
  }
  return rows;
}

async function openCourtTab(firm, matterId) {
  await firm.goto(`${APP}/org/${ORG}/matters/${matterId}?tab=court-dates`, { waitUntil: "load" });
  await firm.getByTestId("project-court-dates-tab").waitFor({ timeout: 30000 });
}

async function createHearing(firm, date, courtName, reference) {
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
  await dialog.getByLabel(/^Court Reference/).fill(reference);
  await dialog.getByLabel(/^Judge \/ Magistrate/).fill(JUDGE);
  await dialog.getByLabel(/^Description/).fill(DESCRIPTION);
  await dialog.getByRole("button", { name: "Schedule Court Date" }).click();
  await dialog.waitFor({ state: "hidden", timeout: 15000 });
  await courtRow(firm, courtName, date).waitFor({ timeout: 15000 });
}

async function menuItems(firm, row) {
  await row.getByRole("button", { name: "Actions" }).click();
  await firm.getByRole("menuitem").first().waitFor();
  const items = await firm.getByRole("menuitem").allInnerTexts();
  await firm.keyboard.press("Escape");
  await firm.getByRole("menuitem").first().waitFor({ state: "detached" });
  return items;
}
async function pick(firm, row, item) {
  await row.getByRole("button", { name: "Actions" }).click();
  await firm.getByRole("menuitem", { name: item, exact: true }).click();
}
async function rowStatus(row) {
  return (await row.locator('[data-slot="badge"]').last().innerText()).trim();
}
async function waitStatus(row, label) {
  await row.locator('[data-slot="badge"]', { hasText: new RegExp(`^${label}$`) }).waitFor({ timeout: 15000 });
}

async function recordOutcome(firm, row, text) {
  await pick(firm, row, "Record Outcome");
  const dlg = firm.getByTestId("outcome-dialog");
  await dlg.getByRole("heading", { name: "Record Outcome" }).waitFor();
  await dlg.getByLabel("Outcome").fill(text);
  await dlg.getByRole("button", { name: "Record Outcome" }).click();
  await dlg.waitFor({ state: "hidden", timeout: 15000 });
  await waitStatus(row, "Heard");
}
async function cancelHearing(firm, row) {
  await pick(firm, row, "Cancel");
  const dlg = firm.getByTestId("cancel-court-date-dialog");
  await dlg.getByLabel("Reason").fill(CANCEL_REASON);
  await dlg.getByRole("button", { name: "Cancel Court Date" }).click();
  await dlg.waitFor({ state: "hidden", timeout: 15000 });
  await waitStatus(row, "Cancelled");
}

/** The firm audit trail filtered to one court date: each row's label and its expanded details. */
async function auditTrail(firm, id, tag) {
  await firm.goto(`${APP}/org/${ORG}/settings/firm?tab=audit-trail&entityType=court_date&entityId=${id}`, { waitUntil: "load" });
  await firm.locator('[data-testid^="audit-row-toggle-"]').first().waitFor({ timeout: 30000 });
  const toggles = firm.locator('[data-testid^="audit-row-toggle-"]');
  const n = await toggles.count();
  for (let i = 0; i < n; i++) await toggles.nth(i).click();
  await firm.waitForTimeout(500);
  // The details viewer collapses nested objects ({from, to} deltas) — expand every node.
  for (let i = 0; i < 50; i++) {
    const node = firm.getByRole("button", { name: "Expand node" });
    if ((await node.count()) === 0) break;
    await node.first().click();
  }
  const rows = await firm.locator("tbody tr").evaluateAll((els) => els.map((e) => e.innerText.replace(/\s+/g, " ").trim()).filter(Boolean));
  await shot(firm, `firm-audit-${tag}`);
  return rows;
}

async function activityFeed(firm, matterId, tag) {
  await firm.goto(`${APP}/org/${ORG}/matters/${matterId}?tab=activity`, { waitUntil: "load" });
  await firm.getByTestId("activity-item").first().waitFor({ timeout: 30000 });
  const items = await firm.getByTestId("activity-item").allInnerTexts();
  await shot(firm, `firm-activity-${tag}`);
  return items.map((t) => t.replace(/\s+/g, " ").trim());
}

(async () => {
  const browser = await chromium.launch();
  let firm = null;
  let jwt = null;
  let matter = null;
  try {
    const tok = await firmToken();
    const mb = await (await fetch(`${API}/api/matters`, { headers: { Authorization: `Bearer ${tok}` } })).json();
    matter = (Array.isArray(mb) ? mb : mb.content || []).find((m) => m.name === MATTER);
    out.matter = { id: matter.id, name: matter.name };
    const today = dateIn("Africa/Johannesburg", new Date());
    out.todaySA = today;

    const login = await portalLogin(browser);
    jwt = login.jwt;
    const portal = login.page;
    firm = await firmLogin(browser);
    await openCourtTab(firm, matter.id);

    // ── A: scheduled hearing → outcome → edit → reopen → cancel ──
    const A = { key: "A-scheduled", date: addDays(today, 3), courtName: `OBS-D132 ${RUN} A`, reference: `D132-${RUN}-A`, state: "creating" };
    A.label = `Hearing — ${A.courtName}`;
    out.journal.push(A);
    save();
    await createHearing(firm, A.date, A.courtName, A.reference);
    A.state = "open";
    step(`firm UI: scheduled HEARING "${A.courtName}" on ${A.date} (+3) with firm-only judge + description`);
    const rowA = () => courtRow(firm, A.courtName, A.date);
    const live = await waitPortal(jwt, (rs) => rs.some((d) => d.label === A.label));
    const pA0 = live.find((d) => d.label === A.label);
    A.portalId = pA0 && pA0.id;
    check("A created: portal row DUE_SOON", !!pA0 && pA0.status === "DUE_SOON", pA0);
    save();

    await recordOutcome(firm, rowA(), OUTCOME_1);
    A.state = "heard";
    step(`firm UI: recorded the outcome of A (firm-only text 1)`);
    out.firm.menuHeard = await menuItems(firm, rowA());
    await shot(firm, "firm-A-heard");
    check("A heard: firm menu offers Edit Outcome and Reopen only", JSON.stringify(out.firm.menuHeard) === JSON.stringify(["Edit Outcome", "Reopen"]), out.firm.menuHeard);
    await waitPortal(jwt, (rs) => rs.some((d) => d.id === A.portalId && d.status === "COMPLETED"), "?status=COMPLETED");
    const rCompleted = await portalReading(portal, "COMPLETED", "A-after-outcome-completed");
    check("A heard: portal Completed filter lists A as Completed", !!uiRow(rCompleted, A.portalId) && apiRow(rCompleted, A.portalId).status === "COMPLETED" && uiRow(rCompleted, A.portalId).text.includes("Completed"), uiRow(rCompleted, A.portalId));
    const beforeEdit = apiRow(rCompleted, A.portalId);

    // Edit outcome
    await pick(firm, rowA(), "Edit Outcome");
    let dlg = firm.getByRole("dialog", { name: "Edit Outcome" });
    await dlg.waitFor();
    out.firm.editPrefill1 = await dlg.getByLabel("Outcome").inputValue();
    await shot(firm, "firm-A-edit-dialog");
    check("Edit Outcome dialog opens prefilled with the recorded outcome", out.firm.editPrefill1 === OUTCOME_1, out.firm.editPrefill1);
    await dlg.getByLabel("Outcome").fill(OUTCOME_2);
    await dlg.getByRole("button", { name: "Save Outcome" }).click();
    await dlg.waitFor({ state: "hidden", timeout: 15000 });
    step("firm UI: edited the outcome of A (text 1 → text 2)");
    out.firm.statusAfterEdit = await rowStatus(rowA());
    check("A after edit: firm still shows Heard", out.firm.statusAfterEdit === "Heard", out.firm.statusAfterEdit);
    await pick(firm, rowA(), "Edit Outcome");
    dlg = firm.getByRole("dialog", { name: "Edit Outcome" });
    await dlg.waitFor();
    out.firm.editPrefill2 = await dlg.getByLabel("Outcome").inputValue();
    await shot(firm, "firm-A-edit-dialog-after");
    await dlg.getByRole("button", { name: "Cancel" }).click();
    await dlg.waitFor({ state: "hidden" });
    check("A after edit: the firm shows the new outcome (Edit Outcome prefill)", out.firm.editPrefill2 === OUTCOME_2, out.firm.editPrefill2);

    await new Promise((r) => setTimeout(r, 3000)); // give any (wrong) AFTER_COMMIT re-sync time to land
    const rAfterEdit = await portalReading(portal, "COMPLETED", "A-after-edit-completed");
    const afterEdit = apiRow(rAfterEdit, A.portalId);
    check("A after edit: portal row unchanged (same API row JSON), still Completed", JSON.stringify(afterEdit) === JSON.stringify(beforeEdit), { beforeEdit, afterEdit });
    out.firm.panelAfterEdit = await readPanel(portal, A.portalId, A.label, "A-after-edit");
    check("A after edit: portal row and panel carry no outcome or other firm-only text", noFirmOnly(afterEdit) && noFirmOnly(out.firm.panelAfterEdit) && out.firm.panelAfterEdit.includes("Completed"), out.firm.panelAfterEdit);

    // Reopen
    await openCourtTab(firm, matter.id);
    await pick(firm, rowA(), "Reopen");
    const confirm = firm.getByRole("alertdialog", { name: "Reopen Court Date" });
    await confirm.waitFor();
    out.firm.reopenConfirmA = (await confirm.innerText()).replace(/\s+/g, " ").trim();
    await shot(firm, "firm-A-reopen-confirm");
    check("Reopen asks for confirmation and names Scheduled", out.firm.reopenConfirmA.includes("goes back to Scheduled"), out.firm.reopenConfirmA);
    await confirm.getByRole("button", { name: "Reopen", exact: true }).click();
    await confirm.waitFor({ state: "hidden", timeout: 15000 });
    await waitStatus(rowA(), "Scheduled");
    A.state = "open";
    step("firm UI: reopened A");
    out.firm.menuReopened = await menuItems(firm, rowA());
    await shot(firm, "firm-A-reopened");
    check("A reopened: firm shows Scheduled with the normal actions back", JSON.stringify(out.firm.menuReopened) === JSON.stringify(["Edit", "Postpone", "Cancel", "Record Outcome"]), out.firm.menuReopened);
    await waitPortal(jwt, (rs) => rs.some((d) => d.id === A.portalId && d.status === "DUE_SOON"), "?status=DUE_SOON");
    const rDueSoon = await portalReading(portal, "DUE_SOON", "A-after-reopen-due-soon");
    check("A reopened: portal Due soon filter lists A as Due soon (+3, derived)", !!uiRow(rDueSoon, A.portalId) && apiRow(rDueSoon, A.portalId).status === "DUE_SOON" && uiRow(rDueSoon, A.portalId).text.includes("Due soon"), uiRow(rDueSoon, A.portalId));
    const rCompleted2 = await portalReading(portal, "COMPLETED", "A-after-reopen-completed");
    check("A reopened: portal Completed filter no longer lists A", !apiRow(rCompleted2, A.portalId), rCompleted2.api.map(keyOf));
    check("A reopened: same portal row id as before the outcome", apiRow(rDueSoon, A.portalId).id === pA0.id, { before: pA0.id });

    // Audit + activity
    out.firm.auditA = await auditTrail(firm, A.portalId, "A");
    const auditText = out.firm.auditA.join(" | ");
    check("firm audit trail: the outcome edit shows the old and the new outcome", auditText.includes(OUTCOME_1) && auditText.includes(OUTCOME_2), out.firm.auditA);
    check("firm audit trail: the reopen is recorded (HEARD → SCHEDULED)", /reopen/i.test(auditText) && auditText.includes("HEARD") && auditText.includes("SCHEDULED"), out.firm.auditA);
    out.firm.activity = await activityFeed(firm, matter.id, "after-A");
    check("matter Activity: shows the corrected outcome and the reopen", out.firm.activity.some((t) => t.includes("corrected the outcome of a court date")) && out.firm.activity.some((t) => t.includes("reopened a court date")), out.firm.activity.slice(0, 8));

    // Cancel after reopen
    await openCourtTab(firm, matter.id);
    await cancelHearing(firm, rowA());
    A.state = "cancelled";
    step("firm UI: cancelled A after the reopen");
    await waitPortal(jwt, (rs) => rs.some((d) => d.id === A.portalId && d.status === "CANCELLED"), "?status=CANCELLED");
    const rCancelled = await portalReading(portal, "CANCELLED", "A-after-cancel-cancelled");
    check("A cancelled after reopen: portal Cancelled filter lists A as Cancelled (D-130)", !!uiRow(rCancelled, A.portalId) && apiRow(rCancelled, A.portalId).status === "CANCELLED" && noFirmOnly(apiRow(rCancelled, A.portalId)), apiRow(rCancelled, A.portalId));

    // ── B: postponed original → outcome → reopen ──
    const B = { key: "B-postponed", date: addDays(today, 5), newDate: addDays(today, 30), courtName: `OBS-D132 ${RUN} B`, reference: `D132-${RUN}-B`, state: "creating" };
    B.label = `Hearing — ${B.courtName}`;
    out.journal.push(B);
    save();
    await openCourtTab(firm, matter.id);
    await createHearing(firm, B.date, B.courtName, B.reference);
    B.state = "open";
    const created = await waitPortal(jwt, (rs) => rs.some((d) => d.label === B.label));
    B.portalId = (created.find((d) => d.label === B.label) || {}).id;
    await pick(firm, courtRow(firm, B.courtName, B.date), "Postpone");
    const pd = firm.getByTestId("postpone-dialog");
    await pd.getByLabel("New Date").fill(B.newDate);
    await pd.getByLabel("Reason").fill(POSTPONE_REASON);
    await pd.getByRole("button", { name: "Postpone" }).click();
    await pd.waitFor({ state: "hidden", timeout: 15000 });
    const B2 = { key: "B-replacement", date: B.newDate, courtName: B.courtName, label: B.label, state: "open" };
    out.journal.push(B2);
    await waitStatus(courtRow(firm, B.courtName, B.date), "Postponed");
    step(`firm UI: created B on ${B.date} and postponed it to ${B.newDate}`);
    const afterPostpone = await waitPortal(jwt, (rs) => !rs.some((d) => d.id === B.portalId) && rs.some((d) => d.label === B.label && d.dueDate === B.newDate));
    const replacement = afterPostpone.find((d) => d.label === B.label && d.dueDate === B.newDate);
    B2.portalId = replacement && replacement.id;
    check("B postponed: the original's portal row is gone and the replacement is listed", !!replacement && !afterPostpone.some((d) => d.id === B.portalId), { original: B.portalId, replacement });
    await recordOutcome(firm, courtRow(firm, B.courtName, B.date), OUTCOME_B);
    B.state = "heard";
    step("firm UI: recorded an outcome on the postponed original B");
    await pick(firm, courtRow(firm, B.courtName, B.date), "Reopen");
    const confirmB = firm.getByRole("alertdialog", { name: "Reopen Court Date" });
    await confirmB.waitFor();
    out.firm.reopenConfirmB = (await confirmB.innerText()).replace(/\s+/g, " ").trim();
    await shot(firm, "firm-B-reopen-confirm");
    check("Reopen of the postponed original names Postponed", out.firm.reopenConfirmB.includes("goes back to Postponed"), out.firm.reopenConfirmB);
    await confirmB.getByRole("button", { name: "Reopen", exact: true }).click();
    await confirmB.waitFor({ state: "hidden", timeout: 15000 });
    await waitStatus(courtRow(firm, B.courtName, B.date), "Postponed");
    B.state = "postponed";
    step("firm UI: reopened B (back to Postponed)");
    out.firm.menuB = await menuItems(firm, courtRow(firm, B.courtName, B.date));
    await shot(firm, "firm-B-reopened");
    check("B reopened: firm shows Postponed with the Postponed actions", JSON.stringify(out.firm.menuB) === JSON.stringify(["Edit", "Cancel", "Record Outcome"]), out.firm.menuB);
    await new Promise((r) => setTimeout(r, 3000));
    const readingsB = {};
    for (const s of ["ALL", "UPCOMING", "COMPLETED", "DUE_SOON"]) readingsB[s] = await portalReading(portal, s, `B-after-reopen-${s.toLowerCase()}`);
    check("B reopened: the original date is on no portal view", Object.values(readingsB).every((r) => !apiRow(r, B.portalId) && !uiRow(r, B.portalId)), Object.fromEntries(Object.entries(readingsB).map(([k, r]) => [k, r.api.map(keyOf)])));
    const repAfter = apiRow(readingsB.UPCOMING, B2.portalId);
    check("B reopened: the replacement row is unchanged (same id, date, Upcoming)", !!repAfter && JSON.stringify(repAfter) === JSON.stringify(replacement) && !!uiRow(readingsB.UPCOMING, B2.portalId), { replacement, repAfter });
    check("no firm-only text in any portal reading", out.readings.every((r) => noFirmOnly(r.api) && noFirmOnly(r.rows)), null);
    check("no console errors on the portal", !out.console.some((c) => c.startsWith("[portal")), out.console.filter((c) => c.startsWith("[portal")));
    check("no console errors on the firm app", !out.console.some((c) => c.startsWith("[firm")), out.console.filter((c) => c.startsWith("[firm")));
  } catch (e) {
    out.error = String(e && e.stack ? e.stack : e);
  } finally {
    // Restore through the UI: every fixture that is not CANCELLED is cancelled (HEARD ones reopened
    // first). CANCELLED is terminal, so the rows are residue; the stack is wiped after OBS.
    for (const c of out.journal) {
      if (c.state === "cancelled" || c.state === "creating") continue;
      try {
        if (!firm) throw new Error("no firm session");
        await openCourtTab(firm, matter.id);
        const r = courtRow(firm, c.courtName, c.date);
        await r.first().waitFor({ timeout: 15000 });
        const s = await rowStatus(r);
        if (s === "Heard") {
          await pick(firm, r, "Reopen");
          const cf = firm.getByRole("alertdialog", { name: "Reopen Court Date" });
          await cf.getByRole("button", { name: "Reopen", exact: true }).click();
          await cf.waitFor({ state: "hidden", timeout: 15000 });
        }
        if (s !== "Cancelled") await cancelHearing(firm, r);
        c.state = "cancelled";
        c.restoredByCancel = true;
        step(`restore: cancelled "${c.courtName}" (${c.date})`);
      } catch (e) {
        c.cleanupError = String(e).slice(0, 300);
        out.restoreError = `${out.restoreError || ""} ${c.courtName} ${c.date}: ${c.cleanupError}`.trim();
      }
      save();
    }
    out.restore.residue = out.journal.filter((c) => c.state === "cancelled").map((c) => ({ courtName: c.courtName, date: c.date, portalId: c.portalId, why: "CANCELLED is terminal in the firm UI; stack wiped with e2e-down after OBS" }));
    out.finishedAt = new Date().toISOString();
    out.allChecksPass = !out.error && !out.restoreError && out.checks.length > 0 && out.checks.every((c) => c.ok);
    save();
    await browser.close();
    process.exitCode = out.allChecksPass ? 0 : 1;
    console.log(JSON.stringify({ allChecksPass: out.allChecksPass, error: out.error, restoreError: out.restoreError, checks: out.checks.length, failed: out.checks.filter((c) => !c.ok).map((c) => c.name), deferred: out.deferred }, null, 2));
  }
})();
