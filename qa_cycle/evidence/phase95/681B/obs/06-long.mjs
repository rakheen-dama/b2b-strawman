// A client with realistic long names and large amounts, no unbroken 60-character word: accounts A, L (100 characters), N (one 24-character word), P "Attorneys Business Trust"
import { ok, acct, state, sql, S, note } from "./lib.mjs"; import * as K from "./common.mjs"; const { q } = K; const st = state.get();
const N = await ok("alice", "POST", "/api/trust-accounts", acct({ openedDate: "2026-01-08", accountName: "Vandermerwe-Mahlangu-Nkosi Conveyancingdepartment Trust", accountNumber: "9990004321" }), q);
const long = await K.client("Long Client", { m: "Long Matter" }); const { A, L, I4 } = st;
const dep = (a, amt, ref, date, description) => ok("alice", "POST", `/api/trust-accounts/${a.id}/transactions/deposit`, { clientId: long.id, matterId: long.m, amount: amt, reference: ref, description, transactionDate: date }, q);
await dep(L, 12345678.9, "DEPOSIT/2026/000123456", "2026-09-28", "Deposit on instruction of the purchaser in terms of clause 3.2 of the deed of sale, Erf 1234 Constantia");
await dep(A, 98765432.1, "LG-A1", "2026-09-29", "Purchase price"); await dep(N, 111222333.44, "LG-N1", "2026-09-30", "Guarantee");
const p = await ok("alice", "POST", `/api/trust-accounts/${L.id}/investments`, { investmentAccountId: I4.id, institution: "Standard Bank of South Africa Limited", accountNumber: "INV-1", principal: 10000000, interestRate: 0.07, depositDate: "2026-10-07", notes: "obs", investmentBasis: "CLIENT_INSTRUCTION", clientId: long.id, matterId: long.m }, q);
await ok("bob", "POST", `/api/trust-transactions/${sql(`select id from ${S}.trust_transactions where status='AWAITING_APPROVAL' and customer_id='${long.id}'`)}/approve`, undefined, q);
await ok("alice", "POST", `/api/trust-investments/${p.id}/interest`, { entryDate: "2026-10-31", grossAmount: 1234567.89, presentation: "NET" }, q);
state.put({ ...st, N, long }); note("done");
