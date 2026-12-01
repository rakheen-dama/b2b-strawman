// Every document whose body is the same on M and S (the single layout): HTML outside <style> raw (only the SOA reference and the generation date masked), PDF glyph boxes (pdftotext -bbox) and page images (pdftoppm 100 dpi, sha of every page).
import fs from "node:fs"; import path from "node:path"; import { createHash } from "node:crypto"; import { DIR, note, openLog } from "./lib.mjs"; import { poppler, norm } from "./docs.mjs"; openLog("16-single-pdf.txt");
const rd = (d, f, e) => fs.readFileSync(path.join(DIR, d, f + e)); const ref = (s) => s.replace(/SOA-[0-9a-f]{8}-\d{8}/g, "SOA-x"); let bad = 0, n = 0, imgs = 0;
const out = path.join(DIR, "tmpimg"); fs.rmSync(out, { recursive: true, force: true }); fs.mkdirSync(out);
for (const f of fs.readdirSync(path.join(DIR, "M")).filter((x) => x.endsWith(".html")).map((x) => x.slice(0, -5)).sort()) {
  const h = ["M", "S"].map((d) => ref(rd(d, f, ".html").toString().replace(/<style>[\s\S]*?<\/style>/g, "<style/>"))); if (norm(h[0]) !== norm(h[1])) continue; n++;
  const bb = ["M", "S"].map((d) => ref(poppler(["pdftotext", "-bbox", f + ".pdf", "-"], path.join(DIR, d, f + ".pdf"))).replace(/<meta[^>]*>/g, "").replace(/<title>[^<]*<\/title>/g, "").replace(/xM..="[^"]*"( yM..="[^"]*")?[^>]*>SOA-x/g, "SOA-x"));
  const im = ["M", "S"].map((d) => { fs.copyFileSync(path.join(DIR, d, f + ".pdf"), path.join(out, d + ".pdf")); poppler(["pdftoppm", "-r", "100", "-png", d + ".pdf", d], path.join(out, d + ".pdf")); const p = fs.readdirSync(out).filter((x) => x.startsWith(d + "-")).sort(); const s = p.map((x) => createHash("sha256").update(fs.readFileSync(path.join(out, x))).digest("hex").slice(0, 12)); p.forEach((x) => fs.unlinkSync(path.join(out, x))); return s; });
  imgs += im[0].length; const same = im[0].join() === im[1].join(); const pos = bb[0] === bb[1]; const isSoa = f.includes("soa"); if (!pos || (!same && !isSoa)) bad++;
  note(`${f.padEnd(36)} html ${h[0] === h[1] ? "SAME" : "same after date"}  positions ${pos ? "SAME" : "DIFF"}  page images ${same ? "SAME" : "diff"} (${im[0].length})`); }
note(`TOTAL ${n} documents, ${imgs} pages, not same ${bad}`); process.exit(0);
