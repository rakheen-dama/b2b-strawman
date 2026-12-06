// Usage: node 02-docs.mjs M|S — the two clients' Statements of Account (1–30 November 2026) through the
// public API, saved with their stored PDF and its text under obs/<M|S>/. Prints the summary's trust lines.
import path from "node:path";
import { DIR, note, openLog, state, soa, save, flat, TRUST_LINE, check, done } from "./lib.mjs";
const side = process.argv[2];
if (!["M", "S"].includes(side)) { console.error("usage: node 02-docs.mjs M|S"); process.exit(2); }
openLog(`02-docs-${side}.txt`);
const st = state.get();
for (const c of [st.si, st.pl]) {
  const d = await soa("alice", c.m, "2026-11-01", "2026-11-30");
  const t = save(path.join(DIR, side), c.name.replace(/ /g, "-"), d);
  const lines = flat(t).filter((l) => TRUST_LINE.test(l));
  note(`${side} ${c.name} (${d.id}): ${JSON.stringify(lines)}`);
  check("D", `${side} ${c.name}: stored PDF has text`, lines.length > 0);
}
done();
