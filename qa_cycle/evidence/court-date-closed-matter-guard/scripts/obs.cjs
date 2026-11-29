// D-135(b) court dates on a closed matter cannot be changed — OBS through the UI (real Chromium via
// the Playwright library). E2E mock-auth stack built from this worktree: firm app :3001, backend
// :8081, IDP :8090. Modelled on PR #1906's OBS script
// (qa_cycle/evidence/court-reopen-postpone-reason/scripts/obs.cjs).
//
// Flow (firm UI, Alice = owner) on Website Redesign (Acme):
//   1. Court dates tab (ACTIVE): schedule HEARING H on SA-today +5; New Court Date + row actions shown.
//   2. Close the matter through the UI (Close matter → gates fail on the open hearing → override with
//      justification; closure letter and statement unticked so nothing is generated or sent).
//   3. Court dates tab (CLOSED): H still listed; no New Court Date, no row actions, the note.
//   4. API evidence: a direct cancel of H and a direct create on the matter are refused with the
//      400 ProblemDetail; H is unchanged (read-only GET).
//   5. Diary (list view): H is listed (it stays SCHEDULED); its row actions stay (option b) — Postpone
//      is refused and the dialog shows the backend's message; H is unchanged.
//   6. Reopen the matter through the UI → the tab offers New Court Date and H's actions again.
// Restore (finally): the matter is ACTIVE again (step 6, or reopened in finally); H is cancelled
// through the UI (CANCELLED is terminal, so it is residue; the stack is wiped with e2e-down after OBS).
// No SQL; the non-UI calls are read-only GETs plus the two refused writes of step 4.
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
const TITLE = "Matter is closed";
const DETAIL = "This matter is closed. Reopen it to change court dates.";
const JUSTIFICATION = `OBS D-135(b) ${RUN}: closing with the hearing still set, to observe the court-date lock.`;
const CANCEL_REASON = `OBS restore ${RUN}`;

const esc = (t) => t.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
const cell = (page, text) => page.locator("td", { hasText: new RegExp(`^${esc(text)}$`) });
const courtRow = (page, name) => page.getByTestId("court-date-list").locator("tbody").filter({ has: cell(page, name) });
const dateIn = (zone, at) =>
  new Intl.DateTimeFormat("en-CA", { timeZone: zone, year: "numeric", month: "2-digit", day: "2-digit" }).format(at);
const addDays = (iso, n) => {
  const [y, m, d] = iso.split("-").map(Number);
  return new Date(Date.UTC(y, m - 1, d + n)).toISOString().slice(0, 10);
};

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
/** The refused direct writes of step 4: method, path, body → status + ProblemDetail. */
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
  await courtRow(firm, courtName).waitFor({ timeout: 15000 });
}
async function menuItems(firm, row) {
  await row.getByRole("button", { name: "Actions" }).click();
  await firm.getByRole("menuitem").first().waitFor();
  const items = await firm.getByRole("menuitem").allInnerTexts();
  await firm.keyboard.press("Escape");
  await firm.getByRole("menuitem").first().waitFor({ state: "detached" });
  return items;
}
/** What the tab offers: New Court Date, Actions buttons, the closed-matter note. */
async function tabState(firm) {
  const tab = firm.getByTestId("project-court-dates-tab");
  await tab.getByTestId("court-date-list").waitFor({ timeout: 30000 });
  const note = tab.getByTestId("court-dates-matter-closed-note");
  return {
    newCourtDate: await tab.getByTestId("create-court-date-trigger").count(),
    actionsButtons: await tab.getByTestId("court-date-list").getByRole("button", { name: "Actions" }).count(),
    note: (await note.count()) ? (await note.innerText()).trim() : null,
  };
}
async function matterStatus(id) {
  return (await apiGet(`/api/matters/${id}`)).status;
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
  await dialog.getByTestId("matter-reopen-notes-input").fill(`OBS D-135(b) ${RUN}: reopened to change court dates.`);
  await dialog.getByTestId("matter-reopen-confirm-btn").click();
  await dialog.waitFor({ state: "hidden", timeout: 30000 });
  await firm.getByTestId("close-matter-btn").waitFor({ timeout: 30000 });
}

