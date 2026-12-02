// Run on the same stack rebuilt from the BRANCH (data kept): R's draft (recorded on main) is
// resumed, unmatched and completed; D: record, leave, come back, discard — the entry stays, the
// line is free, the statement can then be discarded; K: the draft blocks the close, Carol sees no
// discard, discarding it lets the empty account close.
import {
  check, eq, psql, sql, S, FE, note, openLog, state, total, consoleLog,
  launch, close, login, shot, go, settle, text, csv, wizardToReview, recordInterest, lineId,
} from "./lib.mjs";

openLog("02-branch.log");
const T_SETTINGS = `${FE}/org/e2e-test-org/settings/fees?tab=trust-accounting`;
const st = state.get();
await launch();
const p = await login("Alice (Owner)");
const recs = (a) => sql(`select coalesce(string_agg(period_end||' '||status, ','), '') from ${S}.trust_reconciliations where trust_account_id='${a}'`);
const cashbook = (a) => sql(`select coalesce(sum(cashbook_effect),0) from ${S}.trust_transactions where trust_account_id='${a}' and posted_at is not null`);

// --- R: resume (D-97) --------------------------------------------------------------------------
note("== R: the draft recorded on main is offered");
await go(p, `reconciliation/new?account=${st.R}`);
eq("R1", "resume card, not step 1", [await p.getByTestId("draft-resume").count(), await p.getByTestId("step-select").count()], [1, 0]);
eq("R2", "period end, statement and lines", [
  await text(p.getByTestId("draft-period-end")),
  await text(p.getByTestId("draft-statement")),
  await text(p.getByTestId("draft-lines")),
], ["30 Nov 2026", "r-nov.csv (10 Nov 2026 – 10 Nov 2026)", "0 matched · 1 recorded from the statement · 0 excluded · 0 unmatched"]);
await shot(p, "02-R-resume-card.png");

await p.getByTestId("resume-draft-btn").click();
await p.getByTestId("reconciliation-split-pane").waitFor({ timeout: 30000 });
await settle(p);
const rLine = await lineId(p, "CREDIT INTEREST");
check("R3", "continued at the matching step with the recorded line", (await p.getByTestId(`recorded-badge-${rLine}`).count()) === 1);
eq("R4", "no second draft", recs(st.R), "2026-11-30 DRAFT");
await shot(p, "02-R-resumed-step4.png");

note("== R: unmatch the recorded line (reverses its entry), record it again, complete");
await p.getByTestId(`bank-line-${rLine}`).click();
await p.getByTestId(`unmatch-btn-${rLine}`).click();
await p.getByTestId("unmatch-recorded-confirm").click();
await p.getByTestId(`recorded-badge-${rLine}`).waitFor({ state: "detached", timeout: 30000 });
await settle(p);
eq("R5", "line unmatched; its entry reversed", [
  sql(`select match_status from ${S}.bank_statement_lines where id='${rLine}'`),
  sql(`select string_agg(transaction_type||':'||status, ',' order by created_at) from ${S}.trust_transactions where trust_account_id='${st.R}'`),
], ["UNMATCHED", "FUND_INTEREST:REVERSED,REVERSAL:RECORDED"]);
await recordInterest(p, "CREDIT INTEREST");
await p.getByTestId("complete-reconciliation-btn").click();
await p.getByTestId("step-complete").waitFor({ timeout: 30000 });
await settle(p);
eq("R6", "completed; list locked", [recs(st.R), await p.getByTestId("monthly-list-locked").count()], ["2026-11-30 COMPLETED", 1]);
await shot(p, "02-R-completed.png");

