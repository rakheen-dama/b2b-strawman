// Portal home "Upcoming deadlines" card: "Next 14 days" must count 14 days (within=14d), and a
// hearing already HEARD must not count as upcoming even when its date is in the future.
// OBS through the UI (real Chromium via the Playwright library; never the founder's Playwright-MCP
// Chrome). E2E mock-auth stack: firm app :3001, backend :8081, IDP :8090, Mailpit :8026; the portal
// is this worktree's production build on :3002 (NEXT_PUBLIC_PORTAL_API_URL=http://localhost:8081).
// Modelled on PR #1903's OBS script (qa_cycle/evidence/court-outcome-correct/scripts/obs.cjs).
//
// Fixtures (firm UI, Alice) on Website Redesign (Acme) → Court dates tab:
//   X  HEARING on SA-today +10  → inside the 14-day window: the card counts it.
//   Y  HEARING on SA-today +40  → outside 14 days, inside the 60-day default: the card must NOT
//                                 count it (it did before the fix).
//   Z  HEARING on SA-today +12  → Record Outcome (HEARD, portal COMPLETED): the card must stop
//                                 counting it although its date is in the future.
// Readings: the home card number (UI), the card's own GET (URL + body), and the Diary dates page
// (UI rows + the page's own GET). Expected card = rows from the Diary dates page with a date up to
// today+14 that are not Completed/Cancelled. Read-only GET /portal/deadlines (no `within`) records
// what the old card would have shown.
// Restore (finally): every fixture is cancelled through the firm UI (Z reopened first). CANCELLED is
// terminal, so the rows are residue; the stack is wiped (e2e-down) after OBS. No SQL.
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
const OUTCOME = `FIRMONLY-OUTCOME heard early ${RUN}`;
const CANCEL_REASON = `FIRMONLY-CANCEL obs restore ${RUN}`;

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

const out = { startedAt: new Date().toISOString(), gitHead: execSync("git rev-parse HEAD", { cwd: W }).toString().trim(), run: RUN, journal: [], steps: [], console: [], checks: [], readings: [], restore: {}, deferred: [] };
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
async function portalStatus(jwt, qs) {
  const r = await fetch(`${API}/portal/deadlines${qs}`, { headers: { Authorization: `Bearer ${jwt}` } });
  return { status: r.status, body: await r.json().catch(() => null) };
}
const keyOf = (d) => `${d.sourceEntity}-${d.id}`;
const upcoming = (d) => d.status !== "COMPLETED" && d.status !== "CANCELLED";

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

/** Portal home: the Upcoming deadlines card number and the card's own GET. */
async function homeCard(portal, tag) {
  const resP = portal.waitForResponse(isDeadlinesGet, { timeout: 30000 });
  await portal.goto(`${PORTAL}/home`, { waitUntil: "load" });
  const res = await resP;
  const tile = portal.locator("a", { hasText: "Upcoming deadlines" });
  await tile.waitFor({ timeout: 20000 });
  const num = tile.locator("p.font-mono");
  await portal.waitForFunction((el) => el && el.textContent !== "--", await num.elementHandle(), { timeout: 20000 });
  const count = (await num.innerText()).trim();
  const caption = (await tile.innerText()).replace(/\s+/g, " ").trim();
  const api = await res.json();
  await shot(portal, `home-${tag}`);
  const reading = { tag, page: "home", requestUrl: res.url(), httpStatus: res.status(), cardCount: count, cardText: caption, api: api.map((d) => ({ key: keyOf(d), dueDate: d.dueDate, status: d.status, label: d.label })) };
  out.readings.push(reading);
  save();
  return { ...reading, rawApi: api };
}

