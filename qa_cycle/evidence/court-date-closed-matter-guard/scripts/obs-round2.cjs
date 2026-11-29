// PR #1908 fix round 1 — OBS rerun (closed + archived wording, no Actions column). Helpers copied
// from obs.cjs (round 0). D-135(b) court dates on a closed matter cannot be changed — OBS through the UI (real Chromium via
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
const ARCH_TITLE = "Matter is archived";
const ARCH_DETAIL = "This matter is archived. Restore it to change court dates.";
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
const save = () => fs.writeFileSync(path.join(OUT, "obs-round2.json"), JSON.stringify(out, null, 2));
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
    headers: (await tab.getByTestId("court-date-list").getByRole("columnheader").allInnerTexts()).map((t) => t.trim().toUpperCase()),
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


async function archiveInUi(firm, matterId) {
  await firm.goto(`${APP}/org/${ORG}/matters/${matterId}`, { waitUntil: "load" });
  await firm.getByTestId("overflow-actions-trigger").first().click();
  await firm.getByTestId("overflow-actions-menu").getByRole("menuitem", { name: "Archive Matter" }).click();
  await firm.getByTestId("archived-project-banner").waitFor({ timeout: 30000 });
}
async function restoreInUi(firm, matterId) {
  await firm.goto(`${APP}/org/${ORG}/matters/${matterId}`, { waitUntil: "load" });
  const banner = firm.getByTestId("archived-project-banner");
  await banner.getByRole("button", { name: "Restore" }).click();
  await banner.waitFor({ state: "detached", timeout: 30000 });
}
async function diaryPostponeRefusal(firm, H, today, tag) {
  await firm.goto(`${APP}/org/${ORG}/diary?view=list&from=${H.date}`, { waitUntil: "load" });
  // The List view's panel (the page can show the same event in a second list too).
  const panel = firm.locator('[id$="-content-list"]');
  // .first(): the event can render twice on the page (attempts 1-2 hit a strict-mode violation).
  await panel.getByTestId(`diary-event-${H.id}`).first().waitFor({ timeout: 30000 });
  await panel.getByTestId(`diary-row-actions-${H.id}`).first().click();
  await firm.getByRole("menuitem", { name: "Postpone", exact: true }).click();
  const pd = firm.getByTestId("postpone-dialog");
  await pd.waitFor();
  await pd.getByLabel("New Date").fill(addDays(today, 30));
  await pd.getByLabel("Reason").fill(`OBS ${RUN} postpone (${tag})`);
  await pd.getByRole("button", { name: "Postpone" }).click();
  await pd.locator("p.text-red-600").waitFor({ timeout: 15000 });
  const msg = (await pd.locator("p.text-red-600").innerText()).trim();
  await shot(firm, `${tag}-diary-postpone-refused`);
  await pd.getByRole("button", { name: "Cancel" }).click();
  await pd.waitFor({ state: "hidden", timeout: 15000 });
  return msg;
}

