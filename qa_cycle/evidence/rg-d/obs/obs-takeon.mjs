// RG-d OBS, part T: run right after `pnpm test:e2e:take-on` passed on a fresh stack built from this
// worktree. That suite takes a firm on through the UI into account G ("Take-on Trust Banking
// Account", opened two years back) with the cutover C = the last day of the month two months back,
// and G's taken-on position carries open unidentified deposits. Read-only here: the browser shows
//   T1  all accounts, the month before C's month: G "Before take-on: … do not include it." (pack text)
//   T2  all accounts, C's month (C is its last day): G "… include only its take-on balances at C." (drafted)
//   T3  G's close dialog: the unidentified-deposit blocker "…, or pay them to the Fund when section 87(4) allows."
// The dialog is dismissed without closing; `finally` checks G is still open and closes the browser.
//
//   node qa_cycle/evidence/rg-d/obs/obs-takeon.mjs      (exit 1 on any failed check)
import fs from "node:fs";
import path from "node:path";
import { BASE, DIR, check, chromium, expect, monthBack, note, ok, openLog, session, shot, summary, today } from "./lib.mjs";

const OUT = path.join(DIR, "takeon");
fs.mkdirSync(OUT, { recursive: true });
openLog("obs-takeon.txt");
const C = monthBack(2);
const before = monthBack(3);
const G_NAME = "Take-on Trust Banking Account";
note(`RG-d OBS part T ${new Date().toISOString()} — today ${today}; cutover month ${C.name} (C = ${C.end}); before it ${before.name}`);

const G = (await ok("alice", "GET", "/api/trust-accounts")).find((a) => a.accountName === G_NAME);
if (!G) throw new Error(`no account "${G_NAME}": run test:e2e:take-on on this stack first`);
note(`G = ${G.id} cutover ${G.takeOnCutoverDate ?? "(not in the list response)"} status ${G.status}`);

const BEFORE = "Before take-on: this account's records for this month are in the firm's previous system. The totals below do not include it.";
const AT = `Before take-on: this account's records for this month are in the firm's previous system. The totals below include only its take-on balances at ${C.endLong}.`;

const browser = await chromium.launch();
const contexts = [];
let exitCode = 1;
try {
  const ctx = await session(browser, "alice");
  contexts.push(ctx);
  const page = await ctx.newPage();

  for (const [id, m, text, file] of [
    ["T1", before, BEFORE, "01-all-accounts-before-take-on.png"],
    ["T2", C, AT, "02-all-accounts-take-on-month.png"],
  ]) {
    await check(id, `All accounts, ${m.name}: G's line reads "${text}"`, async () => {
      await page.goto(`${BASE}/trust-accounting/reconciliation/all-accounts?periodEnd=${m.end}`);
      await expect(page.getByTestId("firm-creditor-list-page")).toBeVisible({ timeout: 30_000 });
      const row = page.getByTestId(`firm-creditor-account-${G.id}`);
      await expect(row).toContainText(text, { timeout: 30_000 });
      await expect(row).not.toContainText("reconciliation for the month is not complete");
      await shot(page, OUT, file);
      return (await row.innerText()).replace(/\s+/g, " ").trim();
    });
  }

  await check("T3", "G's close dialog: the unidentified-deposit blocker says \"when section 87(4) allows\", not \"first\"", async () => {
    await page.goto(`${BASE}/settings/fees?tab=trust-accounting`);
    await page.getByTestId(`close-trust-account-${G.id}`).click();
    const dialog = page.getByTestId("close-trust-account-dialog");
    await expect(dialog).toContainText(G.accountName, { timeout: 30_000 });
    const blockers = dialog.getByTestId("close-blockers");
    await expect(blockers).toBeVisible({ timeout: 30_000 });
    const line = blockers.locator("li").filter({ hasText: /unidentified deposits?\b.*totalling/ });
    await expect(line).toHaveCount(1);
    const t = (await line.innerText()).replace(/\s+/g, " ").trim();
    if (!/still open\. Allocate (them, or pay them|it, or pay it) to the Fund when section 87\(4\) allows\.$/.test(t)) throw new Error(`blocker: ${t}`);
    if (/first\./.test(t)) throw new Error(`still says "first": ${t}`);
    await expect(dialog.getByTestId("close-reminder-final-month")).toHaveCount(0);
    await expect(dialog.getByTestId("close-reminder-bank")).toHaveCount(0);
    await shot(page, OUT, "03-close-dialog-unidentified-blocker.png");
    await page.keyboard.press("Escape");
    await expect(dialog).toBeHidden({ timeout: 15_000 });
    return t;
  });

  exitCode = summary();
} catch (e) {
  note(`ABORT ${e.stack ?? e}`);
  exitCode = 1;
} finally {
  try {
    const after = (await ok("alice", "GET", "/api/trust-accounts")).find((a) => a.id === G.id);
    note(`restore check: G status after the run = ${after?.status}`);
    if (after?.status === "CLOSED") exitCode = 1;
  } catch (e) {
    note(`restore check failed: ${e.message}`);
    exitCode = 1;
  }
  for (const c of contexts) await c.close().catch(() => {});
  await browser.close().catch(() => {});
}
process.exit(exitCode);
