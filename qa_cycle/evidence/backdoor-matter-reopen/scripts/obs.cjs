// Closed-matter back-door reopen — OBS through the UI (real Chromium via the Playwright library) plus
// one curl for the refused API call. E2E mock-auth stack: firm app :3001, backend :8081, IDP :8090.
//
// Flow on the seeded "Website Redesign" matter (Acme):
//   1. Alice (owner) closes it through the matter header's Close Matter dialog (override if gates fail).
//      Readings: header shows Closed; Closure history lists one row, not reopened.
//   2. Bob (admin: PROJECT_MANAGEMENT, not owner) sends PATCH /api/matters/{id}/reopen with curl.
//      Expected: 400 ProblemDetail "Use the matter closure reopen"; matter still CLOSED; closure log
//      unchanged (read-only GETs); the UI still shows Closed after a reload.
//   3. Alice reopens through the Reopen Matter dialog with notes.
//      Readings: header shows Active; closure log row carries reopenedAt / reopenedByName / notes
//      (read-only GET); the matter Activity tab shows "Alice Owner reopened the matter".
// Restore: the matter ends ACTIVE, as seeded. The stack is wiped with e2e-down after OBS.
// No SQL. Non-UI calls: the one refused PATCH (curl) and read-only GETs.
const path = require("path");
const fs = require("fs");
const { execFileSync, execSync } = require("child_process");

const W = path.resolve(__dirname, "../../../..");
const { chromium } = require(path.join(W, "frontend/node_modules/@playwright/test"));
const APP = "http://localhost:3001";
const API = "http://localhost:8081";
const IDP = "http://localhost:8090";
const ORG = "e2e-test-org";
const MATTER = "Website Redesign";
const OUT = path.resolve(__dirname, "..");
const RUN = Date.now().toString(36);
const CLOSE_NOTES = `OBS close ${RUN}: work concluded.`;
const JUSTIFICATION = `OBS ${RUN}: owner override for the back-door reopen check.`;
const REOPEN_NOTES = `OBS ${RUN}: client produced further documents; matter resumes.`;
const REFUSAL_TITLE = "Use Reopen Matter";
const REFUSAL_DETAIL =
  "This matter is closed. Reopen it with Reopen Matter on the matter page, which needs the Close matter permission and records why it was reopened.";

const out = {
  startedAt: new Date().toISOString(),
  gitHead: execSync("git rev-parse HEAD", { cwd: W }).toString().trim(),
  run: RUN,
  steps: [],
  console: [],
  checks: [],
  readings: {},
  restore: {},
};
const check = (name, ok, detail) => out.checks.push({ name, ok: !!ok, detail });
const step = (s) => out.steps.push(`${new Date().toISOString()} ${s}`);
const save = () => fs.writeFileSync(path.join(OUT, "obs.json"), JSON.stringify(out, null, 2));
const shot = (page, name) =>
  page.screenshot({ path: path.join(OUT, `obs-${name}.png`), fullPage: true, animations: "disabled" });

async function token(userId, orgRole) {
  const r = await fetch(`${IDP}/token`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ userId, orgId: "org_e2e_test", orgSlug: ORG, orgRole }),
  });
  return (await r.json()).access_token;
}
const alice = () => token("user_e2e_alice", "org:owner");
async function get(p) {
  const r = await fetch(`${API}${p}`, { headers: { Authorization: `Bearer ${await alice()}` } });
  if (!r.ok) throw new Error(`GET ${p} -> ${r.status}`);
  return r.json();
}
const watch = (page, tag) => {
  page.on("console", (m) => m.type() === "error" && out.console.push(`[${tag}] ${m.text().slice(0, 300)}`));
  page.on("pageerror", (e) => out.console.push(`[${tag}] ${String(e).slice(0, 300)}`));
};
const header = (page) => page.getByTestId("header-lifecycle-actions");

