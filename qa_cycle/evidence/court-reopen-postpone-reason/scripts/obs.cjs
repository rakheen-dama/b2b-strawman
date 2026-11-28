// D-135(c) reopening a postponed hearing restores its "Postponed: <reason>" text — OBS through the UI
// (real Chromium via the Playwright library). E2E mock-auth stack: firm app :3001, backend :8081,
// IDP :8090, Mailpit :8026; the portal is this worktree's production build on :3002
// (NEXT_PUBLIC_PORTAL_API_URL=http://localhost:8081). Modelled on PR #1903's OBS script
// (qa_cycle/evidence/court-outcome-correct/scripts/obs.cjs).
//
// Fixture (firm UI, Alice) on Website Redesign (Acme) → Court dates tab:
//   P  HEARING on SA-today +5 → Postpone to +30 with reason "Counsel unavailable <run>"
//      → Record Outcome on the original → Edit Outcome (prefill reading) → Reopen.
//   Expected: back to Postponed, outcome "Postponed: Counsel unavailable <run>" again.
//   Portal: the original never comes back; the replacement row is unchanged; no reason text.
// Readings: the firm list (status badge, Actions menu), the Edit Outcome dialog's prefilled text, the
// Reopen confirmation, the firm audit trail (entity filter, expanded details: postponed reason,
// outcome_recorded, reopened outcome delta), the firm court-date API row (read-only GET — the matter
// Court dates tab shows no outcome column for any status), and the portal Diary dates page per Status
// filter + the portal API rows (read-only GET) compared by id.
// Restore (finally): open fixtures are cancelled through the UI (CANCELLED is terminal, so the rows are
// residue; the stack is wiped with e2e-down after OBS). No SQL; the only non-UI calls are read-only.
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
const REASON = `Counsel unavailable ${RUN}`;
const POSTPONED_TEXT = `Postponed: ${REASON}`;
const OUTCOME = `FIRMONLY-OUTCOME struck from the roll ${RUN}`;
const CANCEL_REASON = `FIRMONLY-CANCEL settled ${RUN}`;
const FIRM_ONLY = [REASON, OUTCOME, CANCEL_REASON];
const LABELS = { ALL: "All statuses", UPCOMING: "Upcoming", DUE_SOON: "Due soon", COMPLETED: "Completed", CANCELLED: "Cancelled" };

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

