// Statement of Account of the four clients through the public API (POST /api/matters/{id}/statements, then the stored
// PDF via GET /api/generated-documents/{id}/download). Usage: node 02-docs.mjs M|S — writes obs/<M|S>/<client>.{html,pdf,pdf.txt}.
import path from "node:path";
import { DIR, note, openLog, state, soa, save, flat, check, done } from "./lib.mjs";
const side = process.argv[2];
if (!["M", "S"].includes(side)) throw new Error("usage: 02-docs.mjs M|S");
openLog(`02-docs-${side}.txt`);
const st = state.get();
const wanted = (l) => /Total held in trust, all accounts|Trust balance held|Of the total held in trust|Invested on your instruction|^Closing balance/.test(l);
for (const key of ["dl", "tw", "pl", "si"]) {
  const c = st[key];
  const d = await soa("alice", c.m, "2026-11-01", "2026-11-30");
  const text = save(path.join(DIR, side), c.name.replace(/ /g, "-"), d);
  const lines = flat(text).filter(wanted);
  note(`${c.name} (SoA ${d.id}, summary.trustBalanceHeld ${d.summary?.trustBalanceHeld}):`);
  for (const l of lines) note(`   ${l}`);
  check(side, `${c.name}: SoA generated, PDF text saved`, lines.length > 0, `${text.length} chars`);
}
done();
