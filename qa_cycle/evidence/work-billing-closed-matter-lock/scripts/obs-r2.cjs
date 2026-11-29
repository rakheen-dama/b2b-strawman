// PR #1912 fix round (round 2) OBS: closing a matter locks its work and billing until it is
// reopened (founder ruling 2026-11-29). Real Chromium via the Playwright library on the E2E
// mock-auth stack built from this worktree: firm app :3001, backend :8081, IDP :8090. Same harness
// as round 1 (scripts/obs.cjs). Writes obs-r2.json and obs-r2-*.png beside round 1's files.
//
// Flow (Alice = owner) on Website Redesign (Acme Corp, the seed's only matter, so Acme's unbilled
// work is all on it):
//   Setup, ACTIVE. UI: create task T, claim it, log 1h twice (E1, E2), add a checklist item to T in
//     the task sheet, set a 10h fee estimate. API fixtures (writes, disclosed): one DRAFT / UNBILLED
//     disbursement D, and a draft fee note F from E1.
//   1. ACTIVE baseline (UI): T's sheet has Mark Done and an enabled checklist tick; the fee
//      estimate has Edit + Delete; D has a row actions menu with Write off; F offers Approve.
//   2. Close the matter through the UI with override.
//   3. CLOSED (UI): T's sheet is read-only (no Mark Done, no Edit Recurrence, checklist tick
//      disabled, no add-item input); a direct checklist toggle is refused (400) and the item stays
//      unticked; no fee-estimate Edit / Delete; no row actions (no Write off) on D; Approve on F is
//      refused with "... Reopen it to bill it." and F stays DRAFT; a new fee run (UI wizard) shows
//      Acme Excluded with the locked reason and no Include Client.
//   4. Reopen through the UI: Mark Done and the tick are back and the tick saves; Edit + Delete back;
//      Write off back on D; Approve on F works (APPROVED); a new fee run includes Acme.
// Restore (finally): the matter is ACTIVE again. Residue (T, E1/E2, the checklist item, the fee
// estimate, D, F, the fee runs, the closure log) is wiped with e2e-down after OBS. No SQL.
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
const TASK = `OBS r2 lock ${RUN}`;
const ITEM = `OBS r2 checklist ${RUN}`;
const TASK_DETAIL = "This matter is closed. Reopen it to add or change tasks.";
const BILL_DETAIL = `Matter "${MATTER}" is closed. Reopen it to bill it.`;
const LOCKED_REASON = `Skipped: every selected entry is on a closed or archived matter (${MATTER}).`;
const JUSTIFICATION = `OBS r2 lock ${RUN}: closing with open work, to observe the fix-round lock.`;
const today = new Date().toISOString().slice(0, 10);
const monthStart = `${today.slice(0, 8)}01`;

