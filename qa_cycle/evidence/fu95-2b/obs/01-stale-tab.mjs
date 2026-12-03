// FU-95-2b OBS: a stale wizard tab cannot record or match a line of a statement whose draft was
// discarded in another tab. Two tabs (two pages, one Alice session). Set-up: trust accounts and one
// deposit through the public API; everything else through the browser. psql read-only.
import {
  api, check, eq, sql, psql, S, note, openLog, total, consoleLog,
  launch, close, login, shot, go, settle, text, csv, wizardToReview, lineId, recordInterest,
} from "./lib.mjs";

const RECORD_REFUSAL =
  "No draft reconciliation uses this bank statement any more: since you opened it, the" +
  " reconciliation was continued with another statement or discarded. Nothing was recorded." +
  " Reload the reconciliation and work on the statement it now uses.";
const MATCH_REFUSAL = RECORD_REFUSAL.replace("Nothing was recorded.", "Nothing was matched.");

openLog("01-stale-tab.log");
note(`run at ${new Date().toISOString()} on ${sql("select 1") && "e2e stack"} (schema ${S})`);
const acct = (name, number) => ({
  accountName: name,
  accountNumber: number,
  bankName: "Standard Bank",
  branchCode: "051001",
  accountType: "GENERAL",
  requireDualApproval: false,
  openedDate: "2026-09-01",
});
const X = (await api("alice", "POST", "/api/trust-accounts", acct("Obs Stale Record", "6660004444"))).data.id;
const Y = (await api("alice", "POST", "/api/trust-accounts", acct("Obs Stale Match", "6660005555"))).data.id;
const recs = (a) => sql(`select count(*) from ${S}.trust_reconciliations where trust_account_id='${a}'`);
const rows = (a) => sql(`select count(*) from ${S}.trust_transactions where trust_account_id='${a}'`);
const cashbook = (a) => sql(`select coalesce(sum(cashbook_effect),0) from ${S}.trust_transactions where trust_account_id='${a}' and posted_at is not null`);

// A client with a matter for Y's deposit (read-only lookup of seeded data)
const [clientId, matterId] = sql(
  `select c.id, p.id from ${S}.customers c join ${S}.projects p on p.customer_id = c.id` +
    ` where c.lifecycle_status = 'ACTIVE' and p.status = 'ACTIVE' order by c.created_at limit 1`
).split(" | ");
const deposit = await api("alice", "POST", `/api/trust-accounts/${Y}/transactions/deposit`, {
  clientId, matterId, amount: 250.0, reference: "OBS-STALE-DEP", description: "Deposit", transactionDate: "2026-11-11",
});
const depositId = deposit.data?.id;

await launch();
const a = await login("Alice (Owner)");
const ctxB = await a.context().newPage();

// --- X: Record after a discard --------------------------------------------------------------
note("== X: tab A on step 4 of the draft; tab B discards it; tab A clicks Record");
await wizardToReview(a, X, "2026-11-30", csv("x-nov.csv", ["2026-11-10,CREDIT INTEREST,OBS-STALE-INT,9.00,9.00"]));
const xLine = await lineId(a, "CREDIT INTEREST");
eq("X1", "tab A: draft made at Review Matches", recs(X), "1");
await shot(a, "01-X-tabA-step4.png");

await go(ctxB, `reconciliation/new?account=${X}`);
eq("X2", "tab B: the draft is offered", await ctxB.getByTestId("draft-resume").count(), 1);
await ctxB.getByTestId("discard-draft-btn").click();
await ctxB.getByTestId("discard-draft-confirm").click();
await ctxB.getByTestId("step-select").waitFor({ timeout: 30000 });
await settle(ctxB);
eq("X3", "tab B: draft discarded", recs(X), "0");

await a.bringToFront();
await a.getByTestId(`bank-line-${xLine}`).click();
await a.getByTestId(`record-btn-${xLine}`).click();
const d = a.getByTestId("record-from-statement-dialog");
await d.waitFor();
await d.locator('label[for="classification-FUND_INTEREST"]').click();
await d.getByTestId("record-submit").click();
const alert = d.locator('[role="alert"]');
await alert.waitFor({ timeout: 30000 });
await settle(a);
eq("X4", "tab A: Record refused in the dialog with the server's sentence", await text(alert), RECORD_REFUSAL);
await shot(a, "01-X-tabA-record-refused.png");
eq("X5", "nothing recorded, no money moved", [
  sql(`select match_status || '/' || coalesce(classification,'-') from ${S}.bank_statement_lines where id='${xLine}'`),
  rows(X),
  cashbook(X),
], ["UNMATCHED/-", "0", "0"]);
psql(`select event_type from ${S}.audit_events where entity_id='${xLine}' order by occurred_at`);
await a.keyboard.press("Escape");

// --- Y: Match after a discard ---------------------------------------------------------------
note("== Y: tab A on step 4 (a deposit to match); tab B discards the draft; tab A clicks Match");
check("Y0", "deposit posted for the match (set-up)", deposit.status === 201 && Boolean(depositId), deposit.status);
await wizardToReview(a, Y, "2026-11-30", csv("y-nov.csv", ["2026-11-12,EFT CREDIT,OBS-UNKNOWN-REF,250.00,250.00"]));
const yLine = await lineId(a, "EFT CREDIT");
eq("Y1", "auto-match left the line unmatched (different reference and date)",
  sql(`select match_status from ${S}.bank_statement_lines where id='${yLine}'`), "UNMATCHED");
await go(ctxB, `reconciliation/new?account=${Y}`);
await ctxB.getByTestId("discard-draft-btn").click();
await ctxB.getByTestId("discard-draft-confirm").click();
await ctxB.getByTestId("step-select").waitFor({ timeout: 30000 });
eq("Y2", "tab B: draft discarded", recs(Y), "0");

await a.bringToFront();
await a.getByTestId(`bank-line-${yLine}`).click();
await a.getByTestId(`match-btn-${depositId}`).click();
const banner = a.getByTestId("reconciliation-error");
await banner.waitFor({ timeout: 30000 });
await settle(a);
eq("Y3", "tab A: Match refused in the banner with the server's sentence", await text(banner), MATCH_REFUSAL);
await shot(a, "01-Y-tabA-match-refused.png");
eq("Y4", "nothing matched", [
  sql(`select match_status from ${S}.bank_statement_lines where id='${yLine}'`),
  sql(`select coalesce(bank_statement_line_id::text,'-') from ${S}.trust_transactions where id='${depositId}'`),
], ["UNMATCHED", "-"]);

// --- the normal flow is unchanged ------------------------------------------------------------
note("== Z: one tab, the draft in place: Record goes through as before");
const Z = (await api("alice", "POST", "/api/trust-accounts", acct("Obs Stale Control", "6660006666"))).data.id;
await wizardToReview(a, Z, "2026-11-30", csv("z-nov.csv", ["2026-11-10,CREDIT INTEREST,OBS-CTRL-INT,4.00,4.00"]));
const zLine = await recordInterest(a, "CREDIT INTEREST");
eq("Z1", "recorded under the draft", [
  sql(`select match_status || '/' || classification from ${S}.bank_statement_lines where id='${zLine}'`),
  cashbook(Z),
], ["RECORDED/FUND_INTEREST", "4.00"]);
await shot(a, "01-Z-recorded.png");

note("console / http >= 400 during the run:");
for (const c of consoleLog) note("  " + c);
total();
await close();