// --- D: record, leave, come back, discard (FU-95-1 + D-97) ------------------------------------
note("== D: record a line, leave, come back, discard");
await wizardToReview(p, st.D, "2026-11-30", csv("d-nov.csv", ["2026-11-12,CREDIT INTEREST,FU952-INT-D,7.00,7.00"]));
const dLine = await recordInterest(p, "CREDIT INTEREST");
const dRow = sql(`select trust_transaction_id from ${S}.bank_statement_lines where id='${dLine}'`);
const dStatement = sql(`select bank_statement_id from ${S}.bank_statement_lines where id='${dLine}'`);
await go(p, `reconciliation?account=${st.D}`);
await go(p, `reconciliation/new?account=${st.D}`);
eq("D1", "come back: the draft is offered", await text(p.getByTestId("draft-lines")), "0 matched · 1 recorded from the statement · 0 excluded · 0 unmatched");
// Review round 2 (orchestrator ruling): the discard is refused while a line is recorded; the user
// continues, unmatches it (which reverses its entry), then discards.
await p.getByTestId("discard-draft-btn").click();
const dialog = p.getByTestId("discard-draft-dialog");
await dialog.waitFor();
eq("D2", "the question", await text(dialog.locator("[data-slot=dialog-description]")),
  "The draft to 30 Nov 2026 is deleted and its matches are released, so the matched statement lines are unmatched again. Nothing is reversed. A line recorded from the statement must be unmatched first.");
await dialog.getByTestId("discard-draft-confirm").click();
await dialog.getByTestId("discard-draft-error").waitFor({ timeout: 30000 });
eq("D3", "refused while the line is recorded; the draft stays", [
  await text(dialog.getByTestId("discard-draft-error")),
  recs(st.D),
  sql(`select match_status from ${S}.bank_statement_lines where id='${dLine}'`),
], ["A line of this draft's statement was recorded from the statement. Unmatch it first (this reverses its entry), then discard the draft.", "2026-11-30 DRAFT", "RECORDED"]);
await shot(p, "02-D-discard-refused.png");
await p.keyboard.press("Escape");
await dialog.waitFor({ state: "hidden", timeout: 30000 });

note("== D: Continue → Unmatch the recorded line (reversal confirm) → Discard draft");
await p.getByTestId("resume-draft-btn").click();
await p.getByTestId("reconciliation-split-pane").waitFor({ timeout: 30000 });
await settle(p);
await p.getByTestId(`bank-line-${dLine}`).click();
await p.getByTestId(`unmatch-btn-${dLine}`).click();
await p.getByTestId("unmatch-recorded-confirm").click();
await p.getByTestId(`recorded-badge-${dLine}`).waitFor({ state: "detached", timeout: 30000 });
await settle(p);
eq("D4", "the entry is reversed (contra), cashbook back to 0", [
  sql(`select string_agg(transaction_type||':'||status, ',' order by created_at) from ${S}.trust_transactions where trust_account_id='${st.D}'`),
  cashbook(st.D),
], ["FUND_INTEREST:REVERSED,REVERSAL:RECORDED", "0.00"]);
await p.getByTestId("discard-draft-btn").click();
await shot(p, "02-D-discard-dialog.png");
await p.getByTestId("discard-draft-confirm").click();
await p.getByTestId("step-select").waitFor({ timeout: 30000 });
await settle(p);
eq("D5", "discarded: empty step 1, draft gone, line unmatched, statement matched 0", [
  await p.getByTestId("period-end-input").inputValue(),
  await p.getByTestId("draft-resume").count(),
  recs(st.D),
  sql(`select match_status||'/'||coalesce(classification,'null') from ${S}.bank_statement_lines where id='${dLine}'`),
  sql(`select status||'/'||matched_count from ${S}.bank_statements where id='${dStatement}'`),
], ["", 0, "", "UNMATCHED/null", "IMPORTED/0"]);
eq("D6", "the discard moved no money", [sql(`select status from ${S}.trust_transactions where id='${dRow}'`), cashbook(st.D)], ["REVERSED", "0.00"]);
psql(`select event_type, details from ${S}.audit_events where event_type='trust_reconciliation.discarded' order by occurred_at desc limit 1`);
await shot(p, "02-D-after-discard.png");

note("== D: the ledger shows the entry and its reversal (Transactions)");
await go(p, `transactions?account=${st.D}`);
const txText = (await p.locator("main").last().innerText()).replace(/\s+/g, " ");
check("D7", "Transactions lists the interest entry and its reversal", /FU952-INT-D/.test(txText) && /REV-FU952-INT-D|Reversal/i.test(txText));
await shot(p, "02-D-transactions.png");

