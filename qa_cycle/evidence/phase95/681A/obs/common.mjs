// 681A readers: Trust tab, hero tile, figures from psql (two independent sources).
import { sql, S, FE, note, eq, call, ok } from "./lib.mjs";
import { txt } from "./browser.mjs";
export const O = `${FE}/org/e2e-test-org`, T = `${O}/trust-accounting`;
export const LA = "Mathebula & Partners Trust Account · ••••6789", LB = "Obs B Trust · ••••2222", LS = "Obs S Section 86 · ••••9999";
export const q = { quiet: true };
export const settle = async (p) => { await p.waitForLoadState("networkidle").catch(() => {}); await p.waitForTimeout(500); };
export const flat = (s) => s.replace(/[  ]/g, " ").replace(/\s*\n+\s*/g, " | ").trim();
export const one = async (l) => ((await l.count()) ? flat(await txt(l.first())) : null);
/** "R 149 500,00" as the product prints it. */
export const zar = (n) => { const [i, d] = Math.abs(n).toFixed(2).split("."); return `${n < 0 ? "-" : ""}R ${i.replace(/\B(?=(\d{3})+$)/g, " ")},${d}`; };
export const card = (p) => p.getByTestId("trust-balance-card");
export async function tab(p, kind, id) { await p.goto(`${O}/${kind}/${id}?tab=trust`); await ready(p); }
export async function ready(p) { await card(p).waitFor({ timeout: 60000 }); for (let i = 0; i < 60 && (await card(p).getByText("Loading trust balance").count()); i++) await p.waitForTimeout(250); await settle(p); }
export const head = (p) => one(card(p).getByTestId("trust-balance-primary"));
export const badge = async (p) => flat(await txt(card(p).locator('[data-slot="card-header"]'))).split(" | ").slice(1);
/** rows of the tab: {label, closed, client, General, Invested, Total, href, aria} */
export const tabRows = (p) => card(p).locator('[data-testid^="trust-account-row-"]').evaluateAll((els) => els.map((e) => { const f = (s) => s.replace(/[  ]/g, " ").trim(); const a = e.querySelector("a"); const d = {}; e.querySelectorAll("dl > div").forEach((x) => (d[f(x.querySelector("dt").innerText)] = f(x.querySelector("dd").innerText))); return { id: e.dataset.testid.replace("trust-account-row-", ""), label: f(e.querySelector("span").innerText), closed: [...e.querySelectorAll("*")].some((x) => x.children.length === 0 && x.innerText?.trim() === "Closed"), client: e.querySelector(":scope > p")?.innerText.trim() ?? null, ...d, link: a?.innerText.trim() ?? null, aria: a?.getAttribute("aria-label") ?? null, href: a?.getAttribute("href") ?? null }; }));
export const clientLines = async (p) => (await card(p).getByTestId("trust-balance-client-line").allInnerTexts()).map(flat);
export const acctChooser = (p) => card(p).getByTestId("trust-tab-account-chooser");
export const clientChooser = (p) => card(p).getByTestId("trust-tab-client-chooser");
export async function options(p, c) { await c.click(); const o = (await p.getByRole("option").allInnerTexts()).map(flat); await p.keyboard.press("Escape"); await p.getByRole("option").first().waitFor({ state: "detached" }).catch(() => {}); return o; }
export async function choose(p, c, name) { await c.click(); await p.getByRole("option", { name, exact: true }).click(); await p.waitForTimeout(300); }
export const buttons = async (p) => (await card(p).locator("button:not([role=combobox])").allInnerTexts()).map((x) => x.trim());
export const dlg = (p, title) => p.getByRole("dialog", { name: title, exact: true });
export async function openDlg(p, btn, title = btn) { await card(p).getByRole("button", { name: btn, exact: true }).click(); const d = dlg(p, title); await d.waitFor(); return d; }
export const line = (d) => one(d.getByTestId("dialog-account-line"));
export const combos = (d) => d.locator("[role=combobox]").evaluateAll((e) => e.map((x) => [x.dataset.testid ?? "", x.innerText.trim(), x.disabled]));
export async function fill(d, { amount, ref, date }) { await d.getByLabel("Amount", { exact: true }).fill(String(amount)); await d.getByLabel("Reference", { exact: true }).fill(ref); if (date) await d.getByLabel("Transaction Date").fill(date); }
export async function pickMatter(p, d, kind, re) { const m = d.getByTestId(`trust-${kind}-matter-trigger`); for (let i = 0; i < 40 && !(await m.isEnabled()); i++) await p.waitForTimeout(250); await m.click(); await p.getByRole("option", { name: re }).first().click(); }
export async function submit(p, d, name) { await d.getByRole("button", { name, exact: true }).click(); let closed = true; try { await d.waitFor({ state: "hidden", timeout: 20000 }); } catch { closed = false; note("   DIALOG STILL OPEN: " + flat(await txt(d))); } await settle(p); return closed; }
/** what was posted under a reference: account | client | matter | type | amount | status */
export const posted = (ref) => sql(`select a.account_name, c.name, coalesce(pr.name,'-'), t.transaction_type, t.amount, t.status from ${S}.trust_transactions t join ${S}.trust_accounts a on a.id=t.trust_account_id left join ${S}.customers c on c.id=t.customer_id left join ${S}.projects pr on pr.id=t.project_id where t.reference='${ref}' order by t.created_at`).split("\n").filter(Boolean);
/** client figures from psql: posting effects, invested attributed to the funding account. */
export const clientFig = (c) => sql(`select a.id, a.account_name||' · ••••'||right(a.account_number,4), a.status, coalesce(sum(t.ledger_effect) filter (where t.ledger='CLIENT'),0), coalesce(sum(t.ledger_effect) filter (where t.ledger='CLIENT_INVESTMENT'),0) from ${S}.trust_transactions t left join ${S}.trust_investments i on i.id=t.investment_id and t.ledger='CLIENT_INVESTMENT' join ${S}.trust_accounts a on a.id=coalesce(i.trust_account_id,t.trust_account_id) where t.customer_id='${c}' and t.ledger in ('CLIENT','CLIENT_INVESTMENT') and t.posted_at is not null group by a.id order by a.is_primary desc, a.opened_date, a.id`).split("\n").filter(Boolean).map((l) => { const [id, label, st, g, i] = l.split(" | "); return { id, label, closed: st === "CLOSED", g: +g, i: +i, t: +(+g + +i).toFixed(2) }; });
export const matterFig = (m) => sql(`select a.id, a.account_name||' · ••••'||right(a.account_number,4), c.id, c.name, coalesce(sum(t.ledger_effect) filter (where t.ledger='CLIENT'),0) g, coalesce(sum(t.ledger_effect) filter (where t.ledger='CLIENT_INVESTMENT'),0) i from ${S}.trust_transactions t left join ${S}.trust_investments v on v.id=t.investment_id and t.ledger='CLIENT_INVESTMENT' join ${S}.trust_accounts a on a.id=coalesce(v.trust_account_id,t.trust_account_id) join ${S}.customers c on c.id=t.customer_id where t.project_id='${m}' and t.ledger in ('CLIENT','CLIENT_INVESTMENT') and t.posted_at is not null group by a.id, c.id order by a.is_primary desc, a.opened_date, a.id, c.name`).split("\n").filter(Boolean).map((l) => { const [id, label, cid, cn, g, i] = l.split(" | "); return { id, label, cid, client: cn, g: +g, i: +i, t: +(+g + +i).toFixed(2) }; }).filter((r) => r.g || r.i);
export const sum = (r, k = "t") => +r.reduce((x, y) => x + y[k], 0).toFixed(2);
export const want = (r, named) => ({ label: r.label, client: named ? r.client : null, "General balance": zar(r.g), ...(r.i ? { "Invested (section 86(4))": zar(r.i) } : {}), "Total held in trust": zar(r.t) });
const shape = (r) => Object.fromEntries(["label", "client", "General balance", "Invested (section 86(4))", "Total held in trust"].filter((k) => r[k] !== undefined).map((k) => [k, r[k]]));
/** headline + rows on a client's tab = psql = API. */
export async function checkClient(p, id, c) { const f = clientFig(c.id), r = await tabRows(p); eq(`${id} tab`, `${c.name}: headline = psql sum`, await head(p), zar(sum(f))); eq(`${id} rows`, `${c.name}: rows = psql per account, order, Closed badge`, r.map((x) => ({ ...shape(x), closed: x.closed })), f.map((x) => ({ ...want(x), closed: x.closed }))); const a = (await call("alice", "GET", `/api/clients/${c.id}/trust-balances`, undefined, q)).data; eq(`${id} api`, "API = psql", [a.totalHeld, a.generalTotal, a.investedTotal, a.accountsHolding, a.accounts.map((x) => [x.trustAccountId, x.generalBalance, x.investedBalance])], [sum(f), sum(f, "g"), sum(f, "i"), f.filter((x) => x.t).length, f.map((x) => [x.id, x.g, x.i])]); return { f, r, a }; }
export async function checkMatter(p, id, m, named) { const f = matterFig(m), r = await tabRows(p); eq(`${id} tab`, "headline = psql sum = matterBalance", [await head(p), sql(`select coalesce(sum(ledger_effect),0) from ${S}.trust_transactions where project_id='${m}' and ledger in ('CLIENT','CLIENT_INVESTMENT') and posted_at is not null`)].map((x, i) => (i ? +x : x)), [zar(sum(f)), sum(f)]); eq(`${id} rows`, "rows account x client = psql", r.map(shape), f.map((x) => want(x, named))); const a = (await call("alice", "GET", `/api/matters/${m}/trust-balance`, undefined, q)).data; eq(`${id} api`, "API balance = Σ accounts.totalHeld = psql", [a.balance, +a.accounts.reduce((x, y) => x + y.totalHeld, 0).toFixed(2)], [sum(f), sum(f)]); return { f, r, a }; }
/** hero tile "Trust balance" of a client or matter page. */
export const tile = (p) => p.getByRole("group", { name: "Trust balance", exact: true }).first();
export async function readTile(p) { await settle(p); const t = tile(p); if (!(await t.count())) return null; return flat(await txt(t)).split(" | "); }
export const wantTile = (f) => { const h = f.filter((x) => x.t); return ["Trust balance", zar(sum(f)), ...(h.length === 0 ? [] : h.length === 1 ? [h[0].label] : [`Across ${h.length} accounts`, ...h.map((x) => `${x.label}: ${zar(x.t)}`)])]; };
export async function checkTile(p, id, c) { eq(`${id} tile`, `${c.name}: tile = psql`, await readTile(p), wantTile(clientFig(c.id))); }
/** the ledger card page of account x client. */
export async function ledgerCard(p, href) { await p.goto(`${FE}${href}`); await p.getByRole("heading", { level: 1 }).first().waitFor({ timeout: 60000 }); await settle(p); return { chip: await one(p.getByTestId("trust-account-chip")), text: flat(await txt(p.locator("main").last())), url: new URL(p.url()).pathname + new URL(p.url()).search }; }
export const noScroll = (p) => p.evaluate(() => [document.documentElement.scrollWidth, document.documentElement.clientWidth]);
export const toasts = (p) => p.locator("[data-sonner-toast]").evaluateAll((e) => e.map((x) => x.innerText.trim()));
export async function client(name, matters = {}) {
  const c = await ok("alice", "POST", "/api/clients", { name, email: `${name.replace(/\W+/g, ".").toLowerCase().slice(0, 30)}@obs.example.com`, phone: "+27110000000", addressLine1: "1 Long Street", city: "Cape Town", postalCode: "8001", country: "ZA", notes: "obs" }, q);
  await ok("alice", "POST", `/api/clients/${c.id}/transition`, { targetStatus: "ONBOARDING", notes: "obs" }, q);
  for (const cl of await ok("alice", "GET", `/api/clients/${c.id}/checklists`, undefined, q)) for (const i of cl.items ?? []) { if (["COMPLETED", "SKIPPED"].includes(i.status)) continue; const r = await call("alice", "PUT", `/api/checklist-items/${i.id}/complete`, { notes: "obs" }, q); if (r.status >= 300) await call("alice", "PUT", `/api/checklist-items/${i.id}/skip`, { reason: "obs" }, q); }
  if ((await ok("alice", "GET", `/api/clients/${c.id}`, undefined, q)).lifecycleStatus !== "ACTIVE") await ok("alice", "POST", `/api/clients/${c.id}/transition`, { targetStatus: "ACTIVE", notes: "obs" }, q);
  const out = { id: c.id, name }; for (const [k, n] of Object.entries(matters)) out[k] = (await ok("alice", "POST", "/api/matters", { name: n, description: "obs", clientId: c.id }, q)).id; return out;
}
export const dep = (a, c, amount, reference, m = c.m, date = "2026-11-02") => ok("alice", "POST", `/api/trust-accounts/${a.id}/transactions/deposit`, { clientId: c.id, matterId: m ?? undefined, amount, reference, description: "obs", transactionDate: date }, q);
export async function pay(a, c, amount, reference, m = c.m, date = "2026-11-26") { const t = await ok("bob", "POST", `/api/trust-accounts/${a.id}/transactions/payment`, { clientId: c.id, matterId: m, amount, reference, description: "obs", transactionDate: date }, q); await ok("alice", "POST", `/api/trust-transactions/${t.id}/approve`, undefined, q); return t; }
export async function trustTab(p) { await p.getByRole("tab", { name: "Fees", exact: true }).click(); await p.getByRole("menuitem", { name: "Trust", exact: true }).click(); await ready(p); }
