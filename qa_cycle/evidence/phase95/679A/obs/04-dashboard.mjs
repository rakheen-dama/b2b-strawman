import fs from "node:fs"; import path from "node:path";
import { call, ok, sql, psql, S, note, openLog, check, eq, state, results, FE, DIR } from "./lib.mjs";
import { launch, login, shot, txt, consoleLog } from "./browser.mjs";
openLog("04-dashboard.log"); const st = state.get(); const { A, B, X, I3, I4, foreign } = st;
const LA = "Mathebula & Partners Trust Account · ••••6789", LB = "Obs B Trust · ••••2222", LX = "Obs X Closed · ••••7777";
const D = `${FE}/org/e2e-test-org/trust-accounting`;
const n = (s) => Number(String(s).replace(/[^\d,-]/g, "").replace(",", "."));
await launch(); const p = await login("Alice (Owner)"); await p.waitForLoadState("networkidle");
const bodies = []; // every document / RSC response of the page
const track = (pg) => pg.on("response", async (r) => { const t = r.headers()["content-type"] ?? ""; if (r.url().startsWith(FE) && /html|x-component|json/.test(t)) { try { bodies.push({ url: r.url(), t, body: await r.text() }); } catch {} } });
track(p);
const settle = async () => { await p.waitForLoadState("networkidle"); await p.waitForTimeout(700); };
async function go(q = "") { await p.goto(D + q); await p.getByRole("heading", { level: 1, name: "Trust Accounting", exact: true }).waitFor({ timeout: 60000 }); await settle(); }
const card = async (label) => (await txt(p.getByTestId("summary-cards").locator("[data-slot]").filter({ hasText: new RegExp("^" + label) }).first())).split("\n").map((s) => s.trim()).filter(Boolean);
async function view() {
  const t = (await txt(p.getByTestId("summary-cards"))).split("\n").map((s) => s.trim()).filter(Boolean);
  const at = (l) => t[t.indexOf(l) + 1];
  const trend = p.getByTestId("trust-balance-trend"); await trend.scrollIntoViewIfNeeded();
  const b = trend.getByRole("button", { name: /View as table/ }); await b.or(trend.getByRole("button", { name: /Hide table/ })).first().waitFor({ timeout: 20000 }); if (await b.count()) await b.click();
  const rows = await trend.locator("tbody tr").evaluateAll((r) => r.map((x) => [...x.cells].map((c) => c.innerText.trim())));
  const refs = await p.getByRole("table", { name: "Recent trust transactions" }).locator("tbody tr").evaluateAll((r) => r.map((x) => x.cells[1].innerText.trim())).catch(() => []);
  const noTx = await p.getByText("No transactions recorded yet", { exact: true }).count();
  return { chip: (await txt(p.getByTestId("trust-account-chip"))).replace(/\s*\n\s*/g, " | "), cash: n(at("Trust Balance")), cashName: t.find((x) => x.endsWith("cashbook balance")), creditors: n((t.find((x) => x.startsWith("Trust creditors")) ?? "").replace("Trust creditors", "")), active: n(at("Active Clients")), pending: n(at("Pending Approvals")), recon: t.slice(t.indexOf("Reconciliation") + 1, t.indexOf("Reconciliation") + 3).join(" | "), trend: rows.map((r) => [r[0].replace(" (to date)", ""), n(r[1]), n(r[2])]), refs: noTx ? [] : refs };
}
function db(id) {
  const one = (q) => Number(sql(q));
  const months = sql(`select to_char(m,'Mon YYYY'), (select coalesce(sum(cashbook_effect),0) from ${S}.trust_transactions t where t.trust_account_id='${id}' and posted_at is not null and transaction_date < m + interval '1 month'), (select coalesce(sum(ledger_effect),0) from ${S}.trust_transactions t where t.trust_account_id='${id}' and posted_at is not null and transaction_date < m + interval '1 month') from generate_series('2026-01-01'::timestamp,'2026-12-01','1 month') m`).split("\n").map((l) => { const [a, b, c] = l.split(" | "); return [a, Number(b), Number(c)]; });
  return { cash: one(`select coalesce(sum(cashbook_effect),0) from ${S}.trust_transactions where trust_account_id='${id}' and posted_at is not null`), creditors: one(`select coalesce(sum(ledger_effect),0) from ${S}.trust_transactions where trust_account_id='${id}' and posted_at is not null`), pending: one(`select count(*) from ${S}.trust_transactions where trust_account_id='${id}' and status='AWAITING_APPROVAL'`), recon: sql(`select period_end||' '||status from ${S}.trust_reconciliations where trust_account_id='${id}' order by period_end desc limit 1`), refs: sql(`select reference from ${S}.trust_transactions where trust_account_id='${id}' order by transaction_date desc, created_at desc limit 10`).split("\n").filter(Boolean), trend: months };
}
async function compare(tag, id, label) {
  const v = await view(), d = db(id);
  note(`  ${tag} screen ${JSON.stringify({ ...v, trend: v.trend.slice(-5) })}\n  ${tag} psql   ${JSON.stringify({ ...d, trend: d.trend.slice(-5) })}`);
  eq(`${tag}.chip`, "chip", v.chip, label);
  eq(`${tag}.tiles`, "Trust Balance / creditors / pending = psql", [v.cash, v.creditors, v.pending], [d.cash, d.creditors, d.pending]);
  eq(`${tag}.trend`, "trend table, 12 months, cashbook and creditors = psql", v.trend, d.trend);
  eq(`${tag}.recent`, "recent transactions = psql newest 10 (as sets)", [...v.refs].sort(), [...d.refs].sort());
  const api = (await call("alice", "GET", `/api/dashboard/trust-position?accountId=${id}`, undefined, { quiet: true })).data;
  eq(`${tag}.api`, "GET trust-position accountId = screen", [api.trustAccountId, Number(api.cashbookBalance), api.pendingApprovalCount], [id, v.cash, v.pending]);
  const sum = api.accounts; check(`${tag}.recon`, "Reconciliation tile", d.recon ? /31 Oct 2026, in draft/.test(v.recon) : v.recon.startsWith("Not yet reconciled"), `${v.recon} / psql "${d.recon}"`);
  const links = await p.locator("main a").evaluateAll((a) => a.map((x) => [x.innerText.trim(), x.getAttribute("href")]));
  return { v, links };
}
const sw = p.getByTestId("trust-account-switcher");
async function options() { await sw.click(); await p.getByRole("option").first().waitFor(); const o = await p.getByRole("option").evaluateAll((e) => e.map((x) => x.innerText.replace(/\s*\n\s*/g, " | ").trim())); return o; }
async function choose(re) { await sw.click(); await p.getByRole("option", { name: re }).click(); await settle(); }
const notice = async () => ((await p.getByTestId("trust-account-notice").count()) ? await txt(p.getByTestId("trust-account-notice")) : null);

