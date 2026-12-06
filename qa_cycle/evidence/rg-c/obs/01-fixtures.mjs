// Run on stack M (main fd29bcd55, legal-za v18). Fixtures through the public API only (no SQL):
// two clients on the firm's one general trust account — one with section 86(4) money, one without.
import { ok, note, openLog, acct, state, client, check, done } from "./lib.mjs";
openLog("01-fixtures.txt");
const accounts = await ok("alice", "GET", "/api/trust-accounts");
const A = accounts.find((a) => a.isPrimary ?? a.primary) ?? accounts[0];
note(`trust accounts before: ${JSON.stringify(accounts.map((a) => [a.accountName, a.accountType]))}; using ${A.accountName} (${A.id})`);
const I4 = await ok("alice", "POST", "/api/trust-accounts", acct({ accountName: "Obs RG-c Invest", accountNumber: "5550007777", accountType: "INVESTMENT", investmentBasis: "CLIENT_INSTRUCTION" }));
const deposit = (c, amount, reference, date) => ok("alice", "POST", `/api/trust-accounts/${A.id}/transactions/deposit`, { clientId: c.id, matterId: c.m, amount, reference, description: "obs " + reference, transactionDate: date });

// one account, R20 000 in, R5 000 placed under section 86(4): general R15 000, invested R5 000, total R20 000
const si = await client("SoloInvest Client", "SoloInvest Matter");
await deposit(si, 20000, "SI-A1", "2026-11-03");
const placed = await ok("alice", "POST", `/api/trust-accounts/${A.id}/investments`, { investmentAccountId: I4.id, institution: "Nedbank", accountNumber: "INV-99887766", principal: 5000, interestRate: 0.07, depositDate: "2026-11-06", notes: "obs", investmentBasis: "CLIENT_INSTRUCTION", clientId: si.id, matterId: si.m });
check("F", "placement awaits approval with its funding row", placed.awaitingApproval === true && !!placed.depositTransactionId, { awaitingApproval: placed.awaitingApproval, depositTransactionId: placed.depositTransactionId });
await ok("bob", "POST", `/api/trust-transactions/${placed.depositTransactionId}/approve`);
// one account, R1 000 in, never invested
const pl = await client("Plain Client", "Plain Matter");
await deposit(pl, 1000, "PL-A1", "2026-11-03");

const investment = await ok("alice", "GET", `/api/trust-accounts/${A.id}/investments`).catch(() => null);
const mine = Array.isArray(investment) ? investment.find((i) => i.id === placed.id) : (investment?.content ?? []).find((i) => i.id === placed.id);
check("F", "SoloInvest's investment is active with R5 000 (API)", !!mine && Number(mine.balance ?? mine.principal) === 5000 && !mine.awaitingApproval, mine && { status: mine.status, balance: mine.balance, awaitingApproval: mine.awaitingApproval });
state.put({ A, I4, si, pl, placementId: placed.id });
note(`state: ${JSON.stringify({ A: A.id, I4: I4.id, si, pl })}`);
done();
