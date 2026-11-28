// D-130 portal keeps a cancelled court date visible, marked Cancelled — OBS through the UI (real
// Chromium via the Playwright library; never the founder's Playwright-MCP Chrome). E2E mock-auth
// stack: firm app :3001, backend :8081, IDP :8090, Mailpit :8026; the portal is this worktree's
// production build on :3002 (NEXT_PUBLIC_PORTAL_API_URL=http://localhost:8081). Adapted from PR
// #1898's OBS script (qa_cycle/evidence/portal-overdue-filter/scripts/obs.cjs).
//
// Fixtures (firm UI, Alice) on Website Redesign (Acme) → Court dates tab, each with firm-only judge
// and description text and journalled as it is created:
//   future-cancelled  HEARING on SA-today +10, then Cancel (firm-only reason)   → portal CANCELLED
//   past-cancelled    HEARING on SA-today −4,  then Cancel (firm-only reason)   → portal CANCELLED
//   control           HEARING on SA-today +3, left live                         → portal DUE_SOON
// Readings (portal, Africa/Johannesburg): Diary dates with the Status filter on Cancelled, All
// statuses, Due soon, Upcoming and Overdue, picked in the UI; the detail panel of each cancelled
// row; the home "Upcoming deadlines" card. Rows are compared by id (deadline-row-COURT_DATE-<id>),
// not only by count.
// Restore (finally): the control is cancelled through the UI. A CANCELLED court date is terminal (no
// firm-UI action), so the three cancelled rows are residue; the stack is wiped (e2e-down) after OBS.
// No SQL; the only non-UI calls are read-only (GET /api/matters, Mailpit, GET /portal/deadlines).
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
const REASON = `FIRMONLY-REASON client settled privately ${RUN}`;
const FIRM_ONLY = [JUDGE, DESCRIPTION, REASON];
const FIXTURES = [
  { key: "future-cancelled", offset: 10, cancel: true },
  { key: "past-cancelled", offset: -4, cancel: true },
  { key: "control", offset: 3, cancel: false },
];
const FILTERS = [
  { value: "CANCELLED", label: "Cancelled" },
  { value: "ALL", label: "All statuses" },
  { value: "DUE_SOON", label: "Due soon" },
  { value: "UPCOMING", label: "Upcoming" },
  { value: "OVERDUE", label: "Overdue" },
];

const esc = (t) => t.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
const courtRow = (page, name) =>
  page.getByTestId("court-date-list").locator("tr").filter({ has: page.locator("td", { hasText: new RegExp(`^${esc(name)}$`) }) });
const dateIn = (zone, at) =>
  new Intl.DateTimeFormat("en-CA", { timeZone: zone, year: "numeric", month: "2-digit", day: "2-digit" }).format(at);
const addDays = (iso, n) => {
  const [y, m, d] = iso.split("-").map(Number);
  return new Date(Date.UTC(y, m - 1, d + n)).toISOString().slice(0, 10);
};

const out = { startedAt: new Date().toISOString(), gitHead: execSync("git rev-parse HEAD", { cwd: W }).toString().trim(), run: RUN, journal: [], steps: [], console: [], checks: [], readings: [], panels: {}, home: {}, restore: {}, deferred: [] };
const check = (name, ok, detail) => out.checks.push({ name, ok: !!ok, detail });
const step = (s) => out.steps.push(`${new Date().toISOString()} ${s}`);
const save = () => fs.writeFileSync(path.join(OUT, "obs.json"), JSON.stringify(out, null, 2));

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

// Reads the rendered list after a /portal/deadlines response: rows (testid, tone, text) or the empty state.
async function readList(page, res, filter) {
  const api = await res.json();
  if (api.length > 0) await page.locator('[data-testid^="deadline-row-"]').first().waitFor({ timeout: 20000 });
  else await page.getByTestId("deadline-list-empty").waitFor({ timeout: 20000 });
  const rows = await page.locator('[data-testid^="deadline-row-"]').evaluateAll((els) =>
    els.map((e) => ({ testid: e.getAttribute("data-testid"), tone: e.getAttribute("data-tone"), text: e.innerText.replace(/\s+/g, " ").trim() })),
  );
  const empty = await page.getByTestId("deadline-list-empty").isVisible().catch(() => false);
  const tag = `portal-deadlines-${filter.value.toLowerCase()}`;
  await page.screenshot({ path: path.join(OUT, `obs-${tag}.png`), fullPage: true, animations: "disabled" });
  return { tag, filter: filter.value, requestUrl: res.url(), status: res.status(), api, rows, empty };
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
  await courtRow(firm, courtName).waitFor({ timeout: 15000 });
}

