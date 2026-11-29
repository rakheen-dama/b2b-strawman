// Founder ruling 2026-11-29: closing a matter locks new work and billing until it is reopened.
// OBS through the UI (real Chromium via the Playwright library) on the E2E mock-auth stack built
// from this worktree: firm app :3001, backend :8081, IDP :8090. Modelled on PR #1908's OBS script
// (qa_cycle/evidence/court-date-closed-matter-guard/scripts/obs.cjs).
//
// Flow (firm UI, Alice = owner) on Website Redesign (Acme):
//   1. ACTIVE: Tasks tab — create task T and claim it (so it is on Alice's timesheet); New Task and
//      Log Time are offered; no closed banner.
//   2. Close the matter through the UI (Close matter → gates → override with justification; closure
//      letter and statement unticked).
//   3. CLOSED: the banner; Tasks (no New Task, no Log Time / row actions), Disbursements (no New
//      Disbursement), Court dates (no New prescription tracker), Requests (no New Request), Fee
//      estimate (no Set / Edit).
//   4. Timesheet: enter 1h on T for Monday and Save → refused; the grid shows the backend's message
//      naming the matter; no time entry written (read-only GET).
//   5. API evidence: a direct POST of a time entry on T → 400 ProblemDetail; nothing written.
//   6. Kept open: a comment is posted and a document is uploaded on the CLOSED matter (UI).
//   7. Reopen the matter through the UI; Log Time on T from the Tasks tab → saved (read-only GET).
// Restore (finally): the matter is ACTIVE again. Residue (T, its time entry, the comment, the
// document, the closure log) is wiped with e2e-down after OBS. No SQL; non-UI calls are read-only
// GETs plus the one refused direct write of step 5.
const path = require("path");
const fs = require("fs");
const { execSync } = require("child_process");

const W = path.resolve(__dirname, "../../../..");
const { chromium } = require(path.join(W, "frontend/node_modules/@playwright/test"));
const APP = "http://localhost:3001";
const API = "http://localhost:8081";
const IDP = "http://localhost:8090";
const ORG = "e2e-test-org";
const MATTER = "Website Redesign";
const OUT = path.resolve(__dirname, "..");
const RUN = Date.now().toString(36);
const BANNER = "This matter is closed. Reopen it to add work or bill it.";
const TITLE = "Matter is closed";
const LOG_DETAIL = "This matter is closed. Reopen it to log time on it.";
const BATCH_DETAIL = `Matter "${MATTER}" is closed. Reopen it to log time on it.`;
const TASK = `OBS work lock ${RUN}`;
const COMMENT = `OBS ${RUN}: file note after closing.`;
const DOC = `obs-after-close-${RUN}.pdf`;
const JUSTIFICATION = `OBS work lock ${RUN}: closing with open work, to observe the work and billing lock.`;