const out = { startedAt: new Date().toISOString(), gitHead: execSync("git rev-parse HEAD", { cwd: W }).toString().trim(), run: RUN, steps: [], console: [], checks: [], fixtures: {}, api: {}, ui: {}, restore: {} };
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
async function apiGet(p) {
  const r = await fetch(`${API}${p}`, { headers: { Authorization: `Bearer ${await firmToken()}` } });
  if (!r.ok) throw new Error(`GET ${p} -> ${r.status}`);
  return r.json();
}
async function apiWrite(method, p, body) {
  const r = await fetch(`${API}${p}`, {
    method,
    headers: { Authorization: `Bearer ${await firmToken()}`, "Content-Type": "application/json" },
    body: body === undefined ? undefined : JSON.stringify(body),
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
const matterStatus = async (id) => (await apiGet(`/api/matters/${id}`)).status;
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
  await dialog.getByTestId("matter-closure-next-btn").click();
  const step2 = dialog.getByTestId("matter-closure-step-2");
  await step2.waitFor();
  await uncheck(step2, "matter-closure-generate-letter-checkbox");
  await uncheck(step2, "matter-closure-generate-soa-checkbox");
  await step2.getByTestId("matter-closure-override-toggle").click();
  await step2.getByTestId("matter-closure-override-justification-input").fill(JUSTIFICATION);
  await shot(firm, "2-close-override");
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
  await dialog.getByTestId("matter-reopen-notes-input").fill(`OBS r2 lock ${RUN}: reopened.`);
  await dialog.getByTestId("matter-reopen-confirm-btn").click();
  await dialog.waitFor({ state: "hidden", timeout: 30000 });
  await firm.getByTestId("close-matter-btn").waitFor({ timeout: 30000 });
}
async function logTimeInUi(firm, matterId, description) {
  await openTab(firm, matterId, "tasks");
  await taskRow(firm).getByRole("button", { name: "Log Time" }).click();
  const lt = firm.getByRole("dialog");
  await lt.locator("#time-hours").fill("1");
  await lt.locator("#time-description").fill(description);
  await lt.getByRole("button", { name: "Log Time" }).click();
  await lt.waitFor({ state: "hidden", timeout: 15000 });
}
/** Opens T's detail sheet from the Tasks tab and waits for its heading. */
async function openSheet(firm, matterId) {
  await openTab(firm, matterId, "tasks");
  await taskRow(firm).first().waitFor({ timeout: 30000 });
  await taskRow(firm).getByText(TASK, { exact: true }).first().click();
  const sheet = firm.getByRole("dialog");
  await sheet.getByRole("heading", { name: TASK }).waitFor({ timeout: 30000 });
  await sheet.getByText(ITEM).or(sheet.getByText("No sub-items yet")).first().waitFor({ timeout: 30000 });
  return sheet;
}
async function sheetState(firm, matterId, shotName) {
  const sheet = await openSheet(firm, matterId);
  const s = {};
  s.markDone = await sheet.getByRole("button", { name: /Mark Done/ }).count();
  s.editRecurrence = await sheet.getByText("Edit Recurrence").count();
  s.addItemInput = await sheet.getByPlaceholder("Add a sub-item...").count();
  const tick = sheet.getByLabel(`Toggle ${ITEM}`);
  s.tickPresent = await tick.count();
  s.tickDisabled = s.tickPresent ? await tick.isDisabled() : null;
  if (shotName) await shot(firm, shotName);
  return { sheet, s };
}
async function budgetState(firm, matterId) {
  await openTab(firm, matterId, "budget");
  await firm.getByText("Fee estimate status").first().waitFor({ timeout: 30000 });
  return {
    edit: await firm.getByRole("button", { name: /^Edit$/ }).count(),
    delete: await firm.getByRole("button", { name: /^Delete$/ }).count(),
  };
}
async function disbursementState(firm, matterId, disbId) {
  await openTab(firm, matterId, "disbursements");
  await firm.getByTestId("project-disbursements-tab").waitFor({ timeout: 30000 });
  await firm.getByText(`OBS r2 sheriff ${RUN}`).first().waitFor({ timeout: 30000 });
  const s = { actionsMenu: await firm.getByTestId(`disbursement-actions-${disbId}`).count(), writeOffItem: 0 };
  if (s.actionsMenu) {
    await firm.getByTestId(`disbursement-actions-${disbId}`).click();
    s.writeOffItem = await firm.getByTestId(`disbursement-write-off-item-${disbId}`).count();
    await firm.keyboard.press("Escape");
  }
  return s;
}
/** Runs the fee-run wizard to the cherry-pick step for this month and reads Acme's section. */
async function feeRunCherryPick(firm, clientName, shotName) {
  await firm.goto(`${APP}/org/${ORG}/invoices/billing-runs/new`, { waitUntil: "load" });
  await firm.getByRole("heading", { level: 2, name: "Configure fee run" }).waitFor({ timeout: 30000 });
  await firm.getByLabel("Period From").fill(monthStart);
  await firm.getByLabel("Period To").fill(today);
  await firm.getByRole("button", { name: "Next", exact: true }).click();
  await firm.getByLabel(`Select ${clientName}`).waitFor({ timeout: 60000 });
  await firm.getByRole("button", { name: "Next", exact: true }).last().click();
  await firm.getByRole("heading", { level: 2, name: "Review & Cherry-Pick" }).waitFor({ timeout: 30000 });
  const runId = new URL(firm.url()).searchParams.get("billingRunId") || null;
  const section = firm.locator("div.rounded-md").filter({ has: firm.getByRole("button", { name: new RegExp(clientName) }) }).first();
  const s = { excludedBadge: await section.getByText("Excluded", { exact: true }).count() };
  await section.getByRole("button", { name: new RegExp(clientName) }).first().click();
  await firm.waitForTimeout(1500);
  s.lockedText = (await section.locator("[data-testid^='cherry-pick-locked-']").count()) ? (await section.locator("[data-testid^='cherry-pick-locked-']").innerText()).trim() : null;
  s.includeClient = await section.getByRole("button", { name: "Include Client" }).count();
  s.excludeClient = await section.getByRole("button", { name: "Exclude Client" }).count();
  s.urlRunId = runId;
  await shot(firm, shotName);
  return s;
}
async function feeNoteApprove(firm, feeNoteId, shotName) {
  await firm.goto(`${APP}/org/${ORG}/invoices/${feeNoteId}`, { waitUntil: "load" });
  await firm.getByRole("button", { name: "Approve", exact: true }).waitFor({ timeout: 30000 });
  await firm.getByRole("button", { name: "Approve", exact: true }).click();
  await firm.waitForTimeout(2500);
  const alert = firm.getByRole("alert").filter({ hasText: /closed|archived/ });
  const s = { alert: (await alert.count()) ? (await alert.first().innerText()).replace(/\s+/g, " ").trim() : null };
  await shot(firm, shotName);
  s.status = (await apiGet(`/api/invoices/${feeNoteId}`)).status;
  return s;
}

(async () => {
  const browser = await chromium.launch();
  let firm = null;
  let matter = null;
  try {
    const mb = await apiGet("/api/matters");
    matter = (Array.isArray(mb) ? mb : mb.content || []).find((m) => m.name === MATTER);
    const full = await apiGet(`/api/matters/${matter.id}`);
    const clientId = full.customerId || full.clientId;
    const client = await apiGet(`/api/clients/${clientId}`);
    out.matter = { id: matter.id, name: matter.name, statusAtStart: full.status, clientId, clientName: client.name };
    check("start: the matter is ACTIVE", full.status === "ACTIVE", full.status);
    firm = await firmLogin(browser);

    // Setup (UI): T, claim, 2 x 1h, checklist item, fee estimate.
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
    await logTimeInUi(firm, matter.id, `OBS r2 ${RUN} E1`);
    await logTimeInUi(firm, matter.id, `OBS r2 ${RUN} E2`);
    const entries = await apiGet(`/api/tasks/${out.task.id}/time-entries`);
    out.fixtures.timeEntries = entries.map((e) => ({ id: e.id, date: e.date, durationMinutes: e.durationMinutes, description: e.description }));
    const e1 = entries.find((e) => e.description === `OBS r2 ${RUN} E1`);
    let sheet = await openSheet(firm, matter.id);
    await sheet.getByPlaceholder("Add a sub-item...").fill(ITEM);
    await sheet.getByRole("button", { name: "Add", exact: true }).click();
    await sheet.getByText(ITEM).waitFor({ timeout: 15000 });
    for (let i = 0; i < 20 && !out.fixtures.checklistItem; i++) {
      out.fixtures.checklistItem = (await apiGet(`/api/tasks/${out.task.id}/items`)).find((x) => x.title === ITEM);
      if (!out.fixtures.checklistItem) await firm.waitForTimeout(500);
    }
    if (!out.fixtures.checklistItem) throw new Error("checklist item not saved");
    await firm.keyboard.press("Escape");
    await openTab(firm, matter.id, "budget");
    await firm.getByRole("button", { name: /Set (a )?fee estimate/i }).first().click();
    const bd = firm.getByRole("dialog");
    await bd.locator("#budgetHours").fill("10");
    await bd.getByRole("button", { name: "Save fee estimate" }).click();
    await bd.waitFor({ state: "hidden", timeout: 15000 });
    step(`UI setup: task ${out.task.id}, 2 x 1h, checklist item, 10h fee estimate`);

    // Setup (API fixtures, disclosed): disbursement D and draft fee note F from E1.
    const d = await apiWrite("POST", "/api/legal/disbursements", { matterId: matter.id, clientId, category: "SHERIFF_FEES", description: `OBS r2 sheriff ${RUN}`, amount: 250.0, paymentSource: "OFFICE_ACCOUNT", incurredDate: today, supplierName: "Sheriff Pretoria", supplierReference: `OBS-${RUN}` });
    out.fixtures.disbursement = { status: d.status, id: d.response && d.response.id, approvalStatus: d.response && d.response.approvalStatus, billingStatus: d.response && d.response.billingStatus };
    const f = await apiWrite("POST", "/api/invoices", { clientId, currency: "ZAR", timeEntryIds: [e1.id] });
    out.fixtures.feeNote = { status: f.status, id: f.response && f.response.id, feeNoteStatus: f.response && f.response.status, detail: f.response && f.response.detail };
    check("fixtures: disbursement D (DRAFT/UNBILLED) and draft fee note F from E1 created via API", d.status === 201 && f.status === 201, out.fixtures);
    const D = out.fixtures.disbursement.id;
    const F = out.fixtures.feeNote.id;
    save();

    // 1. ACTIVE baseline (UI).
    out.ui.active = {};
    out.ui.active.sheet = (await sheetState(firm, matter.id, "1a-active-task-sheet")).s;
    await firm.keyboard.press("Escape");
    out.ui.active.budget = await budgetState(firm, matter.id);
    await shot(firm, "1b-active-fee-estimate");
    out.ui.active.disbursement = await disbursementState(firm, matter.id, D);
    check("ACTIVE: sheet has Mark Done, Edit Recurrence, add-item input and an enabled tick", out.ui.active.sheet.markDone === 1 && out.ui.active.sheet.editRecurrence === 1 && out.ui.active.sheet.addItemInput === 1 && out.ui.active.sheet.tickDisabled === false, out.ui.active.sheet);
    check("ACTIVE: fee estimate offers Edit and Delete", out.ui.active.budget.edit === 1 && out.ui.active.budget.delete === 1, out.ui.active.budget);
    check("ACTIVE: D has a row actions menu with Write off", out.ui.active.disbursement.actionsMenu === 1 && out.ui.active.disbursement.writeOffItem === 1, out.ui.active.disbursement);
    save();

    // 2. Close through the UI (override).
    await closeMatterInUi(firm, matter.id);
    out.matter.afterClose = await matterStatus(matter.id);
    check("closed through the UI: matter status CLOSED (read-only GET)", out.matter.afterClose === "CLOSED", out.matter.afterClose);
    step("firm UI: closed the matter with override");

    // 3. CLOSED.
    out.ui.closed = {};
    out.ui.closed.sheet = (await sheetState(firm, matter.id, "3a-closed-task-sheet-read-only")).s;
    await firm.keyboard.press("Escape");
    check("CLOSED: task sheet read-only (no Mark Done, no Edit Recurrence, no add-item input, tick disabled)", out.ui.closed.sheet.markDone === 0 && out.ui.closed.sheet.editRecurrence === 0 && out.ui.closed.sheet.addItemInput === 0 && out.ui.closed.sheet.tickPresent === 1 && out.ui.closed.sheet.tickDisabled === true, out.ui.closed.sheet);
    const itemId = out.fixtures.checklistItem.id;
    out.api.toggleOnClosed = await apiWrite("PUT", `/api/tasks/${out.task.id}/items/${itemId}/toggle`);
    const after = (await apiGet(`/api/tasks/${out.task.id}/items`)).find((i) => i.id === itemId);
    check(`CLOSED: a checklist tick is refused (400 "${TASK_DETAIL}") and the item stays unticked`, out.api.toggleOnClosed.status === 400 && out.api.toggleOnClosed.response.detail === TASK_DETAIL && after.completed === false, { toggle: out.api.toggleOnClosed, completed: after.completed });
    out.ui.closed.budget = await budgetState(firm, matter.id);
    await shot(firm, "3b-closed-fee-estimate-no-delete");
    check("CLOSED: no fee-estimate Edit and no Delete", out.ui.closed.budget.edit === 0 && out.ui.closed.budget.delete === 0, out.ui.closed.budget);
    out.ui.closed.disbursement = await disbursementState(firm, matter.id, D);
    await shot(firm, "3c-closed-disbursement-no-write-off");
    check("CLOSED: no row actions on D (no Write off)", out.ui.closed.disbursement.actionsMenu === 0 && out.ui.closed.disbursement.writeOffItem === 0, out.ui.closed.disbursement);
    out.ui.closed.feeNote = await feeNoteApprove(firm, F, "3d-closed-draft-approve-refused");
    check(`CLOSED: Approve on the surviving draft is refused with "${BILL_DETAIL}" and it stays DRAFT`, out.ui.closed.feeNote.alert && out.ui.closed.feeNote.alert.includes(BILL_DETAIL) && out.ui.closed.feeNote.status === "DRAFT", out.ui.closed.feeNote);
    save();
    out.ui.closed.feeRun = await feeRunCherryPick(firm, out.matter.clientName, "3e-closed-fee-run-excluded-no-include");
    check(`CLOSED: the fee run shows ${out.matter.clientName} Excluded with the locked reason and no Include Client`, out.ui.closed.feeRun.excludedBadge === 1 && out.ui.closed.feeRun.lockedText && out.ui.closed.feeRun.lockedText.includes(LOCKED_REASON) && out.ui.closed.feeRun.includeClient === 0, out.ui.closed.feeRun);
    const runs = await apiGet("/api/billing-runs");
    out.fixtures.closedRun = (runs.content || runs).map((r) => ({ id: r.id, status: r.status, name: r.name })).slice(0, 3);
    step("closed: sheet, tick, fee estimate, disbursement, draft approve, fee run observed");
    save();

    // 4. Reopen, then the actions are back.
    await reopenMatterInUi(firm, matter.id);
    out.matter.afterReopen = await matterStatus(matter.id);
    check("reopened through the UI: matter status ACTIVE (read-only GET)", out.matter.afterReopen === "ACTIVE", out.matter.afterReopen);
    out.ui.reopened = {};
    const rs = await sheetState(firm, matter.id, null);
    out.ui.reopened.sheet = rs.s;
    await rs.sheet.getByLabel(`Toggle ${ITEM}`).click();
    await firm.waitForTimeout(1500);
    await shot(firm, "4a-reopened-task-sheet-ticked");
    await firm.keyboard.press("Escape");
    out.ui.reopened.itemCompleted = (await apiGet(`/api/tasks/${out.task.id}/items`)).find((i) => i.id === itemId).completed;
    check("REOPENED: Mark Done and the tick are back, and ticking saves (read-only GET)", out.ui.reopened.sheet.markDone === 1 && out.ui.reopened.sheet.tickDisabled === false && out.ui.reopened.itemCompleted === true, out.ui.reopened);
    out.ui.reopened.budget = await budgetState(firm, matter.id);
    await shot(firm, "4b-reopened-fee-estimate");
    check("REOPENED: fee estimate Edit and Delete are back", out.ui.reopened.budget.edit === 1 && out.ui.reopened.budget.delete === 1, out.ui.reopened.budget);
    out.ui.reopened.disbursement = await disbursementState(firm, matter.id, D);
    await shot(firm, "4c-reopened-disbursement");
    check("REOPENED: D's row actions with Write off are back", out.ui.reopened.disbursement.actionsMenu === 1 && out.ui.reopened.disbursement.writeOffItem === 1, out.ui.reopened.disbursement);
    out.ui.reopened.feeNote = await feeNoteApprove(firm, F, "4d-reopened-draft-approved");
    check("REOPENED: Approve on F works (APPROVED, read-only GET)", out.ui.reopened.feeNote.status === "APPROVED" && !out.ui.reopened.feeNote.alert, out.ui.reopened.feeNote);
    out.ui.reopened.feeRun = await feeRunCherryPick(firm, out.matter.clientName, "4e-reopened-fee-run-included");
    check(`REOPENED: a new fee run includes ${out.matter.clientName} (not Excluded, Exclude Client offered)`, out.ui.reopened.feeRun.excludedBadge === 0 && out.ui.reopened.feeRun.excludeClient === 1 && !out.ui.reopened.feeRun.lockedText, out.ui.reopened.feeRun);
    step("reopened: actions back");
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
    out.restore.residue = "T, E1/E2, the checklist item, the fee estimate, D, F (approved), the fee runs, the closure + reopen log rows: wiped with e2e-down after OBS";
    out.finishedAt = new Date().toISOString();
    out.allChecksPass = !out.error && !out.restoreError && out.restore.matterStatus === "ACTIVE" && out.checks.length > 0 && out.checks.every((c) => c.ok);
    save();
    await browser.close();
    process.exitCode = out.allChecksPass ? 0 : 1;
    console.log(JSON.stringify({ allChecksPass: out.allChecksPass, error: out.error, restoreError: out.restoreError, checks: out.checks.length, failed: out.checks.filter((c) => !c.ok).map((c) => c.name) }, null, 2));
  }
})();
