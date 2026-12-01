// Check 2 second half (03-core.mjs stopped at an observer locator): Alice approves A from the panel while B is in view.
import fs from "node:fs"; import path from "node:path";
import { call, sql, psql, S, note, openLog, check, eq, problem, results, DIR, FE, state } from "./lib.mjs";
import { launch, login, shot, txt, consoleLog } from "./browser.mjs";
import { T, LA, LB, go, settle, one, chip, openMenu, pick, cash, led, apRows, apHead, apRow, refs, panel, panelSub, homeCount, pend, stOf, toasts, choose } from "./common.mjs";
openLog("03b-panel.log"); const { A, B, acme, beta } = state.get(); const q = { quiet: true }; await launch();
const other = (p) => one(p.getByTestId("other-accounts-approvals"));
const al = await login("Alice (Owner)"); let f0, f1;
const fig = () => ({ cashA: cash(A.id), cashB: cash(B.id), acmeA: led(A.id, acme.id), betaA: led(A.id, beta.id), acmeB: led(B.id, acme.id), betaB: led(B.id, beta.id) });
note("== Alice approves A's from the panel while B is in view"); await go(al, `?account=${B.id}`); const tile = async () => ((await txt(al.getByTestId("summary-cards"))).replace(/\s*\n+\s*/g, " | ").match(/Pending Approvals \| (\d+)/) ?? [])[1]; note("   tile " + (await tile())); eq("2 chip", "B in view", await chip(al), LB); await go(al, `?account=${A.id}`); eq("2 tile A before", "A tile 1", await tile(), "1"); await go(al, `?account=${B.id}`); f0 = fig();
eq("2 tile B before", "the Pending Approvals tile is B's own", await tile(), "0");
await apRow(al, "PAY-A1").getByTestId("approve-button").click(); await al.getByText("Transaction approved", { exact: true }).first().waitFor({ timeout: 20000 }); await settle(al); await al.waitForTimeout(800);
f1 = fig(); eq("2 A moves", "A cashbook and Acme on A -2000, B unchanged", f1, { ...f0, cashA: +(f0.cashA - 2000).toFixed(2), acmeA: +(f0.acmeA - 2000).toFixed(2) }); eq("2 panel empty", "panel empties without a reload", [await panel(al).getByText("Nothing is awaiting approval.").count(), await panelSub(al), await chip(al)], [1, null, LB]);
eq("2 tile A", "A tile", await (async () => { await go(al, `?account=${A.id}`); const x = await tile(); await go(al, `?account=${B.id}`); return x; })(), "0"); const cards = async () => (await txt(al.getByTestId("summary-cards"))).replace(/\s*\n+\s*/g, " | "); note("   B cards " + (await cards())); await go(al, `?account=${A.id}`); note("   A cards " + (await cards()));
for (const [a, c, n] of [[A, acme, "acmeA"], [B, beta, "betaB"]]) { await go(al, `client-ledgers/${c.id}?account=${a.id}`); const t = (await txt(al.locator("main").last())).replace(/\s*\n+\s*/g, " | "); note(`   ledger ${n} ${f1[n]}: ${t.slice(0, 420)}`); }
for (const a of [A, B]) { await go(al, `transactions?account=${a.id}`); const t = await al.locator("main tbody tr").evaluateAll((e) => e.slice(0, 3).map((x) => x.innerText.replace(/\s+/g, " "))); note("   txns " + JSON.stringify(t)); }
eq("8 home 0", "home 0", (await homeCount(al)).n, "0"); await go(al, `transactions?account=${A.id}&status=AWAITING_APPROVAL`); eq("7 none", "no line again", await other(al), null);
fs.writeFileSync(path.join(DIR, "03b-console.log"), consoleLog.join("\n") + "\n"); note("console " + JSON.stringify(consoleLog)); note(`TOTAL ${results.filter((r) => r.pass).length}/${results.length}`); process.exit(0);
