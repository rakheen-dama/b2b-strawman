// FU-95-5 OBS (F-679B-22): on a fresh E2E stack, complete a reconciliation while the completion
// request is held in the browser for HOLD_MS (Playwright route delay on the server-action POST).
// While it is held: Back, "Back to Reconciliation" and Discard draft are out of reach and a switch of
// account is refused without a question; once it is let through the completion screen is shown and
// the database has the reconciliation COMPLETED.
// Set-up through the public API (a fresh GENERAL account, so the month balances on one line); every
// wizard step in the browser; psql read-only. Exits non-zero on any failed check.
import { randomUUID } from "node:crypto";
import {
  S, T, api, check, close, consoleLog, csv, launch, login, note, openLog, psql, results, settle,
  shot, total, wizardToReview,
} from "./lib.mjs";

const HOLD_MS = 6000;
openLog("01-back-during-complete.txt");
note(`FU-95-5 OBS start ${new Date().toISOString()} schema ${S}`);

// The previous calendar month by the SA date (period end = its last day: a monthly list locks)
const saToday = new Date().toLocaleDateString("en-CA", { timeZone: "Africa/Johannesburg" });
const [y, m] = saToday.split("-").map(Number);
const prev = new Date(Date.UTC(y, m - 2, 1));
const ym = `${prev.getUTCFullYear()}-${String(prev.getUTCMonth() + 1).padStart(2, "0")}`;
const periodEnd = new Date(Date.UTC(prev.getUTCFullYear(), prev.getUTCMonth() + 1, 0))
  .toISOString()
  .slice(0, 10);
note(`today ${saToday}; month ${ym}; period end ${periodEnd}`);

