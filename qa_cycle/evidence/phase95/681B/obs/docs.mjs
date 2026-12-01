// Documents over the public API: SoA (POST statements) and CTS (preview, generate). HTML + PDF, poppler text.
import { execFileSync } from "node:child_process"; import fs from "node:fs"; import path from "node:path";
import { call, ok, token, BE, DIR, sql, S } from "./lib.mjs";
export const q = { quiet: true };
export const tplId = (slug) => sql(`select id from ${S}.document_templates where slug='${slug}' and active`);
export async function pdfOf(user, url) { // authorised redirect, then the presigned link
  const r = await fetch(BE + url, { headers: { Authorization: `Bearer ${await token(user)}` }, redirect: "manual" });
  if (r.status !== 302) return { status: r.status, body: await r.text() };
  const loc = r.headers.get("location"); const f = await fetch(loc); return { status: f.status, bytes: Buffer.from(await f.arrayBuffer()) };
}
export async function soa(user, matter, from, to, extra = {}) {
  const r = await call(user, "POST", `/api/matters/${matter}/statements`, { periodStart: from, periodEnd: to, ...extra }, q);
  if (r.status >= 300) return { status: r.status, data: r.data };
  const p = await pdfOf(user, `/api/generated-documents/${r.data.id}/download`);
  return { status: r.status, id: r.data.id, html: r.data.htmlPreview, pdf: p.bytes, pdfStatus: p.status, summary: r.data.summary, trust: r.data.containsTrustData };
}
export async function cts(user, clientId, template = tplId("client-trust-statement")) {
  const pv = await call(user, "POST", `/api/templates/${template}/preview`, { entityId: clientId }, q);
  if (pv.status >= 300) return { status: pv.status, data: pv.data };
  const r = await fetch(`${BE}/api/templates/${template}/generate`, { method: "POST", headers: { Authorization: `Bearer ${await token(user)}`, "Content-Type": "application/json" }, body: JSON.stringify({ entityId: clientId, saveToDocuments: false, acknowledgeWarnings: true }) });
  return { status: pv.status, html: pv.data.html, pdfStatus: r.status, pdf: Buffer.from(await r.arrayBuffer()) };
}
export function poppler(args, file) { const d = path.dirname(file); return execFileSync("docker", ["run", "--rm", "-v", `${d}:/w`, "-w", "/w", "poppler681b", ...args]).toString(); }
export const pdfText = (file) => poppler(["pdftotext", "-layout", path.basename(file), "-"], file);
export function pages(file, out, r = 70) { poppler(["pdftoppm", "-r", String(r), "-png", path.basename(file), out], file); }
/** the body only, volatile bits out (generation date, SOA reference; investment references are the same database's) */
export const norm = (t) => t.replace(/<style>[\s\S]*?<\/style>/g, "<style/>").replace(/SOA-[0-9a-f]{8}-\d{8}/g, "SOA-x").replace(/(<strong>Generated: <\/strong>)[^<]*/g, "$1x").replace(/(<strong>Statement Date:<\/strong> )[^<]*/g, "$1x");
export function save(dir, name, d) {
  fs.mkdirSync(dir, { recursive: true }); fs.writeFileSync(path.join(dir, name + ".html"), d.html);
  if (d.pdf) { const f = path.join(dir, name + ".pdf"); fs.writeFileSync(f, d.pdf); fs.writeFileSync(path.join(dir, name + ".txt"), pdfText(f)); }
}
export const textOf = (h) => h.replace(/<style>[\s\S]*?<\/style>/g, "").replace(/<\/(td|th)>/g, " | ").replace(/<\/(tr|p|h\d|li|div)>/g, "\n").replace(/<[^>]+>/g, "").replace(/&nbsp;/g, " ").replace(/&middot;/g, "·").replace(/[  ]/g, " ").replace(/[ \t]+/g, " ").replace(/\n\s*\n+/g, "\n").trim();
