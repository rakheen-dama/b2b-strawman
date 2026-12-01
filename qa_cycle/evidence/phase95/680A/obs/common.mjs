// Shared by the 680A scripts: screens, page readers, figures from psql.
import { sql, S, FE, note, eq, call, state } from "./lib.mjs";
import { txt } from "./browser.mjs";
export const T = `${FE}/org/e2e-test-org/trust-accounting`;
export const LA = "Mathebula & Partners Trust Account · ••••6789";
export const LB = "Obs B Trust · ••••2222";
export const LC = "Obs C Closed · ••••7777";
export const LI3 = "Obs I3 Invest · ••••3333", LI4 = "Obs I4 Invest · ••••4444";
export const settle = async (p) => { await p.waitForLoadState("networkidle"); await p.waitForTimeout(600); };
export const go = async (p, path) => { await p.goto(path.startsWith("http") ? path : `${T}/${path}`); await p.getByRole("heading", { level: 1 }).first().waitFor({ timeout: 60000 }); await settle(p); };
export const one = async (l) => ((await l.count()) ? (await txt(l.first())).replace(/\s*\n\s*/g, " | ") : null);
export const chip = (p) => one(p.getByTestId("trust-account-chip"));
export const notice = (p) => one(p.getByTestId("trust-account-notice"));
export const sw = (p) => p.getByTestId("trust-account-switcher");
export async function choose(p, re) { await sw(p).click(); await p.getByRole("option", { name: re }).click(); await settle(p); }
export const num = (s) => { const m = String(s).replace(/−/g, "-").replace(/[^\d,.-]/g, "").replace(",", "."); return Number(m); };
export const mainText = async (p) => (await txt(p.locator("main").last())).replace(/\s*\n+\s*/g, " | ");
export const UN = (l) => `That trust account isn't available here. Showing ${l}.`;
export const CL = (l) => `${l} is closed. Its history is read-only.`;
/** Every button / link-button / menu trigger text in <main>. */
export const buttons = async (p) => p.locator("main button:visible, main a[data-slot=button]:visible").evaluateAll((els) => els.map((e) => (e.innerText || e.getAttribute("aria-label") || "").replace(/\s+/g, " ").trim()).filter(Boolean));
export const noScroll = (p) => p.evaluate(() => [document.documentElement.scrollWidth, document.documentElement.clientWidth]);
export const rowsOf = (id) => sql(`select count(*)||':'||coalesce(sum(amount),0) from ${S}.trust_transactions where trust_account_id='${id}'`);
export const txByRef = (ref) => sql(`select trust_account_id, transaction_type, amount, status from ${S}.trust_transactions where reference='${ref}' order by created_at`).split("\n").filter(Boolean).map((l) => l.split(" | "));
export const cash = (id) => Number(sql(`select coalesce(sum(cashbook_effect),0) from ${S}.trust_transactions where trust_account_id='${id}' and posted_at is not null`));
export async function openMenu(p, name) { await p.getByTestId("record-transaction-button").click(); await p.getByRole("menuitem", { name, exact: true }).click(); }
export async function pick(p, dialog, kind, client, matter) {
  await dialog.getByTestId(`trust-${kind}-customer-trigger`).click(); await p.getByRole("option", { name: new RegExp("^" + client) }).click();
  const m = dialog.getByTestId(`trust-${kind}-matter-trigger`); for (let i = 0; i < 40 && !(await m.isEnabled()); i++) await p.waitForTimeout(250); await m.click(); await p.getByRole("option", { name: new RegExp(matter) }).first().click();
}
// 680A readers
export const HOME = `${FE}/org/e2e-test-org/dashboard`;
const cells = (els) => els.map((tr) => Array.from(tr.querySelectorAll("td")).map((td) => td.innerText.replace(/\s*\n+\s*/g, " | ").trim()));
/** Rows of the approvals table in the page or the panel, cell texts. */
export const apRows = (p) => p.getByTestId("pending-approvals-table").locator("tbody tr").evaluateAll(cells);
export const apHead = (p) => p.getByTestId("pending-approvals-table").locator("thead th").evaluateAll((e) => e.map((x) => x.innerText.trim()));
export const apRow = (p, ref) => p.getByTestId("pending-approvals-table").locator("tbody tr", { hasText: ref });
export const refs = async (p) => (await apRows(p)).map((r) => r[5]);
export const panel = (p) => p.getByTestId("pending-approvals-panel");
export const panelSub = async (p) => one(panel(p).locator('[data-slot="card-description"]'));
export const toasts = (p) => p.locator("[data-sonner-toast]").evaluateAll((e) => e.map((x) => x.innerText.trim()));
export async function homeCount(p) { await p.goto(HOME); const w = p.locator("#main-content").getByTestId("trust-position-widget").first(); await w.waitFor({ timeout: 60000 }); await settle(p); const l = w.getByRole("link", { name: "Awaiting approval (all accounts)" }); return { n: await l.evaluate((e) => e.closest("dt").nextElementSibling.innerText.trim()), href: await l.getAttribute("href"), rec: await w.getByRole("link", { name: "Open reconciliation" }).getAttribute("href") }; }
export const pend = (where = "") => sql(`select count(*) from ${S}.trust_transactions where status='AWAITING_APPROVAL' ${where}`);
export const stOf = (ref) => sql(`select transaction_type||':'||status||':'||coalesce((select account_name from ${S}.trust_accounts a where a.id=t.trust_account_id),'') from ${S}.trust_transactions t where reference='${ref}' order by created_at`).split("\n").join(",");
export const led = (a, c) => Number(sql(`select coalesce(sum(ledger_effect),0) from ${S}.trust_transactions where trust_account_id='${a}' and customer_id='${c}' and ledger='CLIENT' and posted_at is not null`));