/** Portal Diary dates page (default view): rendered rows + the page's own GET. */
async function diaryDates(portal, tag) {
  const resP = portal.waitForResponse(isDeadlinesGet, { timeout: 30000 });
  await portal.goto(`${PORTAL}/deadlines`, { waitUntil: "load" });
  await portal.getByRole("heading", { level: 1, name: "Diary dates" }).waitFor();
  const res = await resP;
  const api = await res.json();
  if (api.length > 0) await portal.locator('[data-testid^="deadline-row-"]').first().waitFor({ timeout: 20000 });
  else await portal.getByTestId("deadline-list-empty").waitFor({ timeout: 20000 });
  const rows = await portal.locator('[data-testid^="deadline-row-"]').evaluateAll((els) =>
    els.map((e) => ({ testid: e.getAttribute("data-testid"), text: e.innerText.replace(/\s+/g, " ").trim() })),
  );
  await shot(portal, `diary-${tag}`);
  const reading = { tag, page: "deadlines", requestUrl: res.url(), api: api.map((d) => ({ key: keyOf(d), dueDate: d.dueDate, status: d.status, label: d.label })), rows };
  out.readings.push(reading);
  check(`${tag}: Diary dates rendered row ids = its API row ids (${api.length})`, JSON.stringify(rows.map((x) => x.testid)) === JSON.stringify(api.map((d) => `deadline-row-${keyOf(d)}`)), null);
  save();
  return { ...reading, rawApi: api };
}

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

