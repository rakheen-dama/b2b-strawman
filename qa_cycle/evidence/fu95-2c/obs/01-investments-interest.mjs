// FU-95-2c OBS: the investments screen's "Record interest" offers a statement line only while a
// draft reconciliation uses that line's statement. Set-up (accounts, deposit, placement and its
// approval) through the public API; the observations through the browser; psql read-only. State the
// run creates (a recorded line, a draft, two statements) is undone in `finally` through the API.
import {
  api, check, eq, sql, psql, S, note, openLog, total, consoleLog,
  launch, close, login, shot, go, settle, csv, wizardToReview, upload,
} from "./lib.mjs";

const NO_DRAFT_NOTE =
  "Interest is recorded from a statement line once the investment account's reconciliation has" +
  " been started with that statement. Until then, record it from the bank advice.";
const DRAFT_NOTE =
  "An unmatched credit on the statement of the investment account's draft reconciliation.";
const SERVER_REFUSAL =
  "Interest is recorded from a bank statement line only while a draft reconciliation uses that" +
  " line's statement, and no draft uses this one. Nothing was recorded. Start or continue the" +
  " investment account's reconciliation and record the interest from its statement, or record it" +
  " from the bank advice.";

openLog("01-investments-interest.log");
note(`run at ${new Date().toISOString()} on the e2e stack (schema ${S})`);

const stamp = Date.now().toString(36).slice(-5).toUpperCase();
const account = (name, number, extra = {}) => ({
  accountName: name,
  accountNumber: number,
  bankName: "Standard Bank",
  branchCode: "051001",
  accountType: "GENERAL",
  requireDualApproval: false,
  openedDate: "2026-09-01",
  ...extra,
});
const F = (await api("alice", "POST", "/api/trust-accounts", account(`Obs 2c Funding ${stamp}`, `77${Date.now() % 1e8}`))).data.id;
const I = (
  await api(
    "alice",
    "POST",
    "/api/trust-accounts",
    account(`Obs 2c Investment ${stamp}`, `78${Date.now() % 1e8}`, {
      accountType: "INVESTMENT",
      investmentBasis: "CLIENT_INSTRUCTION",
    })
  )
).data.id;
const [clientId, matterId, clientName] = sql(
  `select c.id, p.id, c.name from ${S}.customers c join ${S}.projects p on p.customer_id = c.id` +
    ` where c.lifecycle_status = 'ACTIVE' and p.status = 'ACTIVE' order by c.created_at limit 1`
).split(" | ");
await api("alice", "POST", `/api/trust-accounts/${F}/transactions/deposit`, {
  clientId, matterId, amount: 1000.0, reference: `OBS2C-DEP-${stamp}`, description: "Deposit",
  transactionDate: "2026-11-01",
});
const placed = (
  await api("alice", "POST", `/api/trust-accounts/${F}/investments`, {
    investmentAccountId: I, clientId, matterId, institution: "Investec",
    accountNumber: `OBS2C-${stamp}`, principal: 1000.0, interestRate: 0.075,
    depositDate: "2026-11-02", investmentBasis: "CLIENT_INSTRUCTION",
  })
).data;
await api("bob", "POST", `/api/trust-transactions/${placed.depositTransactionId}/approve`);
const investmentId = placed.id;

const cashbook = (a) =>
  sql(`select coalesce(sum(cashbook_effect),0) from ${S}.trust_transactions where trust_account_id='${a}' and posted_at is not null`);
const entries = () => sql(`select count(*) from ${S}.trust_investment_interest where investment_id='${investmentId}'`);
const lineState = (id) =>
  sql(`select match_status || '/' || coalesce(classification,'null') from ${S}.bank_statement_lines where id='${id}'`);
const interestLine = (fileName) =>
  sql(
    `select l.id from ${S}.bank_statement_lines l join ${S}.bank_statements s on s.id = l.bank_statement_id` +
      ` where s.trust_account_id='${I}' and s.file_name='${fileName}' and l.amount = 95.00`
  );

const undo = { recorded: null, draft: null, statements: [] };
await launch();
const a = await login("Alice (Owner)");

async function openDialog() {
  await go(a, `investments?account=${F}`);
  // F is this run's own funding account: its one investment is the only row
  const rows = a.locator("main tbody tr").filter({ has: a.getByRole("button", { name: "Record interest" }) });
  eq("R", "the funding account shows one investment with Record interest", await rows.count(), 1);
  await rows.first().getByRole("button", { name: "Record interest" }).click();
  const d = a.getByTestId("record-investment-interest-dialog");
  await d.waitFor();
  await d.getByText(/Loading the investment account/).waitFor({ state: "detached", timeout: 30000 }).catch(() => {});
  await settle(a);
  return d;
}
const options = (d) => d.getByTestId("interest-line-select").locator("option").allTextContents();

