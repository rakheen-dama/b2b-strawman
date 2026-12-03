// FU-95-3 OBS: the printed Client Ledger Statement names the client and the trust account
// ("{name} · ••••{last4}", never the full number), from the client ledger card's Print Statement on
// the firm's second account and from Reports (PDF and CSV). Set-up (a second banking account and a
// deposit on it for an existing client) through the public API; observations through the browser;
// psql read-only. Exits non-zero when any check fails.
//
// State: the run adds one banking account and one deposit to the e2e stack. Nothing that existed
// before is changed; the stack is torn down (volumes removed) by the next suite's e2e-down.sh.
import { execFileSync } from "node:child_process";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import {
  DIR, api, check, eq, sql, psql, S, note, openLog, total, results, consoleLog,
  launch, close, login, shot, go, settle, T,
} from "./lib.mjs";

openLog("01-client-ledger-statement.log");
note(`run at ${new Date().toISOString()} on the e2e stack (schema ${S})`);

const M2 = path.join(os.homedir(), ".m2/repository");
const CP = [
  "org/apache/pdfbox/pdfbox/3.0.3/pdfbox-3.0.3.jar",
  "org/apache/pdfbox/pdfbox-io/3.0.3/pdfbox-io-3.0.3.jar",
  "org/apache/pdfbox/fontbox/3.0.3/fontbox-3.0.3.jar",
  "commons-logging/commons-logging/1.3.6/commons-logging-1.3.6.jar",
].map((j) => path.join(M2, j)).join(":");
/** The PDF's text in reading order (saved beside it as .txt) and page 1 as a PNG. */
function pdfText(file) {
  const png = file.replace(/\.pdf$/, "-page1.png");
  const out = execFileSync("java", ["-cp", CP, path.join(DIR, "PdfText.java"), file, png]).toString();
  fs.writeFileSync(file + ".txt", out);
  return out;
}

const stamp = Date.now().toString(36).slice(-5).toUpperCase();
const B_NAME = `Obs FU3 Conveyancing ${stamp}`;
const B_NUMBER = `6209${String(Date.now() % 1e7).padStart(7, "0")}`;
const B_LABEL = `${B_NAME} · ••••${B_NUMBER.slice(-4)}`;
const REF = `OBS-FU3-${stamp}`;
const today = new Date().toISOString().slice(0, 10);

// The firm's primary account (A) and an existing active client with a matter
const [A, A_NAME] = sql(
  `select id, account_name from ${S}.trust_accounts where is_primary and status='ACTIVE' limit 1`
).split(" | ");
const [clientId, matterId, clientName] = sql(
  `select c.id, p.id, c.name from ${S}.customers c join ${S}.projects p on p.customer_id = c.id` +
    ` where c.lifecycle_status = 'ACTIVE' and p.status = 'ACTIVE' order by c.created_at limit 1`
).split(" | ");
note(`account A (primary) ${A} "${A_NAME}"; client ${clientId} "${clientName}"`);

const B = (
  await api("alice", "POST", "/api/trust-accounts", {
    accountName: B_NAME, accountNumber: B_NUMBER, bankName: "Standard Bank", branchCode: "051001",
    accountType: "GENERAL", requireDualApproval: false, openedDate: "2026-09-01",
  })
).data.id;
await api("alice", "POST", `/api/trust-accounts/${B}/transactions/deposit`, {
  clientId, matterId, amount: 1234.56, reference: REF, description: "FU3 deposit",
  transactionDate: "2026-11-02",
});
psql(
  `select a.account_name, a.is_primary, count(t.id), coalesce(sum(t.ledger_effect),0) from ${S}.trust_accounts a` +
    ` left join ${S}.trust_transactions t on t.trust_account_id=a.id and t.customer_id='${clientId}' and t.posted_at is not null` +
    ` where a.status='ACTIVE' and a.account_type='GENERAL' group by a.account_name, a.is_primary order by a.is_primary desc, a.account_name`
);

/** The statement checks every output shares: client, masked account, no full number, not A. */
function headerChecks(id, what, body) {
  check(`${id}a`, `${what} names the client`, body.includes(`Client: ${clientName}`));
  check(`${id}b`, `${what} names account B, masked`, body.includes(`Trust account: ${B_LABEL}`), B_LABEL);
  check(`${id}c`, `${what} never shows B's full number`, !body.includes(B_NUMBER));
  check(`${id}d`, `${what} does not name account A`, !body.includes(A_NAME));
  check(`${id}e`, `${what} carries B's deposit row`, body.includes(REF));
}

