// M vs S per file: html (raw / body normalised), poppler text (raw / without the generation date, reference)
import fs from "node:fs"; import path from "node:path"; import { DIR, note, openLog } from "./lib.mjs"; import { norm } from "./docs.mjs"; openLog("05-compare.txt");
const t = (s) => s.replace(/SOA-[0-9a-f]{8}-\d{8}/g, "x"); const rd = (d, f) => fs.readFileSync(path.join(DIR, d, f), "utf8");
for (const f of fs.readdirSync(path.join(DIR, "M")).filter((x) => x.endsWith(".html")).sort()) { const h = [rd("M", f), rd("S", f)], x = [rd("M", f.replace(".html", ".txt")), rd("S", f.replace(".html", ".txt"))];
  note(`${f.padEnd(40)} html raw ${h[0] === h[1] ? "SAME" : "diff"}  html normalised ${norm(h[0]) === norm(h[1]) ? "SAME" : "diff"}  pdf text ${t(x[0]) === t(x[1]) ? "SAME" : "diff"}`); }