(async () => {
  const browser = await chromium.launch();
  let firm = null;
  let matter = null;
  const H = { courtName: `OBS-D135b ${RUN}`, reference: `D135b-${RUN}`, state: "none" };
  try {
    const mb = await apiGet("/api/matters");
    matter = (Array.isArray(mb) ? mb : mb.content || []).find((m) => m.name === MATTER);
    out.matter = { id: matter.id, name: matter.name, statusAtStart: matter.status };
    check("start: the matter is ACTIVE", matter.status === "ACTIVE", matter.status);
    const today = dateIn("Africa/Johannesburg", new Date());
    out.todaySA = today;
    H.date = addDays(today, 5);
    firm = await firmLogin(browser);

    // 1. ACTIVE: schedule H; the tab offers New Court Date and H's actions.
    await openCourtTab(firm, matter.id);
    H.state = "creating";
    await createHearing(firm, H.date, H.courtName, H.reference);
    H.state = "open";
    const list = await apiGet(`/api/court-dates?matterId=${matter.id}&size=200`);
    H.id = (list.content || list).find((c) => c.courtName === H.courtName).id;
    out.H = H;
    step(`firm UI: scheduled HEARING "${H.courtName}" on ${H.date} (SA today +5), id ${H.id}`);
    out.ui.active = await tabState(firm);
    out.ui.activeMenu = await menuItems(firm, courtRow(firm, H.courtName));
    await shot(firm, "1-active-tab");
    check("ACTIVE: New Court Date shown, row actions shown, no note", out.ui.active.newCourtDate === 1 && out.ui.active.actionsButtons > 0 && out.ui.active.note === null, out.ui.active);
    check("ACTIVE: H offers Edit / Postpone / Cancel / Record Outcome", JSON.stringify(out.ui.activeMenu) === JSON.stringify(["Edit", "Postpone", "Cancel", "Record Outcome"]), out.ui.activeMenu);
    save();

    // 2. Close the matter through the UI (override: H is still open).
    await closeMatterInUi(firm, matter.id);
    await shot(firm, "2c-matter-closed");
    out.matter.afterClose = await matterStatus(matter.id);
    check("closed through the UI: matter status CLOSED (read-only GET)", out.matter.afterClose === "CLOSED", out.matter.afterClose);
    check("the closure dialog's failing gates included NO_OPEN_COURT_DATES", (out.ui.closureGateFails || []).includes("matter-closure-gate-fail-NO_OPEN_COURT_DATES"), out.ui.closureGateFails);
    step("firm UI: closed the matter with override");

    // 3. CLOSED: no write actions, the note.
    await openCourtTab(firm, matter.id);
    out.ui.closed = await tabState(firm);
    out.ui.closedRowListed = (await courtRow(firm, H.courtName).count()) === 1;
    await shot(firm, "3-closed-tab");
    check("CLOSED: H still listed", out.ui.closedRowListed, null);
    check("CLOSED: no New Court Date, no row actions, the note", out.ui.closed.newCourtDate === 0 && out.ui.closed.actionsButtons === 0 && out.ui.closed.note === DETAIL, out.ui.closed);
    save();

    // 4. API evidence: direct writes refused with the ProblemDetail; H unchanged.
    out.api.cancel = await apiWrite("POST", `/api/court-dates/${H.id}/cancel`, { reason: "direct write on a closed matter" });
    out.api.create = await apiWrite("POST", "/api/court-dates", { matterId: matter.id, dateType: "HEARING", scheduledDate: addDays(today, 40), courtName: `OBS-D135b ${RUN} direct` });
    for (const k of ["cancel", "create"]) {
      const r = out.api[k];
      check(`API: direct ${k} on the closed matter → 400 "${TITLE}" / detail`, r.status === 400 && r.response && r.response.status === 400 && r.response.title === TITLE && r.response.detail === DETAIL, r);
    }
    out.api.HafterDirect = await apiGet(`/api/court-dates/${H.id}`);
    const after = await apiGet(`/api/court-dates?matterId=${matter.id}&size=200`);
    check("API: H still SCHEDULED, no court date created", out.api.HafterDirect.status === "SCHEDULED" && !(after.content || after).some((c) => c.courtName === `OBS-D135b ${RUN} direct`), out.api.HafterDirect.status);
    step("API: direct cancel + create on the closed matter refused");
    save();

    // 5. Diary (list view of H's month — the List view shows one month): H listed; Postpone refused
    // with the backend message. (First attempt used from=today: H at +5 fell in the next month.)
    await firm.goto(`${APP}/org/${ORG}/diary?view=list&from=${H.date}`, { waitUntil: "load" });
    const ev = firm.getByTestId(`diary-event-${H.id}`);
    await ev.waitFor({ timeout: 30000 });
    out.ui.diaryRowText = (await ev.innerText()).replace(/\s+/g, " ").trim();
    await firm.getByTestId(`diary-row-actions-${H.id}`).click();
    out.ui.diaryMenu = await firm.getByTestId(`diary-row-actions-menu-${H.id}`).getByRole("menuitem").allInnerTexts();
    await shot(firm, "4a-diary-row-actions");
    await firm.getByRole("menuitem", { name: "Postpone", exact: true }).click();
    const pd = firm.getByTestId("postpone-dialog");
    await pd.waitFor();
    await pd.getByLabel("New Date").fill(addDays(today, 30));
    await pd.getByLabel("Reason").fill(`OBS ${RUN} postpone on a closed matter`);
    await pd.getByRole("button", { name: "Postpone" }).click();
    await pd.getByText(DETAIL).waitFor({ timeout: 15000 });
    out.ui.diaryDialogError = DETAIL;
    await shot(firm, "4b-diary-postpone-refused");
    await pd.getByRole("button", { name: "Cancel" }).click();
    await pd.waitFor({ state: "hidden", timeout: 15000 });
    out.api.HafterDiary = await apiGet(`/api/court-dates/${H.id}`);
    check("Diary: H listed on the closed matter, with its actions (option b)", JSON.stringify(out.ui.diaryMenu) === JSON.stringify(["Postpone", "Record outcome", "Cancel"]), out.ui.diaryMenu);
    check("Diary: Postpone refused; the dialog shows the backend's message; H unchanged", out.ui.diaryDialogError === DETAIL && out.api.HafterDiary.status === "SCHEDULED" && out.api.HafterDiary.scheduledDate === H.date, out.api.HafterDiary);
    step("Diary: Postpone on H refused with the closed-matter message");
    save();

    // 6. Reopen the matter through the UI: actions back.
    await reopenMatterInUi(firm, matter.id);
    out.matter.afterReopen = await matterStatus(matter.id);
    check("reopened through the UI: matter status ACTIVE (read-only GET)", out.matter.afterReopen === "ACTIVE", out.matter.afterReopen);
    await openCourtTab(firm, matter.id);
    out.ui.reopened = await tabState(firm);
    out.ui.reopenedMenu = await menuItems(firm, courtRow(firm, H.courtName));
    await shot(firm, "5-reopened-tab");
    check("REOPENED: New Court Date and row actions back, no note", out.ui.reopened.newCourtDate === 1 && out.ui.reopened.actionsButtons > 0 && out.ui.reopened.note === null, out.ui.reopened);
    check("REOPENED: H offers Edit / Postpone / Cancel / Record Outcome again", JSON.stringify(out.ui.reopenedMenu) === JSON.stringify(["Edit", "Postpone", "Cancel", "Record Outcome"]), out.ui.reopenedMenu);
    step("firm UI: reopened the matter; court-date actions back");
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
      if (firm && matter && H.state === "open") {
        await openCourtTab(firm, matter.id);
        const r = courtRow(firm, H.courtName);
        await r.getByRole("button", { name: "Actions" }).click();
        await firm.getByRole("menuitem", { name: "Cancel", exact: true }).click();
        const dlg = firm.getByTestId("cancel-court-date-dialog");
        await dlg.getByLabel("Reason").fill(CANCEL_REASON);
        await dlg.getByRole("button", { name: "Cancel Court Date" }).click();
        await dlg.waitFor({ state: "hidden", timeout: 15000 });
        H.state = "cancelled";
        step(`restore: cancelled "${H.courtName}"`);
      }
    } catch (e) {
      out.restoreError = String(e).slice(0, 400);
    }
    out.restore.residue = H.state === "cancelled" ? [{ courtName: H.courtName, date: H.date, why: "CANCELLED is terminal in the firm UI; the closure log entry stays; stack wiped with e2e-down after OBS" }] : [];
    out.finishedAt = new Date().toISOString();
    out.allChecksPass = !out.error && !out.restoreError && out.restore.matterStatus === "ACTIVE" && out.checks.length > 0 && out.checks.every((c) => c.ok);
    save();
    await browser.close();
    process.exitCode = out.allChecksPass ? 0 : 1;
    console.log(JSON.stringify({ allChecksPass: out.allChecksPass, error: out.error, restoreError: out.restoreError, checks: out.checks.length, failed: out.checks.filter((c) => !c.ok).map((c) => c.name) }, null, 2));
  }
})();
