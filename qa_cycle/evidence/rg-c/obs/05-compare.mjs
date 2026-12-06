// M (main, v18) vs S (branch, v19), same database, same clients and period, documents from 02-docs.
// Plain (one account, never invested): HTML (reference and generation date masked) and PDF text equal.
// SoloInvest (one account, R5 000 invested): S equals M with the one summary paragraph / line replaced.
import fs from "node:fs";
import path from "node:path";
import { DIR, note, openLog, check, done, norm, flatStable } from "./lib.mjs";
openLog("05-compare.txt");
const read = (side, name, ext) => fs.readFileSync(path.join(DIR, side, `${name}.${ext}`), "utf8");

const plainM = read("M", "Plain-Client", "html"), plainS = read("S", "Plain-Client", "html");
check("C", "Plain: HTML M == S (reference and generation date masked)", norm(plainM) === norm(plainS));
check("C", "Plain: PDF text M == S (reference and generation date lines out)", JSON.stringify(flatStable(read("M", "Plain-Client", "pdf.txt"))) === JSON.stringify(flatStable(read("S", "Plain-Client", "pdf.txt"))));
check("C", "Plain: prints \"Trust balance held: R1 000,00\" on both", [plainM, plainS].every((h) => h.includes("<strong>Trust balance held: </strong>R1&nbsp;000,00")));

const OLD = "<p><strong>Trust balance held: </strong>R15&nbsp;000,00</p>";
const NEW = "<p><strong>General trust money: </strong>R15&nbsp;000,00</p>"
  + "<p><strong>Invested on your instruction (section 86(4)): </strong>R5&nbsp;000,00</p>"
  + "<p><strong>Total held in trust: </strong>R20&nbsp;000,00</p>";
const soloM = norm(read("M", "SoloInvest-Client", "html")), soloS = norm(read("S", "SoloInvest-Client", "html"));
check("C", "SoloInvest: M prints the old line once (the reproduction)", soloM.split(OLD).length === 2);
check("C", "SoloInvest: HTML S == M with only that paragraph replaced by the three lines", soloS === soloM.replace(OLD, NEW));

const pm = flatStable(read("M", "SoloInvest-Client", "pdf.txt")), ps = flatStable(read("S", "SoloInvest-Client", "pdf.txt"));
const i = pm.indexOf("Trust balance held: R15 000,00");
note(`M PDF line: ${pm[i]}`);
note(`S PDF lines: ${JSON.stringify(ps.slice(i, i + 3))}`);
const expected = [...pm.slice(0, i), "General trust money: R15 000,00", "Invested on your instruction (section 86(4)): R5 000,00", "Total held in trust: R20 000,00", ...pm.slice(i + 1)];
check("C", "SoloInvest: PDF text S == M with only that line replaced by the three lines", i >= 0 && JSON.stringify(ps) === JSON.stringify(expected));
done();