async function main() {
  const matters = await get(`/api/matters?size=200`);
  const rows = Array.isArray(matters) ? matters : matters.content || [];
  const hit = rows.filter((m) => m.name === MATTER);
  if (hit.length !== 1) throw new Error(`expected one ${MATTER}, got ${hit.length}`);
  const matterId = hit[0].id;
  out.readings.matterId = matterId;
  out.readings.statusBefore = hit[0].status;
  check("fixture matter starts ACTIVE", hit[0].status === "ACTIVE", hit[0].status);
  const matterUrl = `${APP}/org/${ORG}/matters/${matterId}`;

  const browser = await chromium.launch();
  try {
    const ctx = await browser.newContext({ viewport: { width: 1440, height: 900 }, timezoneId: "Africa/Johannesburg" });
    const page = await ctx.newPage();
    watch(page, "firm");
    await page.goto(`${APP}/mock-login`, { waitUntil: "load" });
    await page.getByRole("button", { name: "Sign In", exact: true }).click();
    await page.waitForURL(/\/org\/.*\/dashboard/, { timeout: 60000 });
    step("Alice signed in via /mock-login");

    // ── 1. Close through the UI ───────────────────────────────────────────────
    await page.goto(matterUrl, { waitUntil: "load" });
    await page.getByTestId("close-matter-btn").click();
    const dialog = page.getByTestId("matter-closure-dialog");
    await dialog.getByTestId("matter-closure-report").waitFor({ timeout: 20000 });
    await shot(page, "1-closure-gate-report");
    await dialog.getByTestId("matter-closure-next-btn").click();
    const step2 = dialog.getByTestId("matter-closure-step-2");
    await step2.waitFor({ timeout: 10000 });
    await step2.getByTestId("matter-closure-notes-input").fill(CLOSE_NOTES);
    const toggle = step2.getByTestId("matter-closure-override-toggle");
    if (await toggle.count()) {
      await toggle.click();
      await step2.getByTestId("matter-closure-override-justification-input").fill(JUSTIFICATION);
      out.readings.closeUsedOverride = true;
      step("gates failing -> owner override toggled with justification");
    } else {
      out.readings.closeUsedOverride = false;
    }
    await shot(page, "2-closure-step-2");
    await step2.getByTestId("matter-closure-confirm-close-btn").click();
    await page.getByText("Matter closed").first().waitFor({ timeout: 30000 });
    await page.getByTestId("reopen-matter-btn").waitFor({ timeout: 15000 });
    await page.getByTestId("matter-closure-section").waitFor({ timeout: 15000 });
    await page.waitForLoadState("networkidle");
    await shot(page, "3-closed-with-closure-history");
    step("closed through the Close Matter dialog");
    const closedDetail = await get(`/api/matters/${matterId}`);
    const logAfterClose = await get(`/api/matters/${matterId}/closure/log`);
    out.readings.afterClose = { status: closedDetail.status, retentionEndsOn: closedDetail.retentionEndsOn, log: logAfterClose };
    check("UI close -> API status CLOSED", closedDetail.status === "CLOSED", closedDetail.status);
    check("closure log has one row, not reopened", logAfterClose.length === 1 && logAfterClose[0].reopenedAt === null, logAfterClose.length);

    // ── 2. The back door, as Bob (admin, PROJECT_MANAGEMENT, not owner) ──────
    const bob = await token("user_e2e_bob", "org:admin");
    const caps = await (
      await fetch(`${API}/api/me/capabilities`, { headers: { Authorization: `Bearer ${bob}` } })
    ).json().catch(() => null);
    out.readings.bobCapabilities = caps;
    const curlArgs = ["-s", "-w", "\nHTTP_STATUS:%{http_code}\n", "-X", "PATCH", `${API}/api/matters/${matterId}/reopen`, "-H", `Authorization: Bearer ${bob}`];
    const curlOut = execFileSync("curl", curlArgs).toString();
    const curlRedacted = `curl -s -X PATCH ${API}/api/matters/${matterId}/reopen -H 'Authorization: Bearer <Bob JWT from mock IDP, org:admin>'\n${curlOut}`;
    fs.writeFileSync(path.join(OUT, "curl-bob-patch-reopen.txt"), curlRedacted);
    const statusLine = (curlOut.match(/HTTP_STATUS:(\d+)/) || [])[1];
    const body = JSON.parse(curlOut.split("\nHTTP_STATUS:")[0]);
    out.readings.backdoor = { httpStatus: statusLine, body };
    check("PATCH reopen as Bob -> 400", statusLine === "400", statusLine);
    check("ProblemDetail title", body.title === REFUSAL_TITLE, body.title);
    check("ProblemDetail detail", body.detail === REFUSAL_DETAIL, body.detail);
    check("ProblemDetail status 400", body.status === 400, body.status);
    step(`Bob PATCH /reopen -> ${statusLine}`);

    const afterBackdoor = await get(`/api/matters/${matterId}`);
    const logAfterBackdoor = await get(`/api/matters/${matterId}/closure/log`);
    out.readings.afterBackdoor = { status: afterBackdoor.status, retentionEndsOn: afterBackdoor.retentionEndsOn, log: logAfterBackdoor };
    check("matter still CLOSED after the refused PATCH", afterBackdoor.status === "CLOSED", afterBackdoor.status);
    check("retentionEndsOn unchanged", afterBackdoor.retentionEndsOn === closedDetail.retentionEndsOn, afterBackdoor.retentionEndsOn);
    check(
      "closure log unchanged by the refused PATCH",
      JSON.stringify(logAfterBackdoor) === JSON.stringify(logAfterClose),
      logAfterBackdoor.map((l) => ({ id: l.id, reopenedAt: l.reopenedAt }))
    );
    await page.reload({ waitUntil: "load" });
    await page.getByTestId("reopen-matter-btn").waitFor({ timeout: 15000 });
    await page.getByTestId("matter-closure-section").waitFor({ timeout: 15000 });
    await page.waitForLoadState("networkidle");
    await shot(page, "4-still-closed-after-refused-patch");
    check("UI still offers Reopen Matter (matter still closed) after the refused PATCH", true, "reopen-matter-btn visible");

    // ── 3. Reopen through the closure panel ───────────────────────────────────
    await page.getByTestId("reopen-matter-btn").click();
    const rd = page.getByTestId("matter-reopen-dialog");
    await rd.waitFor({ timeout: 10000 });
    await rd.getByTestId("matter-reopen-notes-input").fill(REOPEN_NOTES);
    await shot(page, "5-reopen-dialog-with-notes");
    await rd.getByTestId("matter-reopen-confirm-btn").click();
    await page.getByText("Matter reopened").first().waitFor({ timeout: 30000 });
    await page.getByTestId("close-matter-btn").waitFor({ timeout: 15000 });
    await page.waitForLoadState("networkidle");
    await shot(page, "6-reopened-active");
    step("reopened through the Reopen Matter dialog");

    const reopened = await get(`/api/matters/${matterId}`);
    const logAfterReopen = await get(`/api/matters/${matterId}/closure/log`);
    out.readings.afterReopen = { status: reopened.status, retentionEndsOn: reopened.retentionEndsOn, log: logAfterReopen };
    const row = logAfterReopen[0] || {};
    check("matter ACTIVE after the closure reopen", reopened.status === "ACTIVE", reopened.status);
    check("closure log row stamped reopenedAt", !!row.reopenedAt, row.reopenedAt);
    check("closure log row reopenedByName = Alice Owner", row.reopenedByName === "Alice Owner", row.reopenedByName);
    check("closure log row reopenNotes = the notes entered", row.reopenNotes === REOPEN_NOTES, row.reopenNotes);

    await page.goto(`${matterUrl}?tab=activity`, { waitUntil: "load" });
    const reopenedLine = page.getByText("Alice Owner reopened the matter").first();
    await reopenedLine.waitFor({ timeout: 20000 });
    await page.waitForLoadState("networkidle");
    await shot(page, "7-activity-reopened-the-matter");
    check("Activity tab shows 'Alice Owner reopened the matter'", true, "visible");
    out.restore = { matterStatus: reopened.status, note: "fixture back to ACTIVE as seeded; stack wiped after OBS" };
  } finally {
    await browser.close();
  }
}

main()
  .catch((e) => {
    out.error = String(e && e.stack ? e.stack : e);
  })
  .finally(() => {
    out.finishedAt = new Date().toISOString();
    out.allChecksPass = !out.error && out.checks.length > 0 && out.checks.every((c) => c.ok);
    save();
    console.log(JSON.stringify({ allChecksPass: out.allChecksPass, checks: out.checks.length, failed: out.checks.filter((c) => !c.ok), error: out.error }, null, 2));
    process.exit(out.allChecksPass ? 0 : 1);
  });