/** Card = Diary-dates rows up to today+14 that are not Completed/Cancelled (same SA today). */
function expectedCard(diary, today) {
  const end = addDays(today, 14);
  return diary.rawApi.filter((d) => d.dueDate >= today && d.dueDate <= end && upcoming(d)).length;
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

    // ── Baseline ──
    const h0 = await homeCard(portal, "0-baseline");
    const d0 = await diaryDates(portal, "0-baseline");
    check("card GET is /portal/deadlines?within=14d and returns 200", new URL(h0.requestUrl).search === "?within=14d" && h0.httpStatus === 200, h0.requestUrl);
    check("card caption reads Next 14 days", h0.cardText.includes("Next 14 days"), h0.cardText);
    check("baseline: card = Diary-dates rows up to today+14, not Completed/Cancelled", Number(h0.cardCount) === expectedCard(d0, today), { card: h0.cardCount, expected: expectedCard(d0, today) });
    check("baseline: the card GET returns nothing past today+14", h0.rawApi.every((d) => d.dueDate <= addDays(today, 14)), h0.api);

    firm = await firmLogin(browser);
    await openCourtTab(firm, matter.id);
    const mk = (key, n) => ({ key, date: addDays(today, n), courtName: `OBS-14D ${RUN} ${key}`, reference: `P14-${RUN}-${key}`, state: "creating" });
    const X = mk("X", 10);
    const Y = mk("Y", 40);
    const Z = mk("Z", 12);
    for (const f of [X, Y, Z]) {
      f.label = `Hearing — ${f.courtName}`;
      out.journal.push(f);
      save();
      await createHearing(firm, f.date, f.courtName, f.reference);
      f.state = "open";
      step(`firm UI: scheduled HEARING "${f.courtName}" on ${f.date}`);
    }
    const live = await waitPortal(jwt, (rs) => [X, Y, Z].every((f) => rs.some((d) => d.label === f.label)));
    for (const f of [X, Y, Z]) f.portalId = (live.find((d) => d.label === f.label) || {}).id;
    check("X, Y, Z all on the portal (60-day default view)", [X, Y, Z].every((f) => !!f.portalId), [X, Y, Z].map((f) => f.portalId));

    // ── After creating X (+10), Y (+40), Z (+12) ──
    const h1 = await homeCard(portal, "1-after-create");
    const d1 = await diaryDates(portal, "1-after-create");
    const old1 = (await portalDeadlines(jwt)).filter((d) => d.status !== "CANCELLED").length;
    out.oldCardWouldRead1 = old1;
    check("after create: card went up by 2 (X +10 and Z +12), not 3 (Y +40 is outside 14 days)", Number(h1.cardCount) === Number(h0.cardCount) + 2, { before: h0.cardCount, after: h1.cardCount });
    check("after create: card = Diary-dates rows up to today+14, not Completed/Cancelled", Number(h1.cardCount) === expectedCard(d1, today), { card: h1.cardCount, expected: expectedCard(d1, today) });
    check("after create: card GET has X and Z, not Y", h1.rawApi.some((d) => d.id === X.portalId) && h1.rawApi.some((d) => d.id === Z.portalId) && !h1.rawApi.some((d) => d.id === Y.portalId), h1.api);
    check("after create: Diary dates (60-day view) still lists Y at +40", d1.rows.some((r) => r.testid === `deadline-row-COURT_DATE-${Y.portalId}`), null);
    check("after create: the old 60-day count (what the card used to show) is larger than the card", old1 > Number(h1.cardCount), { old: old1, card: h1.cardCount });

    // ── Record a HEARD outcome on Z (+12, a future date) ──
    await openCourtTab(firm, matter.id);
    await recordOutcome(firm, courtRow(firm, Z.courtName, Z.date), OUTCOME);
    Z.state = "heard";
    step(`firm UI: recorded the outcome of Z (${Z.date}, a future date)`);
    await shot(firm, "firm-Z-heard");
    await waitPortal(jwt, (rs) => rs.some((d) => d.id === Z.portalId && d.status === "COMPLETED"), "?status=COMPLETED");
    const h2 = await homeCard(portal, "2-after-Z-heard");
    const d2 = await diaryDates(portal, "2-after-Z-heard");
    const zRow = d2.rows.find((r) => r.testid === `deadline-row-COURT_DATE-${Z.portalId}`);
    check("Z heard: Diary dates still lists Z, marked Completed", !!zRow && zRow.text.includes("Completed"), zRow);
    check("Z heard: the card GET still returns Z (COMPLETED) — the card filters it", h2.rawApi.some((d) => d.id === Z.portalId && d.status === "COMPLETED"), h2.api);
    check("Z heard: card went down by 1 (Z no longer upcoming)", Number(h2.cardCount) === Number(h1.cardCount) - 1, { before: h1.cardCount, after: h2.cardCount });
    check("Z heard: card = Diary-dates rows up to today+14, not Completed/Cancelled", Number(h2.cardCount) === expectedCard(d2, today), { card: h2.cardCount, expected: expectedCard(d2, today) });

    // ── Contract checks (read-only GETs) ──
    const bad = await portalStatus(jwt, "?within=0d");
    const both = await portalStatus(jwt, `?within=14d&to=${addDays(today, 30)}`);
    out.contract = { bad, both };
    check("GET ?within=0d → 400 ProblemDetail", bad.status === 400 && bad.body && bad.body.title === "Invalid window", bad);
    check("GET ?within=14d&to=… → 400 ProblemDetail", both.status === 400 && both.body && both.body.detail === "Send either within or to, not both", both);

    check("no firm-only outcome text in any portal reading", out.readings.every((r) => !JSON.stringify(r).includes(OUTCOME)), null);
    check("no console errors on the portal", !out.console.some((c) => c.startsWith("[portal")), out.console.filter((c) => c.startsWith("[portal")));
    check("no console errors on the firm app", !out.console.some((c) => c.startsWith("[firm")), out.console.filter((c) => c.startsWith("[firm")));
  } catch (e) {
    out.error = String(e && e.stack ? e.stack : e);
  } finally {
    // Restore through the firm UI: every fixture is cancelled (HEARD ones reopened first).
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
          await waitStatus(r, "Scheduled");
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
    out.restore.residue = out.journal.filter((c) => c.state === "cancelled").map((c) => ({ courtName: c.courtName, date: c.date, portalId: c.portalId, why: "CANCELLED is terminal in the firm UI; stack wiped with e2e-down after OBS" }));
    out.finishedAt = new Date().toISOString();
    out.allChecksPass = !out.error && !out.restoreError && out.checks.length > 0 && out.checks.every((c) => c.ok);
    save();
    await browser.close();
    process.exitCode = out.allChecksPass ? 0 : 1;
    console.log(JSON.stringify({ allChecksPass: out.allChecksPass, error: out.error, restoreError: out.restoreError, checks: out.checks.length, failed: out.checks.filter((c) => !c.ok).map((c) => c.name) }, null, 2));
  }
})();
