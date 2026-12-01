// Round 2 b: the Interest entries dialog in All mode survives the router.refresh after a reversal. Interest posted through the UI.
import fs from "node:fs"; import path from "node:path";
import { ok, sql, psql, S, note, openLog, check, eq, state, results, FE, DIR } from "./lib.mjs";
import { launch, login, shot, txt, consoleLog } from "./browser.mjs";
openLog("14-interest-entries.log"); const { A, B } = state.get(); const R = `${FE}/org/e2e-test-org/trust-accounting/investments`; const q = { quiet: true };
const absa = sql(`select id from ${S}.trust_investments where institution='Absa'`), tx = sql(`select deposit_transaction_id from ${S}.trust_investments where institution='Absa'`);
if (sql(`select status from ${S}.trust_transactions where id='${tx}'`) === "AWAITING_APPROVAL") await ok("bob", "POST", `/api/trust-transactions/${tx}/approve`, undefined, q);
await launch(); const p = await login("Alice (Owner)"); const settle = async () => { await p.waitForLoadState("networkidle"); await p.waitForTimeout(800); }; await settle();
const row = p.getByTestId("investments-table").locator("tbody tr").filter({ hasText: "Absa" });
async function record(date, gross, qs) { await p.goto(R + qs); await settle(); await row.getByRole("button", { name: "Record interest", exact: true }).click(); const d = p.getByTestId("record-investment-interest-dialog"); await d.waitFor(); await p.waitForTimeout(800); await d.getByRole("radio").nth(1).click(); await d.getByLabel("Date credited").fill(date); await d.getByLabel("Gross interest").fill(String(gross)); await d.locator('button[type="submit"]').click(); await d.waitFor({ state: "hidden", timeout: 20000 }); await settle(); }
note("== b0 three entries through Record interest (bank advice): two in All, one on B"); await record("2026-11-25", 20, "?account=all"); await record("2026-11-28", 10, "?account=all"); await record("2026-11-29", 30, `?account=${B.id}`);
psql(`select entry_date, gross_amount, fund_share_amount, net_amount, status from ${S}.trust_investment_interest where investment_id='${absa}' order by 1`);
const money = async () => (await txt(row)).replace(/\s*\n+\s*/g, " | ").match(/Gross interest (R\s[\d,\s]*\d)/)?.[1]?.trim();
const dlg = p.getByRole("dialog");
async function reverse(tag, qs, date, after) {
  await p.goto(R + qs); await settle(); const before = await money();
  await row.getByRole("button", { name: "Interest entries", exact: true }).click(); await dlg.getByTestId("interest-entries-table").waitFor();
  await dlg.evaluate((e) => (e.dataset.obs = "same-node")); await p.getByTestId("investments-page").evaluate((e) => (e.dataset.obs = "same-page"));
  let rsc = 0; const c = (r) => { if (r.url().includes("_rsc=") && r.url().includes("investments")) rsc++; }; p.on("request", c);
  const er = dlg.locator("tbody tr").filter({ hasText: date }).filter({ has: p.getByRole("button", { name: "Reverse", exact: true }) }).first(); await er.getByRole("button", { name: "Reverse", exact: true }).click();
  await dlg.getByTestId("reverse-interest-reason-input").fill("obs " + tag); await dlg.getByTestId("confirm-reverse-interest").click(); await dlg.getByTestId("reverse-interest-confirm").waitFor({ state: "hidden", timeout: 20000 });
  await p.waitForFunction(([b]) => ![...document.querySelectorAll('[data-testid="investments-table"] tbody tr')].find((r) => r.innerText.includes("Absa"))?.innerText.replace(/\s+/g, " ").includes("Gross interest " + b.replace(/\s+/g, " ")), [before], { timeout: 15000 }).catch(() => note("  the register did not refresh")); await settle(); p.off("request", c);
  const trs = await dlg.locator("tbody tr").evaluateAll((t) => t.map((x) => x.innerText.replace(/\s+/g, " ").trim()));
  note(`  ${tag} register gross ${before} -> ${await money()}; rsc requests ${rsc}; entries ${JSON.stringify(trs)}`);
  eq(tag, "after the refresh the dialog is open, the same DOM node; the register shows the new gross", [await dlg.count(), await dlg.getAttribute("data-obs"), await p.getByTestId("investments-page").getAttribute("data-obs"), (await money())?.replace(/\s/g, " ")], [1, "same-node", "same-page", after]);
  eq(tag + " list", "the entry reads Reversed, the rest Posted", trs.filter((t) => t.includes("Reversed")).length, Number(sql(`select count(*) from ${S}.trust_investment_interest where investment_id='${absa}' and status='REVERSED'`))); }
note("== b1 All"); await reverse("b1", "?account=all", "25 Nov 2026", "R 40,00"); await shot(p, "28-all-interest-entries-after-reverse.png");
note("== b2 a second reversal in the same open dialog"); { const before = await money(); await dlg.getByRole("button", { name: "Reverse", exact: true }).first().click(); await dlg.getByTestId("reverse-interest-reason-input").fill("obs b2"); await dlg.getByTestId("confirm-reverse-interest").click(); await dlg.getByTestId("reverse-interest-confirm").waitFor({ state: "hidden", timeout: 20000 }); await p.waitForTimeout(3000); await settle(); note(`  register ${before} -> ${await money()}`); eq("b2", "still the same open dialog; figure changed", [await dlg.count(), await dlg.getAttribute("data-obs"), before !== (await money())], [1, "same-node", true]); await dlg.locator('[data-slot$="dialog-footer"]').getByRole("button", { name: "Close", exact: true }).click(); await p.waitForTimeout(600); eq("b2c", "closes", await dlg.count(), 0); }
const left = sql(`select to_char(entry_date,'FMDD Mon YYYY') from ${S}.trust_investment_interest where investment_id='${absa}' and status='POSTED'`); note("== b3 single account B, the last entry " + left); await reverse("b3", `?account=${B.id}`, left, "R 0,00"); await p.keyboard.press("Escape");
psql(`select entry_date, gross_amount, fund_share_amount, net_amount, status from ${S}.trust_investment_interest where investment_id='${absa}' order by 1`);
note("== b4 All: a row dialog opened and closed keeps the URL"); await p.goto(R + "?account=all&closed=1"); await settle(); await row.getByRole("button", { name: "Withdraw", exact: true }).click(); await dlg.waitFor(); await p.keyboard.press("Escape"); await p.waitForTimeout(500); eq("b4", "URL kept", p.url(), R + "?account=all&closed=1");
fs.writeFileSync(path.join(DIR, "14-console.log"), consoleLog.join("\n") + "\n"); eq("b-console", "console", consoleLog, []); note(`TOTAL ${results.filter((r) => r.pass).length}/${results.length}`); process.exit(0);
