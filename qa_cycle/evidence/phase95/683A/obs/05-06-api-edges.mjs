// 683A OBS: API edges for /api/trust-creditors/all-accounts — period rules, paging, gates, no full account number.
import { call, ok, note, openLog, check, eq, results } from "./lib.mjs";
openLog("05-06-api-edges.log");
const P = "/api/trust-creditors/all-accounts";
note("== period end rules (check 5)");
for (const v of ["2026-13-31", "2026-11-15", "2026-12-31", "nonsense", "2026-02-29"]) await call("alice", "GET", `${P}?periodEnd=${v}`);
const def = await call("alice", "GET", P, undefined, { quiet: true }); eq("5-default", "no periodEnd -> last month end", def.data.periodEnd, "2026-11-30");
note("== paging (check 5): size=2 over the Nov rows");
const all = (await ok("alice", "GET", `${P}?periodEnd=2026-11-30`, undefined, { quiet: true }));
const sum = (xs) => Math.round(xs.reduce((s, x) => s + Number(x.total), 0) * 100) / 100;
let pages = [], i = 0, tp = 1; while (i < tp) { const r = await ok("alice", "GET", `${P}?periodEnd=2026-11-30&size=2&page=${i}`, undefined, { quiet: true }); tp = r.rows.page.totalPages; pages.push(r); i++; }
note(`  pages=${pages.length} sizes=${pages.map((p) => p.rows.content.length)} totalElements=${pages[0].rows.page.totalElements} periodEnd each=${pages.map((p) => p.periodEnd)}`);
eq("5-paging-totals", "comparison.creditorTotal same on every page and = Σ rows over all pages", pages.map((p) => p.comparison.creditorTotal).concat([sum(pages.flatMap((p) => p.rows.content))]), Array(pages.length + 1).fill(all.comparison.creditorTotal));
eq("5-default-size", "default page size 50", all.rows.page.size, 50);
eq("5-max-size", "size=500 clamps to 200", (await ok("alice", "GET", `${P}?periodEnd=2026-11-30&size=500`, undefined, { quiet: true })).rows.page.size, 200);
note("== gates (check 6)");
const noAuth = await call(null, "GET", P); eq("6-noauth", "no session -> 401", noAuth.status, 401);
const carol = await call("carol", "GET", `${P}?periodEnd=2026-11-30`, undefined, { quiet: true }); eq("6-carol", "Carol (member) -> 200, same creditorTotal", [carol.status, carol.data.comparison.creditorTotal], [200, all.comparison.creditorTotal]);
const caps = await ok("carol", "GET", "/api/me/capabilities", undefined, { quiet: true }).catch(() => null); note(`  carol capabilities: ${JSON.stringify(caps)}`);
note("== no full account number in any body (check 6)");
const nums = ["0123456789", "6200004321", "6200007777", "6200005555"];
for (const [u, body] of [["alice", JSON.stringify(all)], ["carol", JSON.stringify(carol.data)]]) check(`6-mask-${u}`, `${u}: no full number in the body, last4 only`, nums.every((n) => !body.includes(n)), all.accounts.map((a) => `${a.accountName} · ••••${a.accountNumberLast4}`));
note(`TOTAL ${results.filter((r) => r.pass).length}/${results.length}`);
