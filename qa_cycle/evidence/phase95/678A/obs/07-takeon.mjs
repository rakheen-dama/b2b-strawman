// (9) the take-on bound of the opened date: a minimal trust take-on (one unidentified deposit) through the public API.
import { call, ok, note, openLog, eq, problem, acct, results, state } from "./lib.mjs";
openLog("07-takeon.log");
const st = state.get();
let T = st.T ?? (st.T = await ok("alice", "POST", "/api/trust-accounts", acct({ accountName: "Obs T Taken on", accountNumber: "5550007788", openedDate: "2026-08-01" }), { quiet: true })); state.put(st);
const csv = new FormData();
csv.append("file", new Blob(["Date received,Bank reference,Description,Amount,Previous system ID\n31/08/2026,OBS REF 1,OBS UNIDENTIFIED,100.00,OBS-U1\n"], { type: "text/csv" }), "unident.csv");
csv.append("dataset", "TRUST_POSITION"); csv.append("section", "UNIDENTIFIED_DEPOSITS"); csv.append("trustAccountId", T.id); csv.append("name", "Obs take-on");
const tpl = await call("bob", "GET", "/api/take-on/templates/TRUST_POSITION?section=UNIDENTIFIED_DEPOSITS");
const up = await ok("bob", "POST", "/api/take-on/batches", undefined, { form: csv });
const bid = up.batch.id, sid = (up.source ?? up.batch.sources[0]).id;
const pv = await ok("bob", "GET", `/api/take-on/batches/${bid}/sources/${sid}/preview`);
await ok("bob", "PUT", `/api/take-on/batches/${bid}/sources/${sid}/mapping`, { targets: pv.suggestedTargets, customFields: {}, parked: [], defaults: {}, parseOptions: pv.detectedOptions });
await ok("bob", "PUT", `/api/take-on/batches/${bid}/position`, { cutoverDate: "2026-08-31", bankBalance: 100, outstandingDepositsTotal: 0, outstandingPaymentsTotal: 0, cashbookBalance: 100, fundLedgerBalance: 0, investedTotal: 0 });
const v = await ok("bob", "POST", `/api/take-on/batches/${bid}/validate`);
const rows = await call("bob", "GET", `/api/take-on/batches/${bid}/rows`);
const rev = await ok("alice", "GET", `/api/take-on/batches/${bid}/sign-off-review`);
await ok("alice", "POST", `/api/take-on/batches/${bid}/sign-off`, { validationHash: rev.validationHash ?? v.validationHash, statementVersion: rev.statementVersion ?? "TAKEON-SIGNOFF-v1", declarationAccepted: true });
await ok("bob", "POST", `/api/take-on/batches/${bid}/commit`, { validationHash: v.validationHash });
let b; for (let i = 0; i < 40; i++) { b = await ok("bob", "GET", `/api/take-on/batches/${bid}`, undefined, { quiet: true }); if (b.status !== "COMMITTING") break; await new Promise((r) => setTimeout(r, 2000)); }
note("  batch " + b.status);
const t = await ok("alice", "GET", `/api/trust-accounts/${T.id}`); 
eq("9h", "account taken on", t.takeOnCutoverDate, "2026-08-31");
problem("9i", "opened date after the take-on date", await call("alice", "PUT", `/api/trust-accounts/${T.id}`, { openedDate: "2026-09-15" }), 400, "Cannot update trust account", "The account was taken on at 31 August 2026. The opened date can't be after the take-on date.");
eq("9j", "opened date moved earlier, accepted", (await call("alice", "PUT", `/api/trust-accounts/${T.id}`, { openedDate: "2026-07-15" })).data?.openedDate, "2026-07-15");
eq("9k", "an unidentified deposit taken on blocks the close", (await call("alice", "GET", `/api/trust-accounts/${T.id}/close-check`)).data.blockers.map((x) => x.kind), ["UNIDENTIFIED_DEPOSITS", "CASHBOOK"]);
note(`TOTAL ${results.filter((x) => x.pass).length}/${results.length}`);