try {
  note(`== set-up: funding ${F}, investment account ${I}, investment ${investmentId} (${clientName})`);
  eq("S1", "the investment account holds the placement", cashbook(I), "1000.00");

  // --- A: no draft at all -------------------------------------------------------------------
  note("== A: no reconciliation of the investment account");
  let d = await openDialog();
  eq("A1", "the dialog explains why no line is offered", (await d.getByTestId("interest-line-no-draft").innerText()).trim(), NO_DRAFT_NOTE);
  eq("A2", "only the bank advice is offered", await options(d), ["Bank advice — no statement line"]);
  await shot(a, "01-A-no-draft.png");
  await d.getByRole("button", { name: "Cancel" }).click();

  // --- B: a statement imported in the wizard but no draft yet (stopped before Review Matches) ---
  note("== B: statement S0 imported (wizard step 2), no draft");
  await go(a, `reconciliation/new?account=${I}`);
  await a.getByTestId("period-end-input").fill("2026-11-30");
  await a.getByTestId("step-next-btn").click();
  await upload(a, csv(`obs2c-s0-${stamp}.csv`, ["2026-11-20,INTEREST,OBS2C-INT,95.00,1095.00"]));
  const s0 = sql(`select id from ${S}.bank_statements where trust_account_id='${I}' and file_name='obs2c-s0-${stamp}.csv'`);
  undo.statements.push(s0);
  const s0Line = interestLine(`obs2c-s0-${stamp}.csv`);
  eq("B1", "no draft reconciliation on the investment account", sql(`select count(*) from ${S}.trust_reconciliations where trust_account_id='${I}'`), "0");
  d = await openDialog();
  eq("B2", "S0's credit is not offered; the explanation shows", [await options(d), (await d.getByTestId("interest-line-no-draft").innerText()).trim()], [["Bank advice — no statement line"], NO_DRAFT_NOTE]);
  await shot(a, "01-B-imported-no-draft.png");
  await d.getByRole("button", { name: "Cancel" }).click();
  const refused = await api("alice", "POST", `/api/trust-investments/${investmentId}/interest`, {
    entryDate: "2026-11-20", grossAmount: 100.0, presentation: "NET", bankStatementLineId: s0Line,
  });
  eq("B3", "the server refuses S0's line (409, the sentence)", [refused.status, refused.data?.detail], [409, SERVER_REFUSAL]);
  eq("B4", "nothing moved: S0's line unmatched, no entry, cashbook unchanged", [lineState(s0Line), entries(), cashbook(I)], ["UNMATCHED/null", "0", "1000.00"]);

  // --- C: the reconciliation started on S1 (the same movement, a later end date) ---------------
  note("== C: draft on S1 (Review Matches); S0 still imported, never used");
  await wizardToReview(a, I, "2026-11-30", csv(`obs2c-s1-${stamp}.csv`, ["2026-11-20,INTEREST,OBS2C-INT,95.00,1095.00", "2026-11-25,BANK FEE,OBS2C-FEE,-1.00,1094.00"]));
  const s1 = sql(`select id from ${S}.bank_statements where trust_account_id='${I}' and file_name='obs2c-s1-${stamp}.csv'`);
  undo.statements.unshift(s1);
  undo.draft = sql(`select id from ${S}.trust_reconciliations where trust_account_id='${I}' and status='DRAFT'`);
  eq("C1", "the draft uses S1", sql(`select bank_statement_id from ${S}.trust_reconciliations where id='${undo.draft}'`), s1);
  const s1Line = interestLine(`obs2c-s1-${stamp}.csv`);
  d = await openDialog();
  const values = await d.getByTestId("interest-line-select").locator("option").evaluateAll((os) => os.map((o) => o.value));
  eq("C2", "exactly S1's credit is offered (not S0's copy of the same movement)", values, ["", s1Line]);
  eq("C3", "the draft wording shows, not the explanation", [(await d.getByText(DRAFT_NOTE).count()), await d.getByTestId("interest-line-no-draft").count()], [1, 0]);
  await shot(a, "01-C-draft-line-offered.png");
  await d.getByTestId("interest-line-select").selectOption(s1Line);
  await d.getByLabel("Gross interest").fill("100");
  await d.getByRole("button", { name: "Record interest" }).click();
  await d.waitFor({ state: "hidden", timeout: 30000 });
  undo.recorded = s1Line;
  await settle(a);
  eq("C4", "recorded from S1: line RECORDED, one entry, client's 95% on the cashbook", [lineState(s1Line), entries(), cashbook(I), lineState(s0Line)], ["RECORDED/INVESTMENT_INTEREST", "1", "1095.00", "UNMATCHED/null"]);
  await shot(a, "01-C-recorded.png");
} finally {
  note("== restore (API): unmatch the recorded line, discard the draft, discard the statements");
  if (undo.recorded) await api("alice", "POST", `/api/bank-statement-lines/${undo.recorded}/unmatch`);
  if (undo.draft) await api("alice", "POST", `/api/trust-reconciliations/${undo.draft}/discard`);
  for (const s of undo.statements) await api("alice", "POST", `/api/bank-statements/${s}/discard`, { reason: "FU-95-2c OBS clean-up" });
  psql(`select status, count(*) from ${S}.bank_statements where trust_account_id='${I}' group by status`);
  note(`console/http >=400 during the run:\n  ${consoleLog.join("\n  ") || "(none)"}`);
  total();
  await close();
}