async function cancelHearing(firm, courtName) {
  const row = courtRow(firm, courtName);
  await row.getByRole("button", { name: "Actions" }).click();
  await firm.getByRole("menuitem", { name: "Cancel" }).click();
  const dlg = firm.getByTestId("cancel-court-date-dialog");
  await dlg.getByLabel("Reason").fill(REASON);
  await dlg.getByRole("button", { name: "Cancel Court Date" }).click();
  await dlg.waitFor({ state: "hidden", timeout: 15000 });
}

async function readPanel(page, row, key) {
  await page.getByTestId(`deadline-row-COURT_DATE-${row.id}`).click();
  const panel = page.getByRole("dialog", { name: row.label });
  await panel.waitFor({ timeout: 15000 });
  const text = (await panel.innerText()).replace(/\s+/g, " ").trim();
  await page.screenshot({ path: path.join(OUT, `obs-panel-${key}.png`), fullPage: true, animations: "disabled" });
  await panel.getByRole("button", { name: "Close panel" }).click();
  await page.getByTestId("deadline-detail-panel").and(page.locator('[data-state="closed"]')).waitFor({ timeout: 10000 });
  return text;
}

(async () => {
  const browser = await chromium.launch();
  let firm = null;
  let jwt = null;
  let matter = null;
  const originals = {};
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
    for (const f of FILTERS) originals[f.value] = (await portalDeadlines(jwt, f.value === "ALL" ? "" : `?status=${f.value}`)).map(keyOf).sort();
    out.restore.originals = originals;
    save();

    firm = await firmLogin(browser);
    await openCourtTab(firm, matter.id);
    for (const fx of FIXTURES) {
      const date = addDays(today, fx.offset);
      const courtName = `OBS-D130 ${RUN} ${fx.key}`;
      const reference = `D130-${RUN}-${fx.key}`;
      const entry = { ...fx, date, courtName, reference, label: `Hearing — ${courtName}`, state: "creating" };
      out.journal.push(entry);
      save();
      await createHearing(firm, date, courtName, reference);
      entry.state = "created";
      step(`firm UI: scheduled HEARING "${courtName}" on ${date} (${fx.offset}) with firm-only judge + description`);
      if (fx.cancel) {
        await cancelHearing(firm, courtName);
        entry.state = "cancelled";
        step(`firm UI: cancelled "${courtName}" with a firm-only reason`);
      }
      save();
    }
    const fx = Object.fromEntries(out.journal.map((j) => [j.key, j]));

    // Wait for the AFTER_COMMIT portal projection (read-only polling with an explicit from).
    let projected = [];
    for (let i = 0; i < 30; i++) {
      projected = (await portalDeadlines(jwt, `?from=${addDays(today, -10)}`)).filter((d) => d.label.includes(RUN));
      if (projected.length === 3) break;
      await new Promise((r) => setTimeout(r, 1000));
    }
    out.projected = projected;
    const row = Object.fromEntries(FIXTURES.map((f) => [f.key, projected.find((d) => d.label === fx[f.key].label)]));
    for (const k of Object.keys(row)) if (row[k]) fx[k].portalId = row[k].id;
    save();
    for (const k of ["future-cancelled", "past-cancelled"]) {
      const r = row[k];
      check(`${k}: portal row kept (id ${r && r.id}), status CANCELLED, label/description sanitised`, !!r && r.status === "CANCELLED" && r.label === fx[k].label && r.descriptionSanitised === fx[k].reference && r.dueDate === fx[k].date && FIRM_ONLY.every((s) => !JSON.stringify(r).includes(s)), r);
    }
    check("control: portal row live, status DUE_SOON", !!row.control && row.control.status === "DUE_SOON", row.control);

    // Portal UI: Diary dates, pick each Status filter.
    const firstP = portal.waitForResponse(isDeadlinesGet, { timeout: 30000 });
    await portal.goto(`${PORTAL}/deadlines`, { waitUntil: "load" });
    await portal.getByRole("heading", { level: 1, name: "Diary dates" }).waitFor();
    out.initialRequest = (await firstP).url();
    const select = portal.locator("#deadline-status-filter");
    let current = "ALL";
    for (const f of FILTERS) {
      if (f.value === current) {
        await select.selectOption("COMPLETED");
        await portal.waitForResponse(isDeadlinesGet, { timeout: 30000 });
      }
      const resP = portal.waitForResponse(isDeadlinesGet, { timeout: 30000 });
      await select.selectOption({ label: f.label });
      const res = await resP;
      current = f.value;
      const reading = await readList(portal, res, f);
      out.readings.push(reading);
      if (f.value === "CANCELLED") {
        for (const k of ["future-cancelled", "past-cancelled"]) if (row[k]) out.panels[k] = await readPanel(portal, row[k], k);
      }
      save();
    }

    const R = Object.fromEntries(out.readings.map((r) => [r.filter, r]));
    const ui = (r, k) => row[k] && r.rows.find((x) => x.testid === `deadline-row-COURT_DATE-${row[k].id}`);
    const api = (r, k) => row[k] && r.api.find((d) => d.id === row[k].id);
    for (const r of out.readings) {
      const q = new URL(r.requestUrl).searchParams;
      const want = r.filter === "ALL" ? null : r.filter;
      check(`${r.tag}: request carries status=${want ?? "(none)"} and no from/to`, r.status === 200 && !q.has("from") && !q.has("to") && q.get("status") === want, r.requestUrl);
      check(`${r.tag}: rendered row ids = API row ids (${r.api.length})`, JSON.stringify(r.rows.map((x) => x.testid)) === JSON.stringify(r.api.map((d) => `deadline-row-${keyOf(d)}`)) && (r.api.length > 0 || r.empty), { rows: r.rows.map((x) => x.testid), api: r.api.map(keyOf) });
    }
    for (const k of ["future-cancelled", "past-cancelled"]) {
      const u = ui(R.CANCELLED, k);
      check(`Cancelled filter lists ${k} (${fx[k].date}) with the Cancelled badge, grey date`, !!u && api(R.CANCELLED, k).status === "CANCELLED" && u.text.includes("Cancelled") && !u.text.includes("CANCELLED") && u.tone === "grey", u);
      const p = out.panels[k] || "";
      check(`detail panel of ${k}: label, date, Cancelled, court reference; no judge, description or cancel reason`, p.includes(fx[k].label) && p.includes("Cancelled") && p.includes(fx[k].reference) && p.includes("From: Court date") && FIRM_ONLY.every((s) => !p.includes(s)), p);
    }
    const allFuture = ui(R.ALL, "future-cancelled");
    check(`All statuses: the future cancelled hearing (${fx["future-cancelled"].date}) shows as Cancelled, not upcoming`, !!allFuture && api(R.ALL, "future-cancelled").status === "CANCELLED" && allFuture.text.includes("Cancelled") && !allFuture.text.includes("Upcoming") && allFuture.tone === "grey", allFuture);
    check("All statuses: the past cancelled hearing is outside today..+60 and not listed", !api(R.ALL, "past-cancelled"), R.ALL.api.map(keyOf));
    check("All statuses: the live control is listed as Due soon", !!ui(R.ALL, "control") && ui(R.ALL, "control").text.includes("Due soon"), ui(R.ALL, "control"));
    check("Due soon: lists the control, neither cancelled hearing", !!ui(R.DUE_SOON, "control") && !api(R.DUE_SOON, "future-cancelled") && !api(R.DUE_SOON, "past-cancelled"), R.DUE_SOON.api.map(keyOf));
    check("Upcoming: neither cancelled hearing (the +10 one would read UPCOMING if derived)", !api(R.UPCOMING, "future-cancelled") && !api(R.UPCOMING, "past-cancelled"), R.UPCOMING.api.map(keyOf));
    check("Overdue: neither cancelled hearing (the −4 one would read OVERDUE if derived)", !api(R.OVERDUE, "future-cancelled") && !api(R.OVERDUE, "past-cancelled"), R.OVERDUE.api.map(keyOf));

    // Home: the "Upcoming deadlines" card counts the rows its request returns, minus CANCELLED.
    const homeP = portal.waitForResponse(isDeadlinesGet, { timeout: 30000 });
    await portal.goto(`${PORTAL}/home`, { waitUntil: "load" });
    const homeRes = await homeP;
    const homeApi = await homeRes.json();
    const card = portal.getByText("Upcoming deadlines", { exact: true }).locator("xpath=ancestor::a[1]");
    const countEl = card.locator("p.font-mono");
    await countEl.filter({ hasNotText: "--" }).waitFor({ timeout: 20000 });
    const shown = (await countEl.innerText()).trim();
    await portal.screenshot({ path: path.join(OUT, "obs-portal-home.png"), fullPage: true, animations: "disabled" });
    const live = homeApi.filter((d) => d.status !== "CANCELLED");
    out.home = { requestUrl: homeRes.url(), apiIds: homeApi.map(keyOf), liveIds: live.map(keyOf), cancelledIds: homeApi.filter((d) => d.status === "CANCELLED").map(keyOf), shown };
    check("home card: its response includes the future cancelled hearing, and the card does not count it", homeApi.some((d) => d.id === (row["future-cancelled"] || {}).id) && shown === String(live.length) && live.some((d) => d.id === (row.control || {}).id), out.home);
    check("no console errors on the portal", !out.console.some((c) => c.startsWith("[portal")), out.console.filter((c) => c.startsWith("[portal")));
    out.deferred.push({ item: "weekly digest 'Upcoming deadlines' excludes a cancelled hearing", reason: "the digest is sent by a weekly scheduler; no firm or portal UI action triggers it. Covered by DeadlinePortalSyncIntegrationTest.theDigestDoesNotListACancelledHearingAsUpcoming (real assembler, real rows from a firm-service cancel)." });
  } catch (e) {
    out.error = String(e && e.stack ? e.stack : e);
  } finally {
    // The control is restored through the UI; cancelled rows are terminal residue (stack wiped after).
    for (const c of out.journal) {
      if (c.state === "cancelled") continue;
      try {
        if (!firm) throw new Error("no firm session");
        await openCourtTab(firm, matter.id);
        const r = courtRow(firm, c.courtName);
        await r.first().waitFor({ timeout: 15000 }).catch(() => {});
        if ((await r.count()) === 0) {
          c.state = c.state === "creating" ? "never-created" : "missing";
          continue;
        }
        await cancelHearing(firm, c.courtName);
        c.state = "cancelled";
        c.restoredByCancel = true;
        step(`restore: cancelled "${c.courtName}"`);
      } catch (e) {
        c.cleanupError = String(e).slice(0, 300);
        out.restoreError = `${out.restoreError || ""} ${c.courtName}: ${c.cleanupError}`.trim();
      }
      save();
    }
    try {
      out.restore.residue = out.journal.filter((c) => c.state === "cancelled").map((c) => ({ courtName: c.courtName, date: c.date, portalId: c.portalId, why: "CANCELLED is terminal in the firm UI; the portal keeps it (D-130); stack wiped with e2e-down after OBS" }));
      if (jwt && originals.ALL) {
        const residue = out.restore.residue.map((c) => `COURT_DATE-${c.portalId}`);
        let after = {};
        let ok = false;
        for (let i = 0; i < 20 && !ok; i++) {
          after = {};
          for (const f of FILTERS) after[f.value] = (await portalDeadlines(jwt, f.value === "ALL" ? "" : `?status=${f.value}`)).map(keyOf);
          ok = FILTERS.every((f) => JSON.stringify(after[f.value].filter((k) => !residue.includes(k)).sort()) === JSON.stringify(originals[f.value]));
          if (!ok) await new Promise((r) => setTimeout(r, 1000));
        }
        out.restore.after = after;
        check(`restore: every filter is back to its originals, except the ${residue.length} CANCELLED residue row(s)`, ok && !out.journal.some((c) => c.state !== "cancelled"), { originals, after, residue });
      } else check("restore: originals captured", false, "sign-in failed before originals were read");
    } catch (e) {
      out.restoreError = `${out.restoreError || ""} ${String(e).slice(0, 300)}`.trim();
    }
    out.finishedAt = new Date().toISOString();
    out.allChecksPass = !out.error && !out.restoreError && out.checks.length > 0 && out.checks.every((c) => c.ok);
    save();
    await browser.close();
    process.exitCode = out.allChecksPass ? 0 : 1;
    console.log(JSON.stringify({ allChecksPass: out.allChecksPass, error: out.error, restoreError: out.restoreError, checks: out.checks.length, failed: out.checks.filter((c) => !c.ok).map((c) => c.name), deferred: out.deferred }, null, 2));
  }
})();