let exitCode = 1;
await launch();
try {
  // --- set-up: a fresh GENERAL account opened at the start of the month ---------------------
  const suffix = randomUUID().slice(0, 4);
  const number = `62${String(Date.now()).slice(-8)}`;
  const created = await api("alice", "POST", "/api/trust-accounts", {
    accountName: `OBS FU-95-5 Trust ${suffix}`,
    bankName: "Standard Bank",
    branchCode: "051001",
    accountNumber: number,
    accountType: "GENERAL",
    isPrimary: false,
    requireDualApproval: false,
    openedDate: `${ym}-01`,
  });
  check("O-1", "a fresh GENERAL account is created (set-up)", created.status === 201, created.status);
  const accountId = created.data.id;

  // --- wizard steps 1-4 in the browser; the one line recorded as an unidentified deposit -----
  const page = await login("Alice (Owner)");
  const dialogs = [];
  page.on("dialog", async (d) => {
    dialogs.push(d.message());
    await d.dismiss();
  });
  const file = csv("fu95-5.csv", [`${ym}-15,OBS FU955 DEPOSIT,FU955,250.00,250.00`]);
  await wizardToReview(page, accountId, periodEnd, file);
  const line = page.locator("[data-testid^=bank-line-]", { hasText: "OBS FU955 DEPOSIT" }).first();
  const lineId = (await line.getAttribute("data-testid")).replace("bank-line-", "");
  await line.click();
  await page.getByTestId(`record-btn-${lineId}`).click();
  const dialog = page.getByTestId("record-from-statement-dialog");
  await dialog.waitFor();
  await dialog.locator('label[for="classification-UNIDENTIFIED_DEPOSIT"]').click();
  await dialog.getByTestId("record-submit").click();
  await dialog.waitFor({ state: "hidden", timeout: 30000 });
  await page.getByTestId(`unmatch-btn-${lineId}`).waitFor({ timeout: 30000 });
  await settle(page);
  const complete = page.getByTestId("complete-reconciliation-btn");
  const balanced = await page.getByTestId("balance-summary").innerText();
  check(
    "O-2",
    "review step balanced, Complete enabled",
    balanced.includes("Reconciliation is balanced") && (await complete.isEnabled()),
    balanced.split("\n").slice(0, 2).join(" | ")
  );
  const reconId = psql(
    `select id from ${S}.trust_reconciliations where trust_account_id='${accountId}' and status='DRAFT'`
  );

  // --- hold the completion request: the first server action after Complete is pressed -------
  let armed = false;
  let heldAt = null;
  let letGo;
  const gate = new Promise((resolve) => {
    letGo = resolve;
  });
  await page.route("**/*", async (route) => {
    const req = route.request();
    if (armed && req.method() === "POST" && req.headers()["next-action"]) {
      armed = false;
      heldAt = Date.now();
      note(`  held server action ${req.url()} body ${String(req.postData()).slice(0, 200)}`);
      await gate;
      await route.continue();
      return;
    }
    await route.continue();
  });
  armed = true;
  const urlBefore = page.url();
  await complete.click();
  for (let i = 0; i < 50 && heldAt === null; i++) await page.waitForTimeout(100);
  check("O-3", "the completion request is held in the browser", heldAt !== null);
  check("O-4", 'Complete shows "Completing..." and is disabled',
    (await complete.innerText()).trim() === "Completing..." && (await complete.isDisabled()),
    (await complete.innerText()).trim());

  const back = page.getByTestId("review-back-btn");
  check("O-5", "review step Back is disabled", await back.isDisabled());
  const backToList = page.getByRole("button", { name: "Back to Reconciliation" });
  check("O-6", '"Back to Reconciliation" is disabled', await backToList.isDisabled());
  check("O-7", "Discard draft is not offered", (await page.getByTestId("discard-draft-btn").count()) === 0);
  await shot(page, "01-A-completing-held.png");

  // Back pressed anyway (forced past the actionability check): nothing happens
  await back.click({ force: true });
  await backToList.click({ force: true });
  await page.waitForTimeout(500);
  check(
    "O-8",
    "after forced clicks on Back and Back to Reconciliation: still on the review step, no period end field, same URL",
    (await page.getByTestId("reconciliation-split-pane").isVisible()) &&
      (await page.getByTestId("period-end-input").count()) === 0 &&
      page.url() === urlBefore,
    page.url()
  );

  // Another account chosen in the switcher: refused, no question asked
  await page.getByRole("combobox", { name: "Trust account" }).click();
  await page.getByRole("option", { name: /Mathebula & Partners Trust Account/ }).click();
  await page.waitForTimeout(800);
  check(
    "O-9",
    "a switch of account is refused without a confirm dialog; URL and chip unchanged",
    dialogs.length === 0 &&
      page.url() === urlBefore &&
      (await page.getByTestId("trust-account-chip").innerText()).includes(`OBS FU-95-5 Trust ${suffix}`),
    { dialogs, url: page.url() }
  );
  const statusHeld = psql(`select status from ${S}.trust_reconciliations where id='${reconId}'`);
  check("O-10", "while held the reconciliation is still DRAFT in the database", statusHeld === "DRAFT", statusHeld);

  // --- let it through ------------------------------------------------------------------------
  const waited = Date.now() - heldAt;
  if (waited < HOLD_MS) await page.waitForTimeout(HOLD_MS - waited);
  note(`  released after ${Date.now() - heldAt} ms`);
  letGo();
  const done = page.getByTestId("step-complete");
  await done.waitFor({ timeout: 30000 });
  await settle(page);
  check("O-11", "the completion screen is shown", await done.isVisible(),
    (await done.innerText()).split("\n").slice(0, 2).join(" | "));
  const locked = await page.getByTestId("monthly-list-locked").innerText();
  check("O-12", "the month's list is locked on the completion screen", locked.includes("list locked"), locked);
  await shot(page, "01-B-complete-shown.png");
  const statusAfter = psql(`select status from ${S}.trust_reconciliations where id='${reconId}'`);
  check("O-13", "the database has the reconciliation COMPLETED", statusAfter === "COMPLETED", statusAfter);
  const errors = consoleLog.filter((l) => l.includes("pageerror"));
  check("O-14", "no page errors", errors.length === 0, errors);
  exitCode = results.every((r) => r.pass) ? 0 : 1;
} catch (e) {
  note(`ERROR ${e.stack}`);
  check("O-X", "script ran to the end", false, String(e.message).slice(0, 300));
} finally {
  total();
  note(`console (errors/warnings/4xx+): ${consoleLog.length}\n  ${consoleLog.join("\n  ")}`);
  await close();
}
process.exit(exitCode);
