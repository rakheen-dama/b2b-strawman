// F-1: what is seen at rest (scroll 0) and whether Amount and Approve can be seen together; sidebar open. node 13-probe.mjs <tag> [css file] [shots]
import fs from "node:fs"; import path from "node:path";
import { ok, sql, S, DIR, FE, state } from "./lib.mjs";
import { launch, login, shot } from "./browser.mjs";
import { go, noScroll, panel } from "./common.mjs";
const [tag, cssFile, shots] = process.argv.slice(2); const css = cssFile && cssFile !== "-" ? fs.readFileSync(cssFile, "utf8") : null;
const out = []; const say = (s) => { console.log(s); out.push(s); };
const { A, L, dl } = state.get(); const q = { quiet: true };
const WIDTHS = [1920, 1440, 1366, 1280, 1152, 1100, 1024, 900, 768, 640, 500, 390];
const axeSrc = fs.readFileSync(path.join(DIR, "../../../../../node_modules/.pnpm/axe-core@4.11.3/node_modules/axe-core/axe.min.js"), "utf8");
const measure = (t) => {
  let f = t; while (getComputedStyle(f).overflowX !== "auto") f = f.parentElement; f.scrollLeft = 0;
  const th = [...t.querySelectorAll("thead th")], col = (n) => th.findIndex((x) => new RegExp("^" + n, "i").test(x.innerText.replace(/\s+/g, " ")));
  const iA = col("amount"), iP = col("approval"), iX = col("actions"); const trs = [...t.querySelectorAll("tbody tr")];
  const text = (el) => { const w = document.createTreeWalker(el, NodeFilter.SHOW_TEXT), rs = []; let n; while ((n = w.nextNode())) if (n.data.trim()) { const r = document.createRange(); r.selectNodeContents(n); rs.push(...r.getClientRects()); } return { l: Math.min(...rs.map((r) => r.left)), r: Math.max(...rs.map((r) => r.right)) }; };
  const look = () => { const fr = f.getBoundingClientRect(); return trs.map((tr) => {
    const edge = Math.min(fr.right, getComputedStyle(tr.children[iX]).position === "sticky" ? tr.children[iX].getBoundingClientRect().left : Infinity);
    const st = (b) => (b.r <= edge + 0.5 && b.l >= fr.left - 0.5 ? "full" : b.l >= edge || b.r <= fr.left ? "none" : "PART");
    const badge = tr.children[iP].querySelector("[data-slot=badge]"), bb = badge.getBoundingClientRect(), bt = text(badge); const ab = tr.querySelector("[data-testid=approve-button]").getBoundingClientRect(), rb = tr.querySelector("[data-testid=reject-button]").getBoundingClientRect();
    const btnIn = (b) => b.right <= fr.right + 0.5 && b.left >= fr.left - 0.5;
    // a button's own text must not be cut by the button, nor leave its column
    const cut = [...tr.querySelectorAll("[data-testid=approve-button],[data-testid=reject-button]")].some((b) => b.scrollWidth > b.clientWidth + 1 || text(b).r > b.getBoundingClientRect().right + 0.5) || Math.max(ab.right, rb.right) > tr.children[iX].getBoundingClientRect().right + 0.5;
    const amtTxt = text(tr.children[iA]), amtTd = tr.children[iA].getBoundingClientRect();
    return { a: st({ l: amtTd.left + 0, r: amtTxt.r }) === "full" ? "full" : st(amtTxt), p: bt.r <= bb.right + 0.5 && bt.l >= bb.left - 0.5 && badge.scrollHeight <= badge.clientHeight + 1 ? st({ l: bb.left, r: bb.right }) : "CUT", btn: btnIn(ab) && btnIn(rb), cut }; }); };
  const tally = (xs) => Object.entries(xs.reduce((m, x) => ((m[x] = (m[x] ?? 0) + 1), m), {})).map(([k, n]) => `${k}×${n}`).join(" ");
  const rest = look(); let best = null; const max = f.scrollWidth - f.clientWidth;
  for (let x = 0; x <= max; x += 2) { f.scrollLeft = x; const l = look(); if (l.every((r) => r.a === "full" && r.btn)) { best = x; break; } } f.scrollLeft = 0;
  const cells = [...trs[0].children].map((c) => Math.round(c.getBoundingClientRect().width));
  return { frame: f.clientWidth, table: f.scrollWidth, cols: cells.join("/"), sticky: getComputedStyle(trs[0].children[iX]).position, amount: tally(rest.map((r) => r.a)), approval: tally(rest.map((r) => r.p)), buttons: rest.every((r) => r.btn) ? "in frame" : "scroll", cut: rest.some((r) => r.cut), together: best === null ? "NEVER" : `at scroll ${best}`, heads: th.map((x) => x.innerText.replace(/\s+/g, " ")).join("|"), hidden: th.filter((x) => getComputedStyle(x).display === "none").length, rowH: trs.map((r) => Math.round(r.getBoundingClientRect().height)).join("/") };
};
await launch(); let heads;
for (const pass of ["ordinary", "with L"]) {
  for (const r of pass === "ordinary" ? (await ok("alice", "GET", "/api/trust-pending-approvals?size=100", undefined, q)).content : []) if (r.account.id === L.id) await ok("alice", "POST", `/api/trust-transactions/${r.transaction.id}/reject`, { reason: "obs" }, q);
  if (pass === "with L" && !Number(sql(`select count(*) from ${S}.trust_transactions where reference='PAY-2026-0011' and status='AWAITING_APPROVAL'`))) await ok("bob", "POST", `/api/trust-accounts/${L.id}/transactions/payment`, { clientId: dl.id, matterId: dl.m, amount: 1234567.89, reference: "PAY-2026-0011", description: "obs", transactionDate: "2026-11-19" }, q);
  for (const who of ["Alice (Owner)", "Bob (Admin)"]) { const p = await login(who);
    for (const s of ["approvals", ""]) for (const w of WIDTHS) { if (who[0] === "B" && ![1440, 1280, 1024, 390].includes(w)) continue;
      await p.setViewportSize({ width: w, height: w === 390 ? 844 : 800 }); await go(p, s); if (css) await p.addStyleTag({ content: css }); const t = p.getByTestId("pending-approvals-table"); await t.waitFor(); const m = await t.evaluate(measure); heads = m.heads; const [sw, cw] = await noScroll(p);
      say(`${pass} | ${who[0]} | ${s || "panel"} | ${w} | frame ${m.frame} table ${m.table} | ${m.cols} | ${m.sticky} | Amount ${m.amount} | Approval ${m.approval} | buttons ${m.buttons}${m.cut ? " CUT" : ""} | together ${m.together} | hidden ${m.hidden} | page scroll ${sw > cw} | rows ${m.rowH}`);
      if (shots && pass === "ordinary" && who[0] === "A") { const n = `13-${s || "panel"}-${w}.png`; if (["approvals 1024", "approvals 1280", "approvals 1440", "approvals 1920", "approvals 390", "panel 1280"].includes(`${s || "panel"} ${w}`)) { if (!s) await panel(p).scrollIntoViewIfNeeded(); await shot(p, n); } } 
      if (shots && pass === "ordinary" && who[0] === "A" && [1440, 1024, 390].includes(w)) { await p.evaluate(axeSrc); const v = await p.evaluate(async (sel) => (await window.axe.run(sel, { resultTypes: ["violations"] })).violations.map((x) => [x.id, x.nodes.length]), s ? "#main-content" : "[data-testid=pending-approvals-panel]"); say(`   axe ${s || "panel"} ${w}: ${JSON.stringify(v)}`); } }
    if (shots && pass === "with L" && who[0] === "A") { await p.evaluate(() => localStorage.setItem("kazi-theme", "dark")); await p.setViewportSize({ width: 1280, height: 800 }); await go(p, ""); await panel(p).scrollIntoViewIfNeeded(); await shot(p, "13-panel-dark-1280-L.png"); await p.setViewportSize({ width: 1440, height: 800 }); await go(p, "approvals"); await p.evaluate(axeSrc); say("   axe dark 1440: " + JSON.stringify(await p.evaluate(async () => (await window.axe.run("#main-content", { resultTypes: ["violations"] })).violations.map((x) => [x.id, x.nodes.length])))); await p.setViewportSize({ width: 390, height: 844 }); await go(p, "approvals"); await p.getByTestId("pending-approvals-table").evaluate((t) => { let f = t; while (getComputedStyle(f).overflowX !== "auto") f = f.parentElement; const i = [...t.querySelectorAll("thead th")].findIndex((x) => /amount/i.test(x.innerText)); f.scrollLeft = t.querySelectorAll("thead th")[i].offsetLeft - 4; }); await shot(p, "13-approvals-390-scrolled-dark.png"); }
    if (!css && tag !== "before") for (const s of ["approvals", ""]) { await go(p, s); const bad = { coveredAtRest: [], neverTogether: [], cutByTheFrame: [], from1280: [], pageScroll: [] }; let n = 0; for (let w = 360; w <= 1920; w += 6) { n++; await p.setViewportSize({ width: w, height: 800 }); await p.waitForTimeout(220); const m = await p.getByTestId("pending-approvals-table").evaluate(measure); if (m.amount.includes("PART")) bad[m.sticky === "sticky" ? "coveredAtRest" : "cutByTheFrame"].push(w); if (m.together === "NEVER") bad.neverTogether.push(w); if (w >= 1280 && (m.amount.replace(/\d|×/g, "") !== "full" || m.approval.replace(/\d|×/g, "") !== "full" || m.buttons !== "in frame" || m.cut || m.hidden)) bad.from1280.push(w); const [a, b] = await noScroll(p); if (a > b) bad.pageScroll.push(w); } say(`   sweep ${pass} ${who[0]} ${s || "panel"}: ${n} window widths 360..1920: ${JSON.stringify(bad)}`); }
    await p.context().close(); }
}
say("heads " + heads); fs.writeFileSync(path.join(DIR, `13-${tag}.txt`), out.join("\n") + "\n"); process.exit(0);