let failed = null;
await launch();
try {
  const p = await login("Alice (Owner)");

  // 1. The client ledger card on account B → Print Statement
  await go(p, `client-ledgers/${clientId}?account=${B}`);
  await shot(p, "01-ledger-card-account-B.png");
  const chip = await p.locator("main").first().innerText();
  check("1.0", "the card is on account B", chip.includes(B_NAME), B_NAME);
  await p.getByTestId("statement-date-from").fill("2026-11-01");
  await p.getByTestId("statement-date-to").fill(today);
  const [dl1] = await Promise.all([
    p.waitForEvent("download", { timeout: 60000 }),
    p.getByTestId("print-statement-btn").click(),
  ]);
  const cardPdf = path.join(DIR, "01-card-print-statement.pdf");
  await dl1.saveAs(cardPdf);
  const cardText = pdfText(cardPdf);
  note("  card PDF first lines:\n    " + cardText.split("\n").slice(0, 8).join("\n    "));
  headerChecks("1", "card PDF", cardText);
  check("1f", "card PDF keeps the period line", /Period: 2026-11-01 to \d{4}-\d{2}-\d{2}/.test(cardText));
  // The table header is upper-cased by the template's CSS, so the order is checked case-blind
  // Run 1 looked for the CSV's "Running Balance"; the PDF's column header reads "Balance"
  const order = ["Client Ledger Statement", `Client: ${clientName}`, "Trust account:", "Period:", "Date Reference Type"];
  const idx = order.map((s) => cardText.toLowerCase().indexOf(s.toLowerCase()));
  check("1g", "header order: title, client, account, period, then the table", idx.every((v, i) => v >= 0 && (i === 0 || v > idx[i - 1])), idx);

  // 2. Reports → Client Ledger Statement: account B, the client, the period → run, PDF, CSV
  await go(p, `${T.replace("/trust-accounting", "")}/reports/client-ledger-statement`);
  await p.locator("#param-trust_account_id").click();
  await p.getByPlaceholder(/Search trust accounts/i).fill(B_NAME);
  await p.getByRole("option", { name: new RegExp(B_NAME) }).first().click();
  await p.locator("#param-customer_id").click();
  await p.getByPlaceholder(/Search /i).last().fill(clientName);
  await p.getByRole("option", { name: new RegExp(clientName.replace(/[.*+?^${}()|[\]\\]/g, "\\$&")) }).first().click();
  await p.locator("#param-dateFrom").fill("2026-11-01");
  await p.locator("#param-dateTo").fill(today);
  await p.getByRole("button", { name: "Run Report", exact: true }).click();
  await p.getByText(REF).first().waitFor({ timeout: 60000 });
  await settle(p);
  await shot(p, "02-reports-run-account-B.png");

  const [dl2] = await Promise.all([
    p.waitForEvent("download", { timeout: 60000 }),
    p.getByRole("button", { name: "Export PDF" }).click(),
  ]);
  const repPdf = path.join(DIR, "02-reports-export.pdf");
  await dl2.saveAs(repPdf);
  const repText = pdfText(repPdf);
  headerChecks("2", "Reports PDF", repText);

  const [dl3] = await Promise.all([
    p.waitForEvent("download", { timeout: 60000 }),
    p.getByRole("button", { name: "Export CSV" }).click(),
  ]);
  const repCsv = path.join(DIR, "03-reports-export.csv");
  await dl3.saveAs(repCsv);
  const csvText = fs.readFileSync(repCsv, "utf8");
  const lines = csvText.split(/\r?\n/);
  note("  CSV:\n    " + lines.join("\n    "));
  headerChecks("3", "CSV", csvText);
  eq("3f", "CSV line 1 is the report name", lines[0], "# Client Ledger Statement");
  check("3g", "CSV line 3 is the parameters", lines[2].startsWith("# Parameters: "));
  eq("3h", "CSV line 4 is the client", lines[3], `# Client: ${clientName}`);
  eq("3i", "CSV line 5 is the account", lines[4], `# Trust account: ${B_LABEL}`);
  eq("3j", "CSV column row unchanged", lines[5], "Date,Reference,Type,Description,Debit,Credit,Running Balance");
  const row = lines.find((l) => l.includes(REF)) ?? "";
  check("3k", "CSV row: credit 1234.56, running balance 1234.56", row.endsWith(",0.00,1234.56,1234.56"), row);

  // 4. Figures: the statement's closing figure is the API's ledger balance of the client on B
  const ledger = (await api("alice", "GET", `/api/trust-accounts/${B}/client-ledgers/${clientId}`)).data;
  eq("4a", "client ledger balance on B (API)", Number(ledger.balance), 1234.56);
  check("4b", "card PDF shows R 1 234,56", /R\s1\s234,56/.test(cardText.replace(/ /g, " ")));

  check("5", "no console errors or HTTP >= 400 in the browser", consoleLog.length === 0, consoleLog);
} catch (e) {
  failed = e;
  note(`ERROR ${e.stack}`);
} finally {
  await close();
}
total();
process.exit(failed || results.some((r) => !r.pass) ? 1 : 0);
