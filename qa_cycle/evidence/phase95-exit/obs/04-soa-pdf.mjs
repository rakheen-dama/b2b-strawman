// 684A OBS (684.4): the November SoA PDF the spec saved ("Preview & Save"), fetched over the public
// API because the browser download fails on the e2e stack (presigned host localhost:4567 is not
// reachable from the e2e-frontend container; known, `test.fixme` in day-30-45-soa-writeoff.spec.ts;
// 681B used the same route). GET only. Usage: node 04-soa-pdf.mjs
import { execFileSync } from "node:child_process";
import fs from "node:fs";
import path from "node:path";
import { BE, DIR, ok, token, note, openLog, check, state } from "./lib.mjs";

const st = state.get();
openLog("04-soa-pdf.txt");
note(`# 684A OBS 04 — SoA PDF over the API (${new Date().toISOString()})`);
const list = await ok("alice", "GET", `/api/matters/${st.matterId}/statements`, undefined, { quiet: true });
const items = Array.isArray(list) ? list : list.content ?? [];
note(`  statements on the matter: ${items.map((s) => `${s.id} ${s.periodStart}..${s.periodEnd} trustBalanceHeld=${s.summary?.trustBalanceHeld}`).join("; ")}`);
const s = items[0];
const r = await fetch(`${BE}/api/generated-documents/${s.id}/download`, { headers: { Authorization: `Bearer ${await token("alice")}` }, redirect: "manual" });
note(`  GET /api/generated-documents/{id}/download -> ${r.status} (presigned host ${new URL(r.headers.get("location") ?? "http://none").host})`);
const pdf = Buffer.from(await (await fetch(r.headers.get("location"))).arrayBuffer());
const f = path.join(DIR, "docs", "soa-november.pdf");
fs.writeFileSync(f, pdf);
const pages = execFileSync("/tmp/684A-qa/venv/bin/python", [path.join(DIR, "pdftext.py"), f, f + ".txt"]).toString().trim();
const t = fs.readFileSync(f + ".txt", "utf8").replace(/\s+/g, " ");
const has = (x) => t.includes(x);
check("681-2b", "SoA November PDF: both accounts, per-account rows, total R145 000,00",
  has("Second Banking Trust Account · ••••9911") && has("Partners Trust Account · ••••6789") && /Total held in trust, all accounts: R145 000,00/.test(t),
  `${pages}; ${pdf.length} bytes; "${(t.match(/Total held in trust, all accounts: R[\d  ]+,\d\d/) ?? [""])[0]}"`);
