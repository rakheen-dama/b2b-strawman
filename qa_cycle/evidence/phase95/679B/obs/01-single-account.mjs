// Fresh firm, one open banking account: every screen of the slice has the chip and no switcher (check 9). Then B is created in Settings (UI).
import { ok, note, openLog, eq, state, results, FE } from "./lib.mjs";
import { launch, login, openTab, shot, consoleLog } from "./browser.mjs";
import { T, LA, go, chip, notice, settle, buttons } from "./common.mjs";
openLog("01-single-account.log");
const A = (await ok("alice", "GET", "/api/trust-accounts", undefined, { quiet: true }))[0];
const clients = await ok("alice", "GET", "/api/clients?size=200", undefined, { quiet: true }); const acme = (clients.content ?? clients)[0];
await launch(); const p = await login("Alice (Owner)");
for (const s of ["", "transactions", "client-ledgers", `client-ledgers/${acme.id}`, "other-creditors", "reconciliation", "reconciliation/new", "investments"]) {
  await go(p, s); const u = `${T}/${s}`.replace(/\/$/, "");
  eq("9a " + (s || "dashboard"), "one account: chip A; no switcher, no toggle, no notice; URL not rewritten", [await chip(p), await p.getByTestId("trust-account-switcher").count(), await p.getByTestId("trust-account-show-closed").count(), await notice(p), p.url().replace(/\/$/, "")], [LA, 0, 0, null, u]);
  note("   buttons: " + JSON.stringify(await buttons(p)));
}
await go(p, "transactions"); await shot(p, "01-single-account.png");
note("== create B in Settings (UI)");
await openTab(p); await p.getByTestId("add-trust-account-button").click();
const d = p.getByTestId("create-trust-account-dialog"); await d.waitFor();
await d.getByLabel("Account Name", { exact: true }).fill("Obs B Trust"); await d.getByLabel("Bank Name", { exact: true }).fill("Nedbank"); await d.getByLabel("Branch Code", { exact: true }).fill("198765"); await d.getByLabel("Account Number", { exact: true }).fill("5550002222"); await d.getByLabel("Opened Date", { exact: true }).fill("2026-07-01");
await d.getByRole("button", { name: "Create Account", exact: true }).click(); await d.waitFor({ state: "hidden", timeout: 20000 });
const B = (await ok("alice", "GET", "/api/trust-accounts", undefined, { quiet: true })).find((a) => a.accountName === "Obs B Trust");
eq("1a", "B created via UI, GENERAL, not primary", [B.accountType, B.isPrimary, B.accountNumberLast4], ["GENERAL", false, "2222"]);
await ok("alice", "PUT", `/api/trust-accounts/${A.id}`, { openedDate: "2026-07-01" }, { quiet: true });
eq("01z", "console / http", consoleLog, []);
state.put({ A, B, acme: acme.id }); note(`TOTAL ${results.filter((r) => r.pass).length}/${results.length}`); process.exit(0);
