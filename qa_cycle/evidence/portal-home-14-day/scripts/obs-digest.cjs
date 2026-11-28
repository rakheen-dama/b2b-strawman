// Portal weekly digest: "Upcoming deadlines" lists only open hearings — a hearing already HEARD
// (portal COMPLETED) and a CANCELLED one are left out, even with future dates (this PR + D-130).
// OBS on a fresh E2E mock-auth stack (firm app :3001, backend :8081, IDP :8090, Mailpit :8026),
// real Chromium via the Playwright library.
//
// Fixtures (firm UI, Alice) on Website Redesign (Acme) → Court dates tab:
//   L  HEARING on SA-today +4  → left open                 → must be listed
//   H  HEARING on SA-today +6  → Record Outcome (Heard)    → must NOT be listed
//   C  HEARING on SA-today +7  → Cancel                    → must NOT be listed
// The digest's upcoming window is today..today+7 (PortalDigestScheduler.DIGEST_LOOKBACK_DAYS = 7,
// PortalDigestContentAssembler: upcomingTo = today + lookbackDays), so C sits at +7 — inside the
// window — so that only the CANCELLED rule, not the date window, can keep it out (a +8 row would be
// dropped by the window alone).
//
// Trigger: POST /internal/portal/digest/run-weekly?targetEmail=contact@acme.example.com with the
// e2e X-API-KEY (GAP-L-99). This internal call stands in for the Monday 08:00 cron; it delegates to
// the same PortalDigestScheduler.runWeeklyDigest. Fresh stack → digest_last_sent_at is null, so the
// BIWEEKLY skip window does not apply.
// Reading: the new Mailpit message to the contact — id, subject, HTML body, text body, and a
// screenshot of the message in the Mailpit UI.
// Non-UI calls: mock-IdP token POST (to look up the matter id), GET /api/matters, the internal
// digest trigger POST, Mailpit GETs. No SQL.
// Restore (finally): H reopened, then L and H cancelled through the firm UI; stack wiped afterwards.
const path = require("path");
const fs = require("fs");
const { execSync } = require("child_process");

const W = path.resolve(__dirname, "../../../..");
const { chromium } = require(path.join(W, "frontend/node_modules/@playwright/test"));
const APP = "http://localhost:3001";
const API = "http://localhost:8081";
const IDP = "http://localhost:8090";
const MAILPIT = "http://localhost:8026";
const ORG = "e2e-test-org";
const EMAIL = "contact@acme.example.com";
const API_KEY = "e2e-test-api-key"; // backend/src/main/resources/application-e2e.yml
const MATTER = "Website Redesign";
const OUT = path.resolve(__dirname, "..");
const RUN = Date.now().toString(36);
const OUTCOME = `FIRMONLY-OUTCOME heard early ${RUN}`;
const CANCEL_REASON = `FIRMONLY-CANCEL ${RUN}`;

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