(async () => {
  const browser = await chromium.launch();
  let firm = null;
  let matter = null;
  const H = { courtName: `OBS-D135b-r2 ${RUN}`, reference: `D135b-r2-${RUN}`, state: "none" };
  try {
    const mb = await apiGet("/api/matters");
    matter = (Array.isArray(mb) ? mb : mb.content || []).find((m) => m.name === MATTER);
    out.matter = { id: matter.id, name: matter.name, statusAtStart: matter.status };
    check("start: the matter is ACTIVE", matter.status === "ACTIVE", matter.status);
    const today = dateIn("Africa/Johannesburg", new Date());
    out.todaySA = today;
    H.date = addDays(today, 5);
    firm = await firmLogin(browser);

    // 1. ACTIVE: schedule H; Actions column present.
    await openCourtTab(firm, matter.id);
    H.state = "creating";
    await createHearing(firm, H.date, H.courtName, H.reference);
    H.state = "open";
    const list = await apiGet(`/api/court-dates?matterId=${matter.id}&size=200`);
    H.id = (list.content || list).find((c) => c.courtName === H.courtName).id;
    out.H = H;
    out.ui.active = await tabState(firm);
    await shot(firm, "1-active-tab");
    check("ACTIVE: New Court Date, row actions and an Actions column; no note", out.ui.active.newCourtDate === 1 && out.ui.active.actionsButtons > 0 && out.ui.active.headers.includes("ACTIONS") && out.ui.active.note === null, out.ui.active);

    // 2. CLOSED through the UI: closed wording, no Actions column.
    await closeMatterInUi(firm, matter.id);
    out.matter.afterClose = await matterStatus(matter.id);
    check("closed through the UI (override): CLOSED", out.matter.afterClose === "CLOSED", out.matter.afterClose);
    await openCourtTab(firm, matter.id);
    out.ui.closed = await tabState(firm);
    await shot(firm, "2-closed-tab");
    check("CLOSED: no New Court Date, no row actions, NO Actions column, the closed note", out.ui.closed.newCourtDate === 0 && out.ui.closed.actionsButtons === 0 && !out.ui.closed.headers.includes("ACTIONS") && out.ui.closed.note === DETAIL, out.ui.closed);
    out.api.closedCancel = await apiWrite("POST", `/api/court-dates/${H.id}/cancel`, { reason: "direct write on a closed matter" });
    check(`API (CLOSED): direct cancel -> 400 "${TITLE}" / closed detail`, out.api.closedCancel.status === 400 && out.api.closedCancel.response.title === TITLE && out.api.closedCancel.response.detail === DETAIL, out.api.closedCancel);
    out.ui.closedDiaryMessage = await diaryPostponeRefusal(firm, H, today, "2b-closed");
    check("Diary (CLOSED): Postpone refused with the closed message", out.ui.closedDiaryMessage === DETAIL, out.ui.closedDiaryMessage);

    // 3. Reopen through the UI.
    await reopenMatterInUi(firm, matter.id);
    out.matter.afterReopen = await matterStatus(matter.id);
    check("reopened through the UI: ACTIVE", out.matter.afterReopen === "ACTIVE", out.matter.afterReopen);

    // 4. ARCHIVED through the UI: archived wording in the tab, API and Diary.
    await archiveInUi(firm, matter.id);
    out.matter.afterArchive = await matterStatus(matter.id);
    check("archived through the UI: ARCHIVED", out.matter.afterArchive === "ARCHIVED", out.matter.afterArchive);
    await openCourtTab(firm, matter.id);
    out.ui.archived = await tabState(firm);
    await shot(firm, "3-archived-tab");
    check("ARCHIVED: no New Court Date, no row actions, NO Actions column, the archived note", out.ui.archived.newCourtDate === 0 && out.ui.archived.actionsButtons === 0 && !out.ui.archived.headers.includes("ACTIONS") && out.ui.archived.note === ARCH_DETAIL, out.ui.archived);
    out.api.archivedCancel = await apiWrite("POST", `/api/court-dates/${H.id}/cancel`, { reason: "direct write on an archived matter" });
    check(`API (ARCHIVED): direct cancel -> 400 "${ARCH_TITLE}" / archived detail`, out.api.archivedCancel.status === 400 && out.api.archivedCancel.response.title === ARCH_TITLE && out.api.archivedCancel.response.detail === ARCH_DETAIL, out.api.archivedCancel);
    out.ui.archivedDiaryMessage = await diaryPostponeRefusal(firm, H, today, "3b-archived");
    check("Diary (ARCHIVED): Postpone refused with the archived message", out.ui.archivedDiaryMessage === ARCH_DETAIL, out.ui.archivedDiaryMessage);
    out.api.Hafter = await apiGet(`/api/court-dates/${H.id}`);
    check("H unchanged after every refused write (SCHEDULED, same date)", out.api.Hafter.status === "SCHEDULED" && out.api.Hafter.scheduledDate === H.date, out.api.Hafter);

    // 5. Restore through the UI: actions back.
    await restoreInUi(firm, matter.id);
    out.matter.afterRestore = await matterStatus(matter.id);
    await openCourtTab(firm, matter.id);
    out.ui.restored = await tabState(firm);
    await shot(firm, "4-restored-tab");
    check("restored: ACTIVE; New Court Date, row actions and Actions column back; no note", out.matter.afterRestore === "ACTIVE" && out.ui.restored.newCourtDate === 1 && out.ui.restored.actionsButtons > 0 && out.ui.restored.headers.includes("ACTIONS") && out.ui.restored.note === null, { status: out.matter.afterRestore, ui: out.ui.restored });
    check("no console errors on the firm app", !out.console.length, out.console);
  } catch (e) {
    out.error = String(e && e.stack ? e.stack : e);
    if (firm) await shot(firm, "error").catch(() => {});
  } finally {
    try {
      const st = firm && matter ? await matterStatus(matter.id) : null;
      if (st === "CLOSED") await reopenMatterInUi(firm, matter.id);
      if (st === "ARCHIVED") await restoreInUi(firm, matter.id);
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
      }
    } catch (e) {
      out.restoreError = String(e).slice(0, 400);
    }
    out.finishedAt = new Date().toISOString();
    out.allChecksPass = !out.error && !out.restoreError && out.restore.matterStatus === "ACTIVE" && out.checks.length > 0 && out.checks.every((c) => c.ok);
    save();
    await browser.close();
    process.exitCode = out.allChecksPass ? 0 : 1;
    console.log(JSON.stringify({ allChecksPass: out.allChecksPass, error: out.error, restoreError: out.restoreError, checks: out.checks.length, failed: out.checks.filter((c) => !c.ok).map((c) => c.name) }, null, 2));
  }
})();