note("== D: the statement is free — Discard (existing rule) now goes through");
await go(p, `reconciliation?account=${st.D}`);
await p.getByTestId(`discard-statement-${dStatement}`).click();
await p.getByTestId("discard-reason-input").fill("Re-importing later");
await p.getByTestId("discard-statement-confirm").click();
await p.getByTestId("discard-statement-dialog").waitFor({ state: "hidden", timeout: 30000 });
await settle(p);
eq("D8", "statement retired", sql(`select status from ${S}.bank_statements where id='${dStatement}'`), "RETIRED");

note("== D: the account then closes");
await p.goto(`${T_SETTINGS}`);
await p.getByTestId(`close-trust-account-${st.D}`).waitFor({ timeout: 60000 });
await p.getByTestId(`close-trust-account-${st.D}`).click();
await p.getByTestId("close-trust-account-confirm").waitFor({ timeout: 30000 });
eq("D9", "no close blocker", await p.getByTestId("close-blockers").count(), 0);
await p.getByTestId("close-trust-account-confirm").click();
await p.getByTestId("close-trust-account-dialog").waitFor({ state: "hidden", timeout: 30000 });
await settle(p);
eq("D10", "account D closed", sql(`select status from ${S}.trust_accounts where id='${st.D}'`), "CLOSED");

// --- K: close blocked by a draft, Carol, discard, close ---------------------------------------
note("== K: a draft with no money blocks the close");
await wizardToReview(p, st.K, "2026-11-30", csv("k-nov.csv", ["2026-11-14,UNKNOWN CREDIT,FU952-K,3.00,3.00"]));
eq("K1", "draft exists", recs(st.K), "2026-11-30 DRAFT");
await p.goto(`${T_SETTINGS}`);
await p.getByTestId(`close-trust-account-${st.K}`).waitFor({ timeout: 60000 });
await p.getByTestId(`close-trust-account-${st.K}`).click();
await p.getByTestId("close-blocker-DRAFT_RECONCILIATION").waitFor({ timeout: 30000 });
eq("K2", "close blocker text", await text(p.getByTestId("close-blocker-DRAFT_RECONCILIATION")), "A reconciliation for 30 November 2026 is in progress. Complete or discard it first.");
await shot(p, "02-K-close-blocked.png");
await p.keyboard.press("Escape");

note("== K: Carol (member) sees the draft, with no Continue and no Discard");
const carol = await login("Carol (Member)");
await go(carol, `reconciliation/new?account=${st.K}`);
eq("K3", "Carol: card, no buttons, note", [
  await carol.getByTestId("draft-resume").count(),
  await carol.getByTestId("resume-draft-btn").count(),
  await carol.getByTestId("discard-draft-btn").count(),
  await text(carol.getByTestId("draft-no-manage")),
], [1, 0, 0, "Only a member who manages trust accounts can continue or discard it."]);
await shot(carol, "02-K-carol.png");

note("== K: Alice discards, then closes the account");
await go(p, `reconciliation/new?account=${st.K}`);
await p.getByTestId("discard-draft-btn").click();
await p.getByTestId("discard-draft-confirm").click();
await p.getByTestId("step-select").waitFor({ timeout: 30000 });
eq("K4", "draft gone", recs(st.K), "");
await p.goto(`${T_SETTINGS}`);
await p.getByTestId(`close-trust-account-${st.K}`).waitFor({ timeout: 60000 });
await p.getByTestId(`close-trust-account-${st.K}`).click();
const confirm = p.getByTestId("close-trust-account-confirm");
await confirm.waitFor({ timeout: 30000 });
eq("K5", "no blocker left", await p.getByTestId("close-blockers").count(), 0);
await shot(p, "02-K-close-ready.png");
await confirm.click();
await p.getByTestId("close-trust-account-dialog").waitFor({ state: "hidden", timeout: 30000 });
await settle(p);
eq("K6", "account closed", sql(`select status from ${S}.trust_accounts where id='${st.K}'`), "CLOSED");

note("console / http >= 400 during the run:");
for (const c of consoleLog) note("  " + c);
total();
await close();
