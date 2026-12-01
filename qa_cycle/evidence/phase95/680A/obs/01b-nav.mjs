// Check 9 (nav): the Trust zone is collapsed until opened (01's nine FAIL lines read it closed). Position, active state, three roles.
import fs from "node:fs"; import path from "node:path";
import { note, openLog, eq, results, DIR } from "./lib.mjs";
import { launch, login, shot, consoleLog } from "./browser.mjs";
import { go } from "./common.mjs";
openLog("01b-nav.log"); await launch();
for (const [u, l] of [["alice", "Alice (Owner)"], ["bob", "Bob (Admin)"], ["carol", "Carol (Member)"]]) {
  const p = await login(l); await go(p, "approvals"); const nav = p.getByRole("navigation", { name: "Main navigation" });
  const open = async () => { if (!(await nav.getByRole("link", { name: "Transactions", exact: true }).count())) await nav.getByRole("button", { name: /^Trust$/i }).click(); await p.waitForTimeout(400); };
  const read = async () => { await open(); return nav.locator('a[href*="/trust-accounting"]').evaluateAll((els) => els.map((e) => [e.innerText.trim(), e.getAttribute("href").replace(/.*trust-accounting/, ""), e.getAttribute("aria-current") ?? e.getAttribute("data-active")])); };
  const a = await read(); note(`   ${u} ${JSON.stringify(a)}`); const i = a.findIndex((x) => x[0] === "Awaiting approval");
  eq(`9 ${u} pos`, "directly after Transactions, to /approvals", [a[i - 1]?.[0], a[i]?.[1], a.length], ["Transactions", "/approvals", 8]);
  eq(`9 ${u} active`, "only it is active on the page", a.filter((x) => x[2] === "page" || x[2] === "true").map((x) => x[0]), ["Awaiting approval"]);
  if (u === "carol") { await nav.getByRole("link", { name: "Awaiting approval" }).scrollIntoViewIfNeeded(); await shot(p, "01b-carol-nav.png"); }
  for (const [s, w] of [["transactions", "Transactions"], ["", "Trust accounting"], ["client-ledgers", "Client ledgers"]]) { await go(p, s); const b = await read(); const act = b.filter((x) => x[2] === "page" || x[2] === "true").map((x) => x[0]); eq(`9 ${u} active on ${s || "dashboard"}`, "approvals entry not active", act.includes("Awaiting approval"), false); note("   active " + JSON.stringify(act)); }
  await nav.getByRole("link", { name: "Awaiting approval" }).click(); await p.waitForURL(/approvals$/); eq(`9 ${u} click`, "the entry opens the page", new URL(p.url()).pathname, "/org/e2e-test-org/trust-accounting/approvals");
}
fs.writeFileSync(path.join(DIR, "01b-console.log"), consoleLog.join("\n") + "\n"); note("console " + JSON.stringify(consoleLog)); note(`TOTAL ${results.filter((r) => r.pass).length}/${results.length}`); process.exit(0);
