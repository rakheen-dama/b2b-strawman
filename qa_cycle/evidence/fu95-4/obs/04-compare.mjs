// M (main e3e01c542, pack v17) against S (this branch, pack v18 after the upgrade on the same database).
// Figures on S's PDF text; one-account clients byte-identical (HTML normalised for reference and generation date,
// PDF text with those lines out); two-account clients differ by the label only.
import fs from "node:fs";
import path from "node:path";
import { DIR, openLog, state, norm, flat, check, eq, done } from "./lib.mjs";
openLog("04-compare.txt");
const st = state.get();
const read = (side, c, ext) => fs.readFileSync(path.join(DIR, side, c.name.replace(/ /g, "-") + ext), "utf8");
const volatile = (l) => /^Reference:|^Generated:/.test(l);
const pdfLines = (side, c) => flat(read(side, c, ".pdf.txt")).filter((l) => !volatile(l));
const has = (lines, s) => lines.some((l) => l.includes(s));
const OLD = "Trust balance held: ", NEW = "Of the total held in trust, general trust money: ", TOTAL = "Total held in trust, all accounts: ";

// S: the label and the figures in the PDF text
const want = {
  dl: { total: "R149 500,00", general: "R49 500,00", invested: "R100 000,00" },
  tw: { total: "R1 000,00", general: "R1 000,00" },
};
for (const k of ["dl", "tw"]) {
  const c = st[k], s = pdfLines("S", c), m = pdfLines("M", c);
  check(`S-${k}`, `${c.name} PDF: "${TOTAL}${want[k].total}"`, has(s, TOTAL + want[k].total), s.filter((l) => l.includes(TOTAL)));
  check(`S-${k}`, `${c.name} PDF: "${NEW}${want[k].general}"`, has(s, NEW + want[k].general), s.filter((l) => l.includes(NEW)));
  check(`S-${k}`, `${c.name} PDF: no "Trust balance held"`, !has(s, "Trust balance held"), s.filter((l) => l.includes("Trust balance held")));
  if (want[k].invested) check(`S-${k}`, `${c.name} PDF: invested "${want[k].invested}"`, has(s, "Invested on your instruction (section 86(4)): " + want[k].invested));
  check(`M-${k}`, `${c.name} on M (v17): "${OLD}${want[k].general}" beside the same total`, has(m, OLD + want[k].general) && has(m, TOTAL + want[k].total));
  const mh = norm(read("M", c, ".html")), sh = norm(read("S", c, ".html"));
  check(`D-${k}`, `${c.name} HTML: S = M with the one label replaced (nothing else changed)`, mh.split(OLD).length === 2 && mh.replace(OLD, NEW) === sh, { M: mh.length, S: sh.length });
  eq(`D-${k}`, `${c.name} PDF text: S = M with the one label replaced`, s, m.map((l) => l.replace(OLD, NEW)));
}

// HB-8: one included account, with and without invested money: unchanged
const one = { pl: { general: "R1 000,00" }, si: { general: "R15 000,00", invested: "R5 000,00" } };
for (const k of ["pl", "si"]) {
  const c = st[k], s = pdfLines("S", c), m = pdfLines("M", c);
  check(`S-${k}`, `${c.name} PDF: "${OLD}${one[k].general}"`, has(s, OLD + one[k].general));
  check(`S-${k}`, `${c.name} PDF: no total of all accounts, no new label`, !has(s, "Total held in trust, all accounts") && !has(s, "Of the total held in trust"));
  if (one[k].invested) check(`S-${k}`, `${c.name} PDF: invested "${one[k].invested}"`, has(s, "Invested on your instruction (section 86(4)): " + one[k].invested));
  check(`HB8-${k}`, `${c.name} HTML byte-identical M vs S (normalised: SoA reference, generation date)`, norm(read("M", c, ".html")) === norm(read("S", c, ".html")));
  eq(`HB8-${k}`, `${c.name} PDF text identical M vs S (Reference and Generated lines out)`, s, m);
}
done();