const out = { startedAt: new Date().toISOString(), gitHead: execSync("git rev-parse HEAD", { cwd: W }).toString().trim(), run: RUN, steps: [], console: [], checks: [], api: {}, ui: {}, restore: {} };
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
async function apiGet(p) {
  const r = await fetch(`${API}${p}`, { headers: { Authorization: `Bearer ${await firmToken()}` } });
  if (!r.ok) throw new Error(`GET ${p} -> ${r.status}`);
  return r.json();
}
async function apiWrite(method, p, body) {
  const r = await fetch(`${API}${p}`, {
    method,
    headers: { Authorization: `Bearer ${await firmToken()}`, "Content-Type": "application/json" },
    body: JSON.stringify(body),
  });
  return { request: `${method} ${p}`, body, status: r.status, response: await r.json().catch(() => null) };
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
async function openTab(firm, matterId, tab) {
  await firm.goto(`${APP}/org/${ORG}/matters/${matterId}?tab=${tab}`, { waitUntil: "load" });
  await firm.getByRole("heading", { level: 1 }).first().waitFor({ timeout: 30000 });
}
const taskRow = (firm) => firm.getByRole("row").filter({ hasText: TASK });
async function matterStatus(id) {
  return (await apiGet(`/api/matters/${id}`)).status;
}
async function entriesOn(taskId) {
  return apiGet(`/api/tasks/${taskId}/time-entries`);
}
async function uncheck(scope, testId) {
  const box = scope.getByTestId(testId);
  if ((await box.count()) && (await box.getAttribute("data-state")) === "checked") await box.click();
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
  await step2.getByTestId("matter-closure-override-toggle").click();
  await step2.getByTestId("matter-closure-override-justification-input").fill(JUSTIFICATION);
  await shot(firm, "2b-close-matter-override");
  await step2.getByTestId("matter-closure-confirm-close-btn").click();
  await firm.getByText("Matter closed").first().waitFor({ timeout: 30000 });
  await dialog.waitFor({ state: "hidden", timeout: 15000 });
  await firm.getByTestId("reopen-matter-btn").waitFor({ timeout: 15000 });
}
async function reopenMatterInUi(firm, matterId) {
  await firm.goto(`${APP}/org/${ORG}/matters/${matterId}`, { waitUntil: "load" });
  await firm.getByTestId("reopen-matter-btn").click();
  const dialog = firm.getByTestId("matter-reopen-dialog");
  await dialog.waitFor();
  await dialog.getByTestId("matter-reopen-notes-input").fill(`OBS work lock ${RUN}: reopened to log time.`);
  await dialog.getByTestId("matter-reopen-confirm-btn").click();
  await dialog.waitFor({ state: "hidden", timeout: 30000 });
  await firm.getByTestId("close-matter-btn").waitFor({ timeout: 30000 });
}
/** What each tab offers on the matter (counts of the create actions). */
async function createActions(firm, matterId) {
  const s = {};
  await openTab(firm, matterId, "tasks");
  await taskRow(firm).first().waitFor({ timeout: 30000 });
  s.banner = (await firm.getByTestId("closed-matter-banner").count()) ? (await firm.getByTestId("closed-matter-banner").innerText()).trim() : null;
  s.newTask = await firm.getByRole("button", { name: "New Task" }).count();
  s.logTimeOnT = await taskRow(firm).getByRole("button", { name: "Log Time" }).count();
  s.rowButtonsOnT = (await taskRow(firm).getByRole("button").allInnerTexts()).map((t) => t.trim()).filter(Boolean);
  await openTab(firm, matterId, "disbursements");
  await firm.getByTestId("project-disbursements-tab").waitFor({ timeout: 30000 });
  s.newDisbursement = await firm.getByTestId("create-disbursement-trigger").count();
  await openTab(firm, matterId, "court-dates");
  await firm.getByTestId("prescription-tracker-list").waitFor({ timeout: 30000 });
  s.newPrescription = await firm.getByTestId("create-prescription-trigger").count();
  await openTab(firm, matterId, "requests");
  await firm.waitForLoadState("networkidle").catch(() => {});
  s.newRequest = await firm.getByRole("button", { name: "New Request" }).count();
  await openTab(firm, matterId, "budget");
  await firm.waitForLoadState("networkidle").catch(() => {});
  s.budgetSetOrEdit = (await firm.getByRole("button", { name: /^Edit$/ }).count()) + (await firm.getByRole("button", { name: /Set (a )?fee estimate/i }).count());
  return s;
}

(async () => {
  const browser = await chromium.launch();
  let firm = null;
  let matter = null;
  try {
    const mb = await apiGet("/api/matters");
    matter = (Array.isArray(mb) ? mb : mb.content || []).find((m) => m.name === MATTER);
    out.matter = { id: matter.id, name: matter.name, statusAtStart: matter.status };
    check("start: the matter is ACTIVE", matter.status === "ACTIVE", matter.status);
    firm = await firmLogin(browser);

    // 1. ACTIVE: create T and claim it through the UI.
    await openTab(firm, matter.id, "tasks");
    await firm.getByRole("button", { name: "New Task" }).click();
    const dlg = firm.getByRole("dialog");
    await dlg.getByLabel("Title").fill(TASK);
    await dlg.getByRole("button", { name: "Create Task" }).click();
    await dlg.waitFor({ state: "hidden", timeout: 15000 });
    await taskRow(firm).first().waitFor({ timeout: 15000 });
    await taskRow(firm).getByRole("button", { name: "Claim" }).click();
    await taskRow(firm).getByRole("button", { name: "Release" }).waitFor({ timeout: 15000 });
    const tasks = await apiGet(`/api/matters/${matter.id}/tasks?status=OPEN,IN_PROGRESS`);
    out.task = (tasks.content || tasks).find((t) => t.title === TASK);
    step(`firm UI: created and claimed task "${TASK}" (${out.task.id})`);
    out.ui.active = await createActions(firm, matter.id);
    await openTab(firm, matter.id, "tasks");
    await taskRow(firm).first().waitFor();
    await shot(firm, "1-active-tasks");
    check("ACTIVE: no closed banner; New Task, Log Time, New Disbursement, New prescription tracker, New Request, fee estimate Set/Edit all offered",
      out.ui.active.banner === null && out.ui.active.newTask === 1 && out.ui.active.logTimeOnT === 1 && out.ui.active.newDisbursement === 1 && out.ui.active.newPrescription === 1 && out.ui.active.newRequest === 1 && out.ui.active.budgetSetOrEdit >= 1, out.ui.active);
    save();

    // 2. Close through the UI (override).
    await closeMatterInUi(firm, matter.id);
    await shot(firm, "2c-matter-closed");
    out.matter.afterClose = await matterStatus(matter.id);
    check("closed through the UI: matter status CLOSED (read-only GET)", out.matter.afterClose === "CLOSED", out.matter.afterClose);
    step("firm UI: closed the matter with override");

    // 3. CLOSED: banner + hidden create actions.
    out.ui.closed = await createActions(firm, matter.id);
    await openTab(firm, matter.id, "tasks");
    await taskRow(firm).first().waitFor();
    await shot(firm, "3a-closed-banner-tasks");
    await openTab(firm, matter.id, "disbursements");
    await firm.getByTestId("project-disbursements-tab").waitFor();
    await shot(firm, "3b-closed-disbursements");
    await openTab(firm, matter.id, "court-dates");
    await firm.getByTestId("prescription-tracker-list").waitFor();
    await shot(firm, "3c-closed-court-dates");
    await openTab(firm, matter.id, "requests");
    await shot(firm, "3d-closed-requests");
    await openTab(firm, matter.id, "budget");
    await shot(firm, "3e-closed-fee-estimate");
    check("CLOSED: the banner reads the ruling's text", out.ui.closed.banner === BANNER, out.ui.closed.banner);
    check("CLOSED: no New Task, no Log Time and no row write actions on T",
      out.ui.closed.newTask === 0 && out.ui.closed.logTimeOnT === 0 && out.ui.closed.rowButtonsOnT.every((t) => !/Log Time|Claim|Release|Done|Reopen/.test(t)), out.ui.closed);
    check("CLOSED: no New Disbursement, no New prescription tracker, no New Request, no fee estimate Set/Edit",
      out.ui.closed.newDisbursement === 0 && out.ui.closed.newPrescription === 0 && out.ui.closed.newRequest === 0 && out.ui.closed.budgetSetOrEdit === 0, out.ui.closed);
    save();

    // 4. Timesheet: 1h on T on Monday → refused with the matter named.
    await firm.goto(`${APP}/org/${ORG}/my-work/timesheet`, { waitUntil: "load" });
    const tsRow = firm.getByRole("row").filter({ hasText: TASK });
    await tsRow.waitFor({ timeout: 30000 });
    const mon = tsRow.getByLabel("Hours for day 1");
    await mon.fill("1");
    await mon.press("Tab");
    await firm.getByRole("button", { name: "Save", exact: true }).click();
    const problems = firm.getByTestId("timesheet-save-problems");
    await problems.waitFor({ timeout: 30000 });
    out.ui.timesheetProblems = (await problems.innerText()).replace(/\s+/g, " ").trim();
    await shot(firm, "4-timesheet-refused");
    out.api.entriesAfterTimesheet = (await entriesOn(out.task.id)).length;
    check("Timesheet: Save refused, the grid shows the backend's message naming the matter", out.ui.timesheetProblems.includes(BATCH_DETAIL), out.ui.timesheetProblems);
    check("Timesheet: no time entry written on T (read-only GET)", out.api.entriesAfterTimesheet === 0, out.api.entriesAfterTimesheet);
    step("timesheet: 1h on the closed matter's task refused");
    save();

    // 5. API evidence: direct POST refused with the ProblemDetail.
    out.api.direct = await apiWrite("POST", `/api/tasks/${out.task.id}/time-entries`, { date: new Date().toISOString().slice(0, 10), durationMinutes: 30, billable: true });
    const d = out.api.direct;
    check(`API: direct time entry on the closed matter → 400 "${TITLE}" / "${LOG_DETAIL}"`, d.status === 400 && d.response && d.response.status === 400 && d.response.title === TITLE && d.response.detail === LOG_DETAIL, d);
    check("API: still no time entry on T", (await entriesOn(out.task.id)).length === 0, null);
    save();

    // 6. Kept open: comment + document upload on the CLOSED matter.
    await openTab(firm, matter.id, "comments");
    await firm.getByLabel("Add a comment").fill(COMMENT);
    await firm.getByRole("button", { name: "Post Comment" }).click();
    await firm.getByText(COMMENT).first().waitFor({ timeout: 30000 });
    await shot(firm, "5-closed-comment-posted");
    const comments = await apiGet(`/api/matters/${matter.id}/comments?entityType=PROJECT&entityId=${matter.id}`);
    check("Kept open: a comment is posted on the CLOSED matter (UI, read-only GET)", JSON.stringify(comments).includes(COMMENT), null);

    await openTab(firm, matter.id, "documents");
    await firm.locator('input[type="file"]').first().setInputFiles({ name: DOC, mimeType: "application/pdf", buffer: Buffer.from("%PDF-1.4\n% OBS work lock\n%%EOF\n") });
    await firm.getByText(DOC).first().waitFor({ timeout: 30000 });
    await firm.waitForTimeout(1500);
    await shot(firm, "6-closed-document-uploaded");
    const docs = await apiGet(`/api/matters/${matter.id}/documents`);
    const doc = (docs.content || docs).find((x) => x.fileName === DOC);
    out.api.document = doc ? { id: doc.id, status: doc.status } : null;
    check("Kept open: a document is uploaded on the CLOSED matter (UI, read-only GET)", !!doc && doc.status === "UPLOADED", out.api.document);
    step("comment posted and document uploaded on the closed matter");
    save();

    // 7. Reopen, then Log Time on T from the Tasks tab.
    await reopenMatterInUi(firm, matter.id);
    out.matter.afterReopen = await matterStatus(matter.id);
    check("reopened through the UI: matter status ACTIVE (read-only GET)", out.matter.afterReopen === "ACTIVE", out.matter.afterReopen);
    out.ui.reopened = await createActions(firm, matter.id);
    check("REOPENED: no banner; New Task and Log Time back", out.ui.reopened.banner === null && out.ui.reopened.newTask === 1 && out.ui.reopened.logTimeOnT === 1, out.ui.reopened);
    await openTab(firm, matter.id, "tasks");
    await taskRow(firm).getByRole("button", { name: "Log Time" }).click();
    const lt = firm.getByRole("dialog");
    await lt.locator("#time-hours").fill("1");
    await lt.locator("#time-description").fill(`OBS ${RUN} after reopen`);
    await lt.getByRole("button", { name: "Log Time" }).click();
    await lt.waitFor({ state: "hidden", timeout: 15000 });
    await firm.waitForTimeout(1000);
    await shot(firm, "7-reopened-time-logged");
    const entries = await entriesOn(out.task.id);
    out.api.entriesAfterReopen = entries.map((e) => ({ id: e.id, durationMinutes: e.durationMinutes, description: e.description }));
    check("REOPENED: Log Time saved a 60-minute entry on T (read-only GET)", entries.length === 1 && entries[0].durationMinutes === 60, out.api.entriesAfterReopen);
    step("firm UI: reopened and logged 1h on T");
    check("no console errors on the firm app", !out.console.length, out.console);
  } catch (e) {
    out.error = String(e && e.stack ? e.stack : e);
    if (firm) await shot(firm, "error").catch(() => {});
  } finally {
    try {
      if (firm && matter && (await matterStatus(matter.id)) === "CLOSED") {
        await reopenMatterInUi(firm, matter.id);
        step("restore: reopened the matter");
      }
      out.restore.matterStatus = matter ? await matterStatus(matter.id) : null;
    } catch (e) {
      out.restoreError = String(e).slice(0, 400);
    }
    out.restore.residue = ["task T + its 1h entry", "the comment", "the uploaded document", "the closure + reopen log rows"].map((what) => ({ what, why: "wiped with e2e-down after OBS" }));
    out.finishedAt = new Date().toISOString();
    out.allChecksPass = !out.error && !out.restoreError && out.restore.matterStatus === "ACTIVE" && out.checks.length > 0 && out.checks.every((c) => c.ok);
    save();
    await browser.close();
    process.exitCode = out.allChecksPass ? 0 : 1;
    console.log(JSON.stringify({ allChecksPass: out.allChecksPass, error: out.error, restoreError: out.restoreError, checks: out.checks.length, failed: out.checks.filter((c) => !c.ok).map((c) => c.name) }, null, 2));
  }
})();