const out = { startedAt: new Date().toISOString(), gitHead: execSync("git rev-parse HEAD", { cwd: W }).toString().trim(), run: RUN, journal: [], steps: [], console: [], checks: [], readings: [], firm: {}, restore: {} };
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
/** Read-only GET of the firm court-date row (the matter tab renders no outcome text for any status). */
async function firmCourtDate(id) {
  const r = await fetch(`${API}/api/court-dates/${id}`, { headers: { Authorization: `Bearer ${await firmToken()}` } });
  if (!r.ok) throw new Error(`GET /api/court-dates/${id} -> ${r.status}`);
  return r.json();
}
async function firmCourtDateId(matterId, courtName, date) {
  const r = await fetch(`${API}/api/court-dates?matterId=${matterId}&size=200`, { headers: { Authorization: `Bearer ${await firmToken()}` } });
  if (!r.ok) throw new Error(`GET /api/court-dates -> ${r.status}`);
  const b = await r.json();
  const rows = Array.isArray(b) ? b : b.content || [];
  const hit = rows.filter((c) => c.courtName === courtName && c.scheduledDate === date);
  if (hit.length !== 1) throw new Error(`expected one court date ${courtName} ${date}, got ${hit.length}`);
  return hit[0].id;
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
  for (let i = 0; i < 50; i++) {
    const node = firm.getByRole("button", { name: "Expand node" });
    if ((await node.count()) === 0) break;
    await node.first().click();
  }
  const rows = await firm.locator("tbody tr").evaluateAll((els) => els.map((e) => e.innerText.replace(/\s+/g, " ").trim()).filter(Boolean));
  await shot(firm, `firm-audit-${tag}`);
  return rows;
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

    const P = { key: "P-postponed-original", date: addDays(today, 5), newDate: addDays(today, 30), courtName: `OBS-D135 ${RUN} P`, reference: `D135-${RUN}-P`, state: "creating" };
    P.label = `Hearing — ${P.courtName}`;
    out.journal.push(P);
    save();
    await createHearing(firm, P.date, P.courtName, P.reference);
    P.state = "open";
    const created = await waitPortal(jwt, (rs) => rs.some((d) => d.label === P.label));
    P.portalId = (created.find((d) => d.label === P.label) || {}).id;
    step(`firm UI: scheduled HEARING "${P.courtName}" on ${P.date} (+5); portal row ${P.portalId}`);

    // Postpone with a reason.
    await pick(firm, courtRow(firm, P.courtName, P.date), "Postpone");
    const pd = firm.getByTestId("postpone-dialog");
    await pd.getByLabel("New Date").fill(P.newDate);
    await pd.getByLabel("Reason").fill(REASON);
    await shot(firm, "firm-1-postpone-dialog");
    await pd.getByRole("button", { name: "Postpone" }).click();
    await pd.waitFor({ state: "hidden", timeout: 15000 });
    const P2 = { key: "P-replacement", date: P.newDate, courtName: P.courtName, label: P.label, state: "open" };
    out.journal.push(P2);
    await waitStatus(courtRow(firm, P.courtName, P.date), "Postponed");
    await shot(firm, "firm-2-postponed");
    step(`firm UI: postponed P to ${P.newDate} with reason "${REASON}"`);
    P.id = await firmCourtDateId(matter.id, P.courtName, P.date);
    P2.id = await firmCourtDateId(matter.id, P.courtName, P.newDate);
    out.firm.afterPostpone = await firmCourtDate(P.id);
    check("after postpone: the original is POSTPONED with outcome \"Postponed: <reason>\" (API)", out.firm.afterPostpone.status === "POSTPONED" && out.firm.afterPostpone.outcome === POSTPONED_TEXT, out.firm.afterPostpone);
    const afterPostpone = await waitPortal(jwt, (rs) => !rs.some((d) => d.id === P.portalId) && rs.some((d) => d.label === P.label && d.dueDate === P.newDate));
    const replacement = afterPostpone.find((d) => d.label === P.label && d.dueDate === P.newDate);
    P2.portalId = replacement && replacement.id;
    check("after postpone: portal drops the original and lists the replacement", !!replacement && !afterPostpone.some((d) => d.id === P.portalId), { original: P.portalId, replacement });

    // Record an outcome on the postponed original — it overwrites the postpone text.
    await recordOutcome(firm, courtRow(firm, P.courtName, P.date), OUTCOME);
    P.state = "heard";
    await shot(firm, "firm-3-heard");
    step("firm UI: recorded an outcome on the postponed original");
    out.firm.afterOutcome = await firmCourtDate(P.id);
    check("after outcome: HEARD, outcome replaced, reopens to POSTPONED (API)", out.firm.afterOutcome.status === "HEARD" && out.firm.afterOutcome.outcome === OUTCOME && out.firm.afterOutcome.statusBeforeOutcome === "POSTPONED", out.firm.afterOutcome);
    await pick(firm, courtRow(firm, P.courtName, P.date), "Edit Outcome");
    const ed = firm.getByTestId("outcome-dialog");
    await ed.getByRole("heading", { name: "Edit Outcome" }).waitFor();
    out.firm.editPrefill = await ed.getByLabel("Outcome").inputValue();
    await shot(firm, "firm-4-edit-outcome-prefill");
    await firm.keyboard.press("Escape");
    await ed.waitFor({ state: "hidden", timeout: 15000 });
    check("after outcome: Edit Outcome is prefilled with the recorded outcome (the postpone text is gone from the row)", out.firm.editPrefill === OUTCOME, out.firm.editPrefill);

    // Reopen.
    await pick(firm, courtRow(firm, P.courtName, P.date), "Reopen");
    const cf = firm.getByRole("alertdialog", { name: "Reopen Court Date" });
    await cf.waitFor();
    out.firm.reopenConfirm = (await cf.innerText()).replace(/\s+/g, " ").trim();
    await shot(firm, "firm-5-reopen-confirm");
    check("Reopen confirmation names Postponed", out.firm.reopenConfirm.includes("goes back to Postponed"), out.firm.reopenConfirm);
    await cf.getByRole("button", { name: "Reopen", exact: true }).click();
    await cf.waitFor({ state: "hidden", timeout: 15000 });
    await waitStatus(courtRow(firm, P.courtName, P.date), "Postponed");
    P.state = "postponed";
    step("firm UI: reopened P (back to Postponed)");
    out.firm.menu = await menuItems(firm, courtRow(firm, P.courtName, P.date));
    await shot(firm, "firm-6-reopened");
    check("reopened: firm list shows Postponed with the Postponed actions", JSON.stringify(out.firm.menu) === JSON.stringify(["Edit", "Cancel", "Record Outcome"]), out.firm.menu);
    out.firm.afterReopen = await firmCourtDate(P.id);
    check("D-135(c) reopened: outcome is \"Postponed: <reason>\" again (API)", out.firm.afterReopen.status === "POSTPONED" && out.firm.afterReopen.outcome === POSTPONED_TEXT && out.firm.afterReopen.statusBeforeOutcome == null, out.firm.afterReopen);
    out.firm.replacementAfter = await firmCourtDate(P2.id);
    check("reopened: the replacement is untouched (SCHEDULED, new date, no outcome)", out.firm.replacementAfter.status === "SCHEDULED" && out.firm.replacementAfter.scheduledDate === P.newDate && out.firm.replacementAfter.outcome == null, out.firm.replacementAfter);

    out.firm.audit = await auditTrail(firm, P.id, "P");
    // The trail renders each event as a label row followed by its expanded-details row.
    const ri = out.firm.audit.findIndex((t) => /Court date reopened/.test(t));
    const reopenRow = ri >= 0 ? `${out.firm.audit[ri]} ${out.firm.audit[ri + 1] || ""}` : "";
    check("firm audit trail: the reopen shows the outcome going back to \"Postponed: <reason>\"", reopenRow.includes(OUTCOME) && reopenRow.includes(POSTPONED_TEXT), reopenRow);

    // Portal (D-132 B4 unchanged): the original stays off every view; the replacement is unchanged.
    await new Promise((r) => setTimeout(r, 3000));
    const readings = {};
    for (const s of ["ALL", "UPCOMING", "COMPLETED", "DUE_SOON"]) readings[s] = await portalReading(portal, s, `after-reopen-${s.toLowerCase()}`);
    check("reopened: the original date is on no portal view", Object.values(readings).every((r) => !apiRow(r, P.portalId) && !uiRow(r, P.portalId)), Object.fromEntries(Object.entries(readings).map(([k, r]) => [k, r.api.map(keyOf)])));
    const repAfter = apiRow(readings.UPCOMING, P2.portalId);
    check("reopened: the replacement portal row is unchanged (same id, date, Upcoming)", !!repAfter && JSON.stringify(repAfter) === JSON.stringify(replacement) && !!uiRow(readings.UPCOMING, P2.portalId), { replacement, repAfter });
    check("no reason / outcome text in any portal reading", out.readings.every((r) => noFirmOnly(r.api) && noFirmOnly(r.rows)), null);
    check("no console errors on the portal", !out.console.some((c) => c.startsWith("[portal")), out.console.filter((c) => c.startsWith("[portal")));
    check("no console errors on the firm app", !out.console.some((c) => c.startsWith("[firm")), out.console.filter((c) => c.startsWith("[firm")));
  } catch (e) {
    out.error = String(e && e.stack ? e.stack : e);
  } finally {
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
        step(`restore: cancelled "${c.courtName}" (${c.date})`);
      } catch (e) {
        c.cleanupError = String(e).slice(0, 300);
        out.restoreError = `${out.restoreError || ""} ${c.courtName} ${c.date}: ${c.cleanupError}`.trim();
      }
      save();
    }
    out.restore.residue = out.journal.filter((c) => c.state === "cancelled").map((c) => ({ courtName: c.courtName, date: c.date, why: "CANCELLED is terminal in the firm UI; stack wiped with e2e-down after OBS" }));
    out.finishedAt = new Date().toISOString();
    out.allChecksPass = !out.error && !out.restoreError && out.checks.length > 0 && out.checks.every((c) => c.ok);
    save();
    await browser.close();
    process.exitCode = out.allChecksPass ? 0 : 1;
    console.log(JSON.stringify({ allChecksPass: out.allChecksPass, error: out.error, restoreError: out.restoreError, checks: out.checks.length, failed: out.checks.filter((c) => !c.ok).map((c) => c.name) }, null, 2));
  }
})();