note("== 1 no param"); await go(); eq("1a", "URL not rewritten", p.url(), D);
eq("1b", "switcher accessible name 'Trust account', value A", [await p.getByRole("combobox", { name: "Trust account", exact: true }).count(), await txt(sw)], [1, LA]);
eq("1c", "no notice", await notice(), null);
const r1 = await compare("1", A.id, LA); await p.evaluate(() => scrollTo(0, 0)); await shot(p, "01-dashboard-a.png");
eq("1d", "options (closed hidden, investment absent)", await options(), [`${LA} | General | Primary`, `${LB} | General`]); await shot(p, "02-switcher-open.png"); await p.keyboard.press("Escape");
note("== 2 switch to B"); await choose(/Obs B Trust/); await p.waitForURL(/account=/);
eq("2a", "URL", p.url(), `${D}?account=${B.id}`); const r2 = await compare("2", B.id, LB); await p.evaluate(() => scrollTo(0, 0)); await shot(p, "03-dashboard-b.png");
note("== 4 links from B"); const L = r2.links.filter(([t]) => ["Client Ledgers", "Record Transaction", "View all"].includes(t));
eq("4a", "Client Ledgers / Record Transaction / View all carry account=B", L.map(([t, h]) => [t, h]), [["Client Ledgers", `/org/e2e-test-org/trust-accounting/client-ledgers?account=${B.id}`], ["Record Transaction", `/org/e2e-test-org/trust-accounting/transactions?account=${B.id}`], ["View all", `/org/e2e-test-org/trust-accounting/transactions?account=${B.id}`]]);
note("== 5 integrity links"); const il = await p.locator('[data-testid="trust-integrity-card"] a').evaluateAll((a) => a.map((x) => [x.innerText, x.getAttribute("href")]));
eq("5a", "integrity links carry the flagged account", il.map(([t, h]) => [t, h.replace("/org/e2e-test-org/trust-accounting/", "")]), [["b-oct.csv", `reconciliation?account=${B.id}`], ["b-nov.csv", `reconciliation?account=${B.id}`], ["Legal Practitioners' Fidelity Fund — interest and charges", `other-creditors?account=${B.id}`], ["CASH DEPOSIT BRANCH 0045", `other-creditors?account=${B.id}`], ["i4-nov.csv", `reconciliation?account=${I4.id}`]]);
await p.getByTestId("trust-integrity-card").scrollIntoViewIfNeeded(); await shot(p, "04-integrity-links.png");
note("== 3 reload, new tab, history");
await p.reload(); await settle(); eq("3a", "reload keeps B", [p.url(), await txt(p.getByTestId("trust-account-chip"))], [`${D}?account=${B.id}`, LB]);
const p2 = await p.context().newPage(); await p2.goto(`${D}?account=${B.id}`); await p2.getByTestId("trust-account-chip").waitFor(); eq("3b", "shared link in a new tab", await txt(p2.getByTestId("trust-account-chip")), LB); await p2.close();
await p.getByRole("link", { name: "Client Ledgers", exact: true }).last().click(); await p.waitForURL(/client-ledgers/); await settle(); eq("3c", "Client Ledgers opened with account=B", p.url(), `${D}/client-ledgers?account=${B.id}`);
await p.goBack(); await settle(); eq("3d", "back restores account=B", [p.url(), await txt(p.getByTestId("trust-account-chip")), await txt(sw)], [`${D}?account=${B.id}`, LB, LB]);
await p.goForward(); await settle(); eq("3e", "forward", p.url(), `${D}/client-ledgers?account=${B.id}`); await p.goBack(); await settle(); eq("3f", "back again", [p.url(), await txt(sw)], [`${D}?account=${B.id}`, LB]);
await p.goto(`${FE}/org/e2e-test-org/dashboard`); await settle(); await p.goto(D); await settle(); await choose(/Obs B Trust/); await choose(/Mathebula/); eq("3g", "switch B then A: URL carries account=A", p.url(), `${D}?account=${A.id}`);
await p.goBack(); await settle(); eq("3h", "replace: back leaves to the page before (D-53)", p.url(), `${FE}/org/e2e-test-org/dashboard`); await p.goForward(); await settle(); eq("3i", "forward restores account=A", [p.url(), await txt(sw)], [`${D}?account=${A.id}`, LA]);
await choose(/Mathebula/); eq("3j", "choosing the current value does nothing", p.url(), `${D}?account=${A.id}`);
note("== 6 notices"); const U = `That trust account isn't available here. Showing ${LA}.`;
const rnd = "11111111-2222-4333-8444-555555555555";
for (const [id, q, want, w2] of [["6a random uuid", `?account=${rnd}`, U, LA], ["6b foreign org's account", `?account=${foreign}`, U, LA], ["6c investment I4", `?account=${I4.id}`, U, LA], ["6d all", "?account=all", U, LA], ["6e garbage", "?account=%3Cscript%3Ealert(1)%3C/script%3E", U, LA], ["6f array a,b", `?account=${B.id}&account=${A.id}`, null, LB], ["6g array garbage,B", `?account=zzz&account=${B.id}`, U, LA], ["6h empty", "?account=", null, LA], ["6i very long", "?account=" + "x".repeat(1500), U, LA], ["6j upper-case B id", `?account=${B.id.toUpperCase()}`, "any", "any"]]) {
  bodies.length = 0; const before = consoleLog.length; await go(q); const got = [await notice(), await txt(p.getByTestId("trust-account-chip"))];
  if (want === "any") note(`  ${id}: ${JSON.stringify(got)}`); else eq(id, "notice + chip", got, [want, w2]);
  if (id.startsWith("6b")) { await p.waitForTimeout(300); const hit = bodies.filter((b) => /ForeignFirm|9998887776|tenant_ff/.test(b.body)); eq("6b2", "nothing of the foreign organisation in any response", [bodies.length > 0, hit.map((h) => h.url)], [true, []]); check("6b3", "backend refuses the foreign id (404)", (await call("alice", "GET", `/api/dashboard/trust-position?accountId=${foreign}`)).status === 404 && (await call("alice", "GET", `/api/dashboard/trust-balance-trend?accountId=${foreign}`)).status === 404); }
  if (id.startsWith("6a")) { eq("6a2", "notice role status", await p.getByTestId("trust-account-notice").getAttribute("role"), "status"); await shot(p, "05-notice-unavailable.png"); const l = await p.getByRole("link", { name: "Record Transaction", exact: true }).getAttribute("href"); eq("6a3", "links carry the account shown, not the requested one", l, `/org/e2e-test-org/trust-accounting/transactions?account=${A.id}`); }
  if (consoleLog.length > before) note("  console: " + JSON.stringify(consoleLog.slice(before)));
}
note("== 7 closed X"); await go(`?account=${X.id}`);
eq("7a", "notice, chip + Closed badge", [await notice(), (await txt(p.getByTestId("trust-account-chip"))).replace(/\s*\n\s*/g, " | ")], [`${LX} is closed. Its history is read-only.`, `${LX} | Closed`]);
eq("7b", "Record Transaction absent, Client Ledgers present", [await p.getByRole("link", { name: "Record Transaction", exact: true }).count(), await p.locator(`main a[href$="client-ledgers?account=${X.id}"]`).count()], [0, 1]);
await compare("7", X.id, `${LX} | Closed`); await p.evaluate(() => scrollTo(0, 0)); await shot(p, "06-notice-closed.png");
eq("7c", "switcher lists X though closed hidden", await options(), [`${LA} | General | Primary`, `${LB} | General`, `${LX} | General | Closed`]); await p.keyboard.press("Escape");
note("== 8 toggle"); await go(); const tg = p.getByTestId("trust-account-show-closed"); eq("8a", "toggle named, off", [await p.getByRole("switch", { name: "Show closed accounts", exact: true }).count(), await tg.isChecked()], [1, false]);
await tg.click(); await settle(); eq("8b", "closed=1, X listed with Closed badge", [p.url(), await options()], [`${D}?closed=1`, [`${LA} | General | Primary`, `${LB} | General`, `${LX} | General | Closed`]]); await shot(p, "07-closed-toggle-open.png"); await p.keyboard.press("Escape");
await choose(/Obs X Closed/); eq("8c", "switch to X keeps closed=1", [p.url(), await notice()], [`${D}?closed=1&account=${X.id}`, `${LX} is closed. Its history is read-only.`]);
await choose(/Obs B Trust/); eq("8d", "back to B", [p.url(), await notice()], [`${D}?closed=1&account=${B.id}`, null]); await tg.click(); await settle(); eq("8e", "off again", [p.url(), await options()], [`${D}?account=${B.id}`, [`${LA} | General | Primary`, `${LB} | General`]]); await p.keyboard.press("Escape");
await go(`?closed=1&closed=0&account=${B.id}`); eq("8f", "closed=1&closed=0: first wins", await tg.isChecked(), true);
note("== keyboard"); await go(); await sw.focus(); await p.keyboard.press("Enter"); await p.getByRole("option").first().waitFor(); await p.keyboard.press("ArrowDown"); await p.keyboard.press("Enter"); await settle(); eq("8k", "keyboard switch to B", p.url(), `${D}?account=${B.id}`);
note("== 9 payload (HB-10)"); bodies.length = 0; await go(`?account=${B.id}`); await choose(/Mathebula/); await p.waitForTimeout(800);
for (const [nm, num] of [["A", "0123456789"], ["B", "5550002222"], ["I3", "5550003333"], ["I4", "5550004444"], ["X", "5550007777"]]) { const hit = bodies.filter((b) => b.body.includes(num)); eq("9 " + nm, `dashboard: full number of ${nm} in ${bodies.length} html/rsc/json responses`, hit.map((h) => [h.url.replace(FE, ""), h.body.slice(Math.max(0, h.body.indexOf(num) - 120), h.body.indexOf(num) + 40)]), []); }
fs.writeFileSync(path.join(DIR, "04-console.log"), consoleLog.join("\n") + "\n"); eq("23a", "console errors / warnings / http >= 400", consoleLog, []);
note(`TOTAL ${results.filter((r) => r.pass).length}/${results.length}`); process.exit(0);
