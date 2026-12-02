// Final-head re-run (after the review round): a fresh stack built from the branch head has no
// draft made on main, so R's draft is made here through the wizard (record a line, leave), then
// 02-branch.mjs runs unchanged against fresh accounts R, D, K.
import {
  api, psql, S, note, openLog, state, total, consoleLog,
  launch, close, login, go, csv, wizardToReview, recordInterest,
} from "./lib.mjs";

openLog("03-final-setup.log");
const acct = (name, number) => ({
  accountName: name,
  accountNumber: number,
  bankName: "Standard Bank",
  branchCode: "051001",
  accountType: "GENERAL",
  requireDualApproval: false,
  openedDate: "2026-09-01",
});
const st = {};
for (const [key, name, number] of [
  ["R", "Obs Resume Trust", "6660001111"],
  ["D", "Obs Discard Trust", "6660002222"],
  ["K", "Obs Close Trust", "6660003333"],
]) {
  st[key] = (await api("alice", "POST", "/api/trust-accounts", acct(name, number))).data.id;
}
state.put(st);

await launch();
const p = await login("Alice (Owner)");
note("== R: record from a statement line in the wizard, then leave (as on main in 01)");
await wizardToReview(p, st.R, "2026-11-30", csv("r-nov.csv", ["2026-11-10,CREDIT INTEREST,FU952-INT-R,12.00,12.00"]));
const line = await recordInterest(p, "CREDIT INTEREST");
psql(`select match_status, classification from ${S}.bank_statement_lines where id='${line}'`);
await go(p, `reconciliation?account=${st.R}`);
note("console / http >= 400 during the run:");
for (const c of consoleLog) note("  " + c);
total();
await close();