const out = { startedAt: new Date().toISOString(), gitHead: execSync("git rev-parse HEAD", { cwd: W }).toString().trim(), run: RUN, journal: [], steps: [], console: [], checks: [], restore: {} };
const check = (name, ok, detail) => out.checks.push({ name, ok: !!ok, detail });
const step = (s) => out.steps.push(`${new Date().toISOString()} ${s}`);
const save = () => fs.writeFileSync(path.join(OUT, "obs-digest.json"), JSON.stringify(out, null, 2));
const shot = (page, name) => page.screenshot({ path: path.join(OUT, `obs-digest-${name}.png`), fullPage: true, animations: "disabled" });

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
const mails = async () => {
  const r = await fetch(`${MAILPIT}/api/v1/search?query=${encodeURIComponent(`to:${EMAIL}`)}`);
  return ((await r.json()).messages || []).map((m) => ({ id: m.ID, subject: m.Subject, created: m.Created }));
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
    out.todaySA = today;
    out.digestWindow = { from: today, to: addDays(today, 7), source: "DIGEST_LOOKBACK_DAYS = 7" };

    firm = await firmLogin(browser);
    await openCourtTab(firm, matter.id);
    const mk = (key, n) => ({ key, date: addDays(today, n), courtName: `OBS-DIGEST ${RUN} ${key}`, reference: `DG-${RUN}-${key}`, state: "creating" });
    const L = mk("L-open", 4);
    const H = mk("H-heard", 6);
    const C = mk("C-cancelled", 7);
    for (const f of [L, H, C]) {
      f.label = `Hearing — ${f.courtName}`;
      out.journal.push(f);
      save();
      await createHearing(firm, f.date, f.courtName, f.reference);
      f.state = "open";
      step(`firm UI: scheduled HEARING "${f.courtName}" on ${f.date}`);
    }
    await recordOutcome(firm, courtRow(firm, H.courtName, H.date), OUTCOME);
    H.state = "heard";
    step(`firm UI: recorded the outcome of H (${H.date}, a future date)`);
    await cancelHearing(firm, courtRow(firm, C.courtName, C.date));
    C.state = "cancelled";
    step(`firm UI: cancelled C (${C.date})`);
    out.firmStatuses = {
      L: await rowStatus(courtRow(firm, L.courtName, L.date)),
      H: await rowStatus(courtRow(firm, H.courtName, H.date)),
      C: await rowStatus(courtRow(firm, C.courtName, C.date)),
    };
    await shot(firm, "firm-court-dates");
    check("firm UI: L Scheduled, H Heard, C Cancelled", out.firmStatuses.L === "Scheduled" && out.firmStatuses.H === "Heard" && out.firmStatuses.C === "Cancelled", out.firmStatuses);
    await new Promise((r) => setTimeout(r, 3000)); // AFTER_COMMIT portal projection

    // ── Trigger the weekly digest for the contact (scheduler stand-in) ──
    const before = (await mails()).map((m) => m.id);
    const trig = await fetch(`${API}/internal/portal/digest/run-weekly?targetEmail=${encodeURIComponent(EMAIL)}`, { method: "POST", headers: { "X-API-KEY": API_KEY } });
    out.trigger = { url: `POST ${API}/internal/portal/digest/run-weekly?targetEmail=${EMAIL}`, status: trig.status, body: await trig.json().catch(() => null) };
    step(`internal trigger → ${trig.status} ${JSON.stringify(out.trigger.body)}`);
    check("digest run: 200, 1 digest sent, no errors", trig.status === 200 && out.trigger.body && out.trigger.body.digestsSent === 1 && out.trigger.body.errors.length === 0, out.trigger);

    let msg = null;
    for (let i = 0; i < 30 && !msg; i++) {
      msg = (await mails()).find((m) => !before.includes(m.id) && /Your weekly update/.test(m.subject));
      if (!msg) await new Promise((r) => setTimeout(r, 1000));
    }
    if (!msg) throw new Error("no digest email in Mailpit");
    const detail = await (await fetch(`${MAILPIT}/api/v1/message/${msg.id}`)).json();
    fs.writeFileSync(path.join(OUT, "raw", "digest-email.html"), detail.HTML || "");
    fs.writeFileSync(path.join(OUT, "raw", "digest-email.txt"), detail.Text || "");
    const html = detail.HTML || "";
    // Split on the section heading, not the bare words: the template's `<!-- Upcoming deadlines -->`
    // comment comes first (the run on 2026-11-28 split there and read an empty section — see
    // recheck-digest.cjs, which re-checked the stored email with this parser).
    const section = (html.split(">Upcoming deadlines</h3>")[1] || "").split("<!-- CTA -->")[0];
    const sectionText = section.replace(/<[^>]+>/g, " ").replace(/&mdash;/g, "—").replace(/\s+/g, " ").trim();
    out.mail = { id: msg.id, subject: msg.subject, created: msg.created, to: (detail.To || []).map((t) => t.Address), upcomingSectionText: sectionText };
    step(`Mailpit message ${msg.id} "${msg.subject}"`);
    const has = (f) => section.includes(f.courtName);
    check("email lists the open +4 hearing (L) with its date", has(L) && section.includes(L.date), sectionText);
    check("email does not list the HEARD +6 hearing (H)", !has(H), sectionText);
    check("email does not list the CANCELLED +7 hearing (C)", !has(C), sectionText);
    check("email carries no firm-only outcome or cancel text", !html.includes(OUTCOME) && !html.includes(CANCEL_REASON), null);
    check("email is addressed to the Acme contact", out.mail.to.includes(EMAIL), out.mail.to);

    const view = await browser.newPage({ viewport: { width: 1280, height: 1400 } });
    await view.goto(`${MAILPIT}/view/${msg.id}`, { waitUntil: "load" });
    await view.waitForTimeout(1500);
    await shot(view, "mailpit-message");
    check("no console errors on the firm app", !out.console.some((c) => c.startsWith("[firm")), out.console);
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
        if ((await rowStatus(r)) === "Heard") {
          await pick(firm, r, "Reopen");
          const cf = firm.getByRole("alertdialog", { name: "Reopen Court Date" });
          await cf.getByRole("button", { name: "Reopen", exact: true }).click();
          await cf.waitFor({ state: "hidden", timeout: 15000 });
          await waitStatus(r, "Scheduled");
        }
        await cancelHearing(firm, r);
        c.state = "cancelled";
        step(`restore: cancelled "${c.courtName}" (${c.date})`);
      } catch (e) {
        c.cleanupError = String(e).slice(0, 300);
        out.restoreError = `${out.restoreError || ""} ${c.courtName}: ${c.cleanupError}`.trim();
      }
      save();
    }
    out.restore.residue = out.journal.filter((c) => c.state === "cancelled").map((c) => ({ courtName: c.courtName, date: c.date, why: "CANCELLED is terminal in the firm UI; stack wiped with e2e-down after OBS" }));
    out.finishedAt = new Date().toISOString();
    out.allChecksPass = !out.error && !out.restoreError && out.checks.length > 0 && out.checks.every((c) => c.ok);
    save();
    await browser.close();
    process.exitCode = out.allChecksPass ? 0 : 1;
    console.log(JSON.stringify({ allChecksPass: out.allChecksPass, error: out.error, restoreError: out.restoreError, mail: out.mail, trigger: out.trigger, failed: out.checks.filter((c) => !c.ok).map((c) => c.name) }, null, 2));
  }
})();
