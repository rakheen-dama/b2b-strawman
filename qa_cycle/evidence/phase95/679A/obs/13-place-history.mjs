// Round 2 (412c1b370) a: the Place dialog and browser history; D-69.
import fs from "node:fs"; import path from "node:path";
import { sql, S, note, openLog, check, eq, state, results, FE, DIR } from "./lib.mjs";
import { launch, login, shot, txt, consoleLog } from "./browser.mjs";
openLog("13-place-history.log"); const { A, B } = state.get();
const LA = "Mathebula & Partners Trust Account · ••••6789", LB = "Obs B Trust · ••••2222", ALL = "All banking accounts";
const R = `${FE}/org/e2e-test-org/trust-accounting/investments`;
await launch(); const p = await login("Alice (Owner)"); const settle = async () => { await p.waitForLoadState("networkidle"); await p.waitForTimeout(800); }; await settle();
let docs = 0; p.on("request", (r) => { if (r.resourceType() === "document") docs++; });
const go = async (q = "") => { await p.goto(R + q); await p.getByTestId("investments-page").waitFor(); await settle(); };
const chip = () => txt(p.getByTestId("trust-account-chip")); const d = p.getByTestId("place-investment-dialog");
// the sidebar's Trust group is folded until its heading is pressed
const side = { click: async () => { const l = p.getByRole("link", { name: "Investments", exact: true }).first(); if (!(await l.count())) await p.getByRole("button", { name: "Trust", exact: true }).first().click(); await l.click(); } };
const stuck = () => p.evaluate(() => [document.body.style.pointerEvents, document.querySelectorAll('[data-slot$="dialog-overlay"]').length, document.querySelectorAll("main[aria-hidden=true], body > [aria-hidden=true]:not(script):not([data-radix-focus-guard])").length]);
async function fill(inst, principal) { const b = d.getByTestId("investment-basis-radio"); await b.getByRole("radio").nth(0).waitFor(); await b.getByText(/firm|86\(3\)/i).first().click(); await d.getByTestId("investment-account-select").click(); await p.getByRole("option", { name: /I3/ }).click(); await d.getByLabel("Institution").fill(inst); await d.getByLabel("Account Number", { exact: true }).fill("7770001234"); await d.getByLabel("Principal", { exact: true }).fill(String(principal)); await d.getByLabel(/Interest Rate/).fill("7"); await d.getByLabel("Deposit Date").fill("2026-11-30"); }
const submit = async () => { await d.locator('button[type="submit"]').click(); await d.waitFor({ state: "hidden", timeout: 20000 }); await settle(); };
const owner = (i) => sql(`select trust_account_id from ${S}.trust_investments where institution='${i}'`);
const place = () => p.getByRole("button", { name: "Place Investment", exact: true });

note("== a1 B, then A by the sidebar link (client navigation), dialog on A, browser Back");
await go(`?account=${B.id}`); docs = 0; await side.click(); await p.waitForURL(R); await settle();
eq("a1", "sidebar: no document load, A in view", [docs, p.url(), await chip()], [0, R, LA]);
await place().click(); await d.waitFor(); await fill("HIST A never sent", 11); await shot(p, "26-place-dialog-on-a.png");
await p.goBack(); await settle();
eq("a2", "Back to B: no document load, dialog closed, URL and chip B", [docs, p.url(), await chip(), await d.count(), await p.getByRole("dialog").count()], [0, `${R}?account=${B.id}`, LB, 0, 0]);
const s = await stuck(); note("  body pointer-events, overlays, aria-hidden leftovers: " + JSON.stringify(s)); eq("a3", "the page is usable: no scroll lock, overlay or aria-hidden left", s, ["", 0, 0]); await shot(p, "27-back-on-b.png");
await place().click(); await d.waitFor(); eq("a4", "the dialog on B is a new form", await d.getByLabel("Institution").inputValue(), ""); await fill("HIST B sent", 12); await submit();
eq("a5", "DB: the row is funded from B; the abandoned form posted nothing", [owner("HIST B sent"), sql(`select count(*) from ${S}.trust_investments where institution='HIST A never sent'`)], [B.id, "0"]);
eq("a6", "still on B", [p.url(), await chip()], [`${R}?account=${B.id}`, LB]);
note("== a7 forward to A: dialog stays closed; place on A"); await p.goForward(); await settle(); eq("a7", "A, no dialog", [p.url(), await chip(), await d.count()], [R, LA, 0]); await place().click(); await d.waitFor(); await fill("HIST A sent", 13); await submit(); eq("a8", "DB: A", owner("HIST A sent"), A.id);
note("== a9 All, then A by the sidebar; the dialog on A; Back to All"); await go("?account=all"); await side.click(); await p.waitForURL(R); await settle(); await place().click(); await d.waitFor(); await p.goBack(); await settle(); eq("a9", "All, dialog closed, menu Place, no leftovers", [p.url(), await chip(), await d.count(), await p.getByTestId("place-investment-menu").count(), await stuck()], [`${R}?account=all`, ALL, 0, 1, ["", 0, 0]]);
note("== a10 All: dialog opened on B from the menu; forward to A"); await p.getByTestId("place-investment-menu").click(); await p.getByRole("menuitem", { name: LB }).click(); await d.waitFor(); await p.goForward(); await settle(); eq("a10", "A, dialog closed, no leftovers", [p.url(), await chip(), await d.count(), await stuck()], [R, LA, 0, ["", 0, 0]]);
note("== a11 a placement on A already sent (answer delayed 4 s), then Back to B"); await go(`?account=${B.id}`); await side.click(); await p.waitForURL(R); await settle();
let held = 0; await p.route("**/trust-accounting/investments**", async (r) => { if (r.request().method() === "POST") { held++; const resp = await r.fetch(); await new Promise((x) => setTimeout(x, 4000)); await r.fulfill({ response: resp }).catch((e) => note("  fulfil: " + e.message)); } else await r.continue(); });
await place().click(); await d.waitFor(); await fill("HIST A late", 14); await d.locator('button[type="submit"]').click(); await p.waitForTimeout(800); await p.goBack(); await p.waitForTimeout(1500); note("  1.5 s after Back: " + JSON.stringify([p.url(), await d.count(), await chip().catch(() => "?")])); await p.waitForTimeout(6000); await settle();
eq("a11", "after the answer: B in view, dialog closed, row funded from A once", [held, p.url(), await chip(), await d.count(), owner("HIST A late"), await stuck()], [1, `${R}?account=${B.id}`, LB, 0, A.id, ["", 0, 0]]);
await p.unroute("**/trust-accounting/investments**"); eq("a12", "B's list does not show A's row", await p.getByText("HIST A late").count(), 0);
await place().click(); await d.waitFor(); await fill("HIST B after late", 15); await submit(); eq("a13", "then Place on B: row on B", owner("HIST B after late"), B.id);
fs.writeFileSync(path.join(DIR, "13-console.log"), consoleLog.join("\n") + "\n"); eq("a-console", "console", consoleLog, []); note(`TOTAL ${results.filter((r) => r.pass).length}/${results.length}`); process.exit(0);
