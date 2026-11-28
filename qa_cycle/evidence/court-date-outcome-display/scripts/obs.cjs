// Court-date outcome shown on the matter's Court dates list — OBS through the UI (real Chromium via
// the Playwright library). E2E mock-auth stack: firm app :3001, backend :8081, IDP :8090. Modelled on
// PR #1906's OBS script (qa_cycle/evidence/court-reopen-postpone-reason/scripts/obs.cjs).
//
// Fixtures (firm UI, Alice) on Website Redesign (Acme) → Diary tab group → Court dates panel:
//   H  HEARING +5 → Record Outcome typed over 3 lines, one of them long → "Outcome: <text>" with its
//      line breaks kept (white-space: pre-line) and the long line wrapped (round 2, #1907 review)
//   P  HEARING +6 → Postpone to +40 with a reason                     → "Postponement reason: <reason>"
//      (the replacement row on +40 shows no line)
//   C  HEARING +7 → Cancel with a reason                              → "Cancellation reason: <reason>"
//   Then on P: Record Outcome → "Outcome: …"; Reopen → read the confirmation copy (ride-along); Reopen
//   → with #1906 on main the "Postponed: <reason>" note is restored → "Postponement reason: <reason>".
// Each outcome line is screenshotted in light and dark mode (kazi-theme in localStorage).
// Readings: the rendered outcome line per court date (data-testid court-date-outcome-<id>) compared
// with the backend row's `outcome` (read-only GET). Restore (finally): open fixtures are cancelled
// through the UI (CANCELLED is terminal, so rows are residue; the stack is wiped with e2e-down).
// No SQL; the only non-UI calls are read-only GETs.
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
// Three typed lines; the middle one is long enough to wrap inside max-w-prose.
const OUTCOME =
  `Judgment reserved, costs in the cause.\n` +
  `The court directed the parties to file supplementary heads of argument within ten court days, ` +
  `and the matter stands down until judgment is delivered.\n` +
  `Next step: diarise the filing deadline (${RUN})`;
const OUTCOME_LINES = OUTCOME.split("\n").length;
const POSTPONE_REASON = `Counsel unavailable ${RUN}`;
const CANCEL_REASON = `Matter settled out of court ${RUN}`;
const P_OUTCOME = `Order granted by agreement ${RUN}`;
const RESTORE_REASON = `OBS restore ${RUN}`;

const esc = (t) => t.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
const cell = (page, text) => page.locator("td", { hasText: new RegExp(`^${esc(text)}$`) });
const courtRow = (page, name, date) =>
  page.getByTestId("court-date-list").locator("tr").filter({ has: cell(page, name) }).filter({ has: cell(page, date) });
const dateIn = (zone, at) =>
  new Intl.DateTimeFormat("en-CA", { timeZone: zone, year: "numeric", month: "2-digit", day: "2-digit" }).format(at);
const addDays = (iso, n) => {
  const [y, m, d] = iso.split("-").map(Number);
  return new Date(Date.UTC(y, m - 1, d + n)).toISOString().slice(0, 10);
};

const out = { startedAt: new Date().toISOString(), gitHead: execSync("git rev-parse HEAD", { cwd: W }).toString().trim(), run: RUN, journal: [], steps: [], console: [], checks: [], readings: {}, restore: {} };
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
async function firmCourtDates(matterId) {
  const r = await fetch(`${API}/api/court-dates?matterId=${matterId}&size=200`, { headers: { Authorization: `Bearer ${await firmToken()}` } });
  if (!r.ok) throw new Error(`GET /api/court-dates -> ${r.status}`);
  const b = await r.json();
  return Array.isArray(b) ? b : b.content || [];
}
async function apiRow(matterId, courtName, date) {
  const hit = (await firmCourtDates(matterId)).filter((c) => c.courtName === courtName && c.scheduledDate === date);
  if (hit.length !== 1) throw new Error(`expected one court date ${courtName} ${date}, got ${hit.length}`);
  return hit[0];
}

async function firmLogin(browser) {
  const ctx = await browser.newContext({ viewport: { width: 1440, height: 900 }, timezoneId: "Africa/Johannesburg" });
  const page = await ctx.newPage();
  page.on("console", (m) => m.type() === "error" && out.console.push(m.text().slice(0, 300)));
  page.on("pageerror", (e) => out.console.push(String(e).slice(0, 300)));
  await page.goto(`${APP}/mock-login`, { waitUntil: "load" });
  await page.getByRole("button", { name: "Sign In", exact: true }).click();
  await page.waitForURL(/\/org\/.*\/dashboard/, { timeout: 60000 });
  return page;
}

async function setTheme(page, theme) {
  await page.evaluate((t) => localStorage.setItem("kazi-theme", t), theme);
}

