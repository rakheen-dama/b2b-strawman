// Run on a fresh e2e stack built from MAIN (before the fix): reproduce D-97 / F-679B-13 and
// FU-95-1 in the browser. Account R: record a line from the statement in the wizard, leave, come
// back: no way to take the draft up again.
import {
  api, check, eq, psql, sql, S, note, openLog, state, total, consoleLog,
  launch, close, login, shot, go, settle, text, csv, wizardToReview, upload, recordInterest,
} from "./lib.mjs";

openLog("01-main-dead-end.log");
const st = state.get();
const acct = (name, number) => ({
  accountName: name,
  accountNumber: number,
  bankName: "Standard Bank",
  branchCode: "051001",
  accountType: "GENERAL",
  requireDualApproval: false,
  openedDate: "2026-09-01",
});
for (const [key, name, number] of [
  ["R", "Obs Resume Trust", "6660001111"],
  ["D", "Obs Discard Trust", "6660002222"],
  ["K", "Obs Close Trust", "6660003333"],
]) {
  if (!st[key]) st[key] = (await api("alice", "POST", "/api/trust-accounts", acct(name, number))).data.id;
}
state.put(st);
note(`accounts ${JSON.stringify(st)}`);

await launch();
const p = await login("Alice (Owner)");
const R_FILE = csv("r-nov.csv", ["2026-11-10,CREDIT INTEREST,FU952-INT-R,12.00,12.00"]);

note("== R: record from a statement line, then leave");
await wizardToReview(p, st.R, "2026-11-30", R_FILE);
const line = await recordInterest(p, "CREDIT INTEREST");
psql(`select match_status, classification from ${S}.bank_statement_lines where id='${line}'`);
psql(`select period_end, status from ${S}.trust_reconciliations where trust_account_id='${st.R}'`);
await go(p, `reconciliation?account=${st.R}`);

note("== come back: the wizard starts at step 1, nothing offers the draft");
await go(p, `reconciliation/new?account=${st.R}`);
check("M1", "step 1 shown, no draft offered", (await p.getByTestId("step-select").count()) === 1);
await shot(p, "01-main-no-resume.png");

note("== same period, same statement: duplicate -> Replace -> refused");
await p.getByTestId("period-end-input").fill("2026-11-30");
await p.getByTestId("step-next-btn").click();
await upload(p, R_FILE);
check("M2", "the same statement is a duplicate: Replace offered", (await p.getByTestId("replace-statement-dialog").count()) === 1);
await p.getByTestId("replace-statement-confirm").click();
await p.getByTestId("upload-error").waitFor({ timeout: 30000 });
const refusal = await text(p.getByTestId("upload-error"));
check("M3", "Replace refused: unmatch first", /Unmatch it first/.test(refusal ?? ""), refusal);
await shot(p, "01-main-replace-refused.png");

note("== Reconciliation page: Discard of the statement is refused (the draft uses it)");
await go(p, `reconciliation?account=${st.R}`);
const statementId = sql(`select id from ${S}.bank_statements where trust_account_id='${st.R}'`);
await p.getByTestId(`discard-statement-${statementId}`).click();
await p.getByTestId("discard-reason-input").fill("Wrong file");
await p.getByTestId("discard-statement-confirm").click();
await p.getByTestId("discard-error").waitFor({ timeout: 30000 });
const discardRefusal = await text(p.getByTestId("discard-error"));
check("M4", "statement discard refused while the draft uses it", /uses this statement/.test(discardRefusal ?? ""), discardRefusal);
await shot(p, "01-main-discard-refused.png");
await p.keyboard.press("Escape");

note("== no endpoint discards a draft (FU-95-1)");
const draftId = sql(`select id from ${S}.trust_reconciliations where trust_account_id='${st.R}'`);
const r = await api("alice", "POST", `/api/trust-reconciliations/${draftId}/discard`);
eq("M5", "POST /api/trust-reconciliations/{id}/discard on main", r.status, 404);
eq("M6", "the draft and the recorded line stay", sql(`select r.status||'/'||l.match_status from ${S}.trust_reconciliations r join ${S}.bank_statement_lines l on l.bank_statement_id=r.bank_statement_id where r.id='${draftId}'`), "DRAFT/RECORDED");

note("console / http >= 400 during the run:");
for (const c of consoleLog) note("  " + c);
total();
await close();
