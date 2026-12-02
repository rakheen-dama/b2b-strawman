// For every PDF of M and S: words beyond the right edge (page 595.3pt; the box the renderer clips to ends at 539.0pt) and amounts of the HTML missing in the PDF text.
import fs from "node:fs"; import path from "node:path"; import { DIR, note, openLog } from "./lib.mjs"; import { poppler, textOf } from "./docs.mjs"; openLog("08-clip.txt");
for (const d of ["M", "S"]) for (const f of fs.readdirSync(path.join(DIR, d)).filter((x) => x.endsWith(".pdf")).sort()) {
  const p = path.join(DIR, d, f); const w = [...poppler(["pdftotext", "-bbox", f, "-"], p).matchAll(/xMax="([\d.]+)"[^>]*>([^<]*)</g)].map((m) => [+m[1], m[2]]);
  const clip = w.filter((x) => x[0] > 538.9).map((x) => `${x[1]}@${x[0].toFixed(0)}`);
  const strip = (s) => s.replace(/[\s  ]+/g, " "); const amounts = (s) => (strip(s).match(/R\d{1,3}(?: \d{3})*,\d{2}/g) ?? []); const h = amounts(textOf(fs.readFileSync(p.replace(".pdf", ".html"), "utf8"))), t = amounts(fs.readFileSync(p.replace(".pdf", ".txt"), "utf8"));
  const left = [...t]; const missing = h.filter((a) => { const i = left.indexOf(a); if (i < 0) return true; left.splice(i, 1); return false; });
  const max = Math.max(...w.map((x) => x[0])).toFixed(0);
  note(`${d} ${f.padEnd(40)} max x ${max} ${clip.length || missing.length ? "CLIPPED" : "ok"} ${clip.slice(0, 8).join(" ")} ${missing.length ? "not in the PDF text: " + missing.slice(0, 8).join("; ") + ` (${missing.length})` : ""}`); }