/** Open the matter and its Court dates panel through the tab bar (the "Diary" group). */
async function openCourtTab(firm, matterId) {
  await firm.goto(`${APP}/org/${ORG}/matters/${matterId}`, { waitUntil: "load" });
  const diaryTab = firm.getByTestId("tab-group-schedule");
  await diaryTab.click();
  await firm.getByTestId("project-court-dates-tab").waitFor({ timeout: 30000 });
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
  await courtRow(firm, courtName, date).waitFor({ timeout: 15000 });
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
async function cancelHearing(firm, row, reason) {
  await pick(firm, row, "Cancel");
  const dlg = firm.getByTestId("cancel-court-date-dialog");
  await dlg.getByLabel("Reason").fill(reason);
  await dlg.getByRole("button", { name: "Cancel Court Date" }).click();
  await dlg.waitFor({ state: "hidden", timeout: 15000 });
  await waitStatus(row, "Cancelled");
}

/** The rendered outcome line of one court date (null when absent) and its computed colours. */
async function outcomeLine(firm, id) {
  const line = firm.getByTestId(`court-date-outcome-${id}`);
  if ((await line.count()) === 0) return null;
  return line.evaluate((el) => {
    const label = el.querySelector("span");
    const cs = getComputedStyle(el);
    return {
      text: el.textContent,
      whiteSpace: cs.whiteSpace,
      color: cs.color,
      labelColor: label ? getComputedStyle(label).color : null,
      lines: Math.round(el.getBoundingClientRect().height / parseFloat(cs.lineHeight)),
      html: document.documentElement.className,
    };
  });
}

/** Screenshot of one court date's row group (main row + outcome line). */
async function groupShot(firm, id, name) {
  const group = firm.getByTestId(`court-date-outcome-${id}`).locator("xpath=ancestor::tbody[1]");
  await group.scrollIntoViewIfNeeded();
  await group.screenshot({ path: path.join(OUT, `obs-${name}.png`), animations: "disabled" });
}

async function readAll(firm, matterId, tag, fixtures) {
  const reading = {};
  for (const f of fixtures) {
    const api = await apiRow(matterId, f.courtName, f.date);
    f.id = api.id;
    reading[f.key] = { status: api.status, apiOutcome: api.outcome, line: await outcomeLine(firm, api.id) };
  }
  out.readings[tag] = reading;
  save();
  return reading;
}

(async () => {
  const browser = await chromium.launch();
  let firm = null;
  let matter = null;
  try {
    const tok = await firmToken();
    const mb = await (await fetch(`${API}/api/matters`, { headers: { Authorization: `Bearer ${tok}` } })).json();
    matter = (Array.isArray(mb) ? mb : mb.content || []).find((m) => m.name === MATTER);
    out.matter = { id: matter.id, name: matter.name };
    const today = dateIn("Africa/Johannesburg", new Date());

    firm = await firmLogin(browser);
    await setTheme(firm, "light");
    await openCourtTab(firm, matter.id);
    step("firm UI: opened Website Redesign → Diary tab → Court dates panel");

    const H = { key: "H-heard", date: addDays(today, 5), courtName: `OBS-OUT ${RUN} H`, state: "creating" };
    const P = { key: "P-postponed", date: addDays(today, 6), newDate: addDays(today, 40), courtName: `OBS-OUT ${RUN} P`, state: "creating" };
    const C = { key: "C-cancelled", date: addDays(today, 7), courtName: `OBS-OUT ${RUN} C`, state: "creating" };
    const P2 = { key: "P-replacement", date: P.newDate, courtName: P.courtName, state: "creating" };
    out.journal.push(H, P, C);
    save();

    await createHearing(firm, H.date, H.courtName);
    H.state = "open";
    await createHearing(firm, P.date, P.courtName);
    P.state = "open";
    await createHearing(firm, C.date, C.courtName);
    C.state = "open";
    step("firm UI: scheduled three HEARINGs H, P, C");
    const fresh = await readAll(firm, matter.id, "after-create", [H, P, C]);
    check("scheduled court dates show no outcome line", Object.values(fresh).every((r) => r.line === null && r.apiOutcome == null), fresh);

    await recordOutcome(firm, courtRow(firm, H.courtName, H.date), OUTCOME);
    H.state = "heard";
    step("firm UI: recorded a (long) outcome on H");

    await pick(firm, courtRow(firm, P.courtName, P.date), "Postpone");
    const pd = firm.getByTestId("postpone-dialog");
    await pd.getByLabel("New Date").fill(P.newDate);
    await pd.getByLabel("Reason").fill(POSTPONE_REASON);
    await pd.getByRole("button", { name: "Postpone" }).click();
    await pd.waitFor({ state: "hidden", timeout: 15000 });
    await waitStatus(courtRow(firm, P.courtName, P.date), "Postponed");
    P.state = "postponed";
    P2.state = "open";
    out.journal.push(P2);
    step(`firm UI: postponed P to ${P.newDate} with reason "${POSTPONE_REASON}"`);

    await cancelHearing(firm, courtRow(firm, C.courtName, C.date), CANCEL_REASON);
    C.state = "cancelled";
    step(`firm UI: cancelled C with reason "${CANCEL_REASON}"`);

    // Light-mode reading after a reload (the list as a fee earner lands on it).
    await openCourtTab(firm, matter.id);
    await courtRow(firm, H.courtName, H.date).waitFor({ timeout: 15000 });
    const light = await readAll(firm, matter.id, "light", [H, P, C, P2]);
    check("HEARD: line reads 'Outcome: <recorded outcome>'", light[H.key].status === "HEARD" && light[H.key].line?.text === `Outcome: ${OUTCOME}`, light[H.key]);
    check(
      `HEARD: typed line breaks kept and the long line wraps (white-space pre-line, more than ${OUTCOME_LINES} rendered lines)`,
      light[H.key].line?.whiteSpace === "pre-line" && light[H.key].line?.lines > OUTCOME_LINES,
      light[H.key].line
    );
    check("POSTPONED: stored text is 'Postponed: <reason>' (API)", light[P.key].apiOutcome === `Postponed: ${POSTPONE_REASON}`, light[P.key].apiOutcome);
    check("POSTPONED: line reads 'Postponement reason: <reason>' (no doubled 'Postponed:')", light[P.key].line?.text === `Postponement reason: ${POSTPONE_REASON}`, light[P.key].line);
    check("CANCELLED: line reads 'Cancellation reason: <reason>'", light[C.key].status === "CANCELLED" && light[C.key].line?.text === `Cancellation reason: ${CANCEL_REASON}`, light[C.key]);
    check("rescheduled replacement (SCHEDULED, no outcome) shows no line", light[P2.key].status === "SCHEDULED" && light[P2.key].line === null, light[P2.key]);
    await shot(firm, "light-court-dates-list");
    for (const f of [H, P, C]) await groupShot(firm, f.id, `light-${f.key}`);
    step("light: read and screenshotted the three outcome lines");

    // Dark mode.
    await setTheme(firm, "dark");
    await openCourtTab(firm, matter.id);
    await courtRow(firm, H.courtName, H.date).waitFor({ timeout: 15000 });
    const dark = await readAll(firm, matter.id, "dark", [H, P, C, P2]);
    check("dark: <html> has the dark class", (dark[H.key].line?.html || "").split(" ").includes("dark"), dark[H.key].line?.html);
    check("dark: lines carry the same text as light", [H, P, C].every((f) => dark[f.key].line?.text === light[f.key].line?.text), null);
    check("dark: line colours differ from light (dark: variants applied)", [H, P, C].every((f) => dark[f.key].line?.color !== light[f.key].line?.color && dark[f.key].line?.labelColor !== light[f.key].line?.labelColor), { light: light[H.key].line, dark: dark[H.key].line });
    await shot(firm, "dark-court-dates-list");
    for (const f of [H, P, C]) await groupShot(firm, f.id, `dark-${f.key}`);
    step("dark: read and screenshotted the three outcome lines");
    await setTheme(firm, "light");
    await openCourtTab(firm, matter.id);

    // Ride-along: the Reopen confirmation for a postponed original.
    await recordOutcome(firm, courtRow(firm, P.courtName, P.date), P_OUTCOME);
    P.state = "heard";
    const pHeard = await readAll(firm, matter.id, "P-heard", [P]);
    check("P after outcome: line reads 'Outcome: <outcome>'", pHeard[P.key].line?.text === `Outcome: ${P_OUTCOME}`, pHeard[P.key]);
    await pick(firm, courtRow(firm, P.courtName, P.date), "Reopen");
    const cf = firm.getByRole("alertdialog", { name: "Reopen Court Date" });
    await cf.waitFor();
    out.reopenConfirm = (await cf.innerText()).replace(/\s+/g, " ").trim();
    await shot(firm, "light-reopen-confirm-postponed");
    check("Reopen confirmation: 'goes back to Postponed, with its postponement note if it had one.'", out.reopenConfirm.includes("goes back to Postponed, with its postponement note if it had one."), out.reopenConfirm);
    await cf.getByRole("button", { name: "Reopen", exact: true }).click();
    await cf.waitFor({ state: "hidden", timeout: 15000 });
    await waitStatus(courtRow(firm, P.courtName, P.date), "Postponed");
    P.state = "postponed";
    // #1906 (on main since e1b6a9df1): the reopen restores the "Postponed: <reason>" note.
    const reopened = await readAll(firm, matter.id, "P-reopened", [P]);
    out.reopenedNote = reopened[P.key];
    check("P reopened: backend outcome is 'Postponed: <reason>' again (#1906)", reopened[P.key].status === "POSTPONED" && reopened[P.key].apiOutcome === `Postponed: ${POSTPONE_REASON}`, reopened[P.key]);
    check("P reopened: the row shows 'Postponement reason: <reason>'", reopened[P.key].line?.text === `Postponement reason: ${POSTPONE_REASON}`, reopened[P.key].line);
    await shot(firm, "light-after-reopen");
    await groupShot(firm, P.id, "light-P-after-reopen");
    step("firm UI: reopened P; the postponement reason is shown again");
    check("no console errors on the firm app", out.console.length === 0, out.console);
  } catch (e) {
    out.error = String(e && e.stack ? e.stack : e);
  } finally {
    for (const c of out.journal) {
      if (c.state === "cancelled" || c.state === "creating") continue;
      try {
        if (!firm) throw new Error("no firm session");
        await setTheme(firm, "light");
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
        if (s !== "Cancelled") await cancelHearing(firm, r, RESTORE_REASON);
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
