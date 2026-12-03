// The upgrade on M's database after `e2e-rebuild.sh backend` from this branch: the boot log, pack_install,
// and the platform Statement of Account row = the v18 body (canonical sha256 as ContentHashUtil.hashOf).
import { createHash } from "node:crypto";
import { spawnSync } from "node:child_process";
import { sql, S, note, openLog, check, eq, done } from "./lib.mjs";
openLog("05-upgrade.txt");
const schema = S();
const canon = (v) => Array.isArray(v) ? `[${v.map(canon).join(",")}]`
  : v && typeof v === "object" ? `{${Object.keys(v).sort().map((k) => JSON.stringify(k) + ":" + canon(v[k])).join(",")}}`
  : JSON.stringify(v);
const sha = (v) => createHash("sha256").update(canon(v), "utf8").digest("hex");
const V17 = "6ffc00541fde2dc418f4003d270cf065d30f4c600cfd859a140163e509858525";
const V18 = "c120a4f0bd0b3477a76df0cc298649ecd0b06b3558186be80c47946631342925";

const dl = spawnSync("docker", ["logs", "e2e-backend"], { maxBuffer: 1 << 28 });
const logs = dl.stdout.toString() + dl.stderr.toString();
const lines = logs.split("\n").filter((l) => /legal-za/.test(l) && /Reconcil/.test(l)).map((l) => { try { const j = JSON.parse(l); return `${j["@timestamp"]} ${j.log?.level} ${j.message}`; } catch { return l.slice(0, 300); } });
for (const l of [...new Set(lines)]) note("log: " + l);
check("U", 'boot log: "Reconciled template pack legal-za to v18"', lines.some((l) => /legal-za to v18/.test(l)));
eq("U", "pack_install legal-za version", sql(`select pack_version from ${schema}.pack_install where pack_id='legal-za'`), "18");
const rows = sql(`select id, source, coalesce(source_template_id::text,'-'), content::text from ${schema}.document_templates where pack_template_key='statement-of-account'`).split("\n").filter(Boolean);
note(`statement-of-account rows: ${rows.length}`);
for (const r of rows) {
  const [id, source, from, ...content] = r.split(" | ");
  const h = sha(JSON.parse(content.join(" | ")));
  note(`  ${id} ${source} clone-of ${from} body sha256 ${h} ${h === V18 ? "(v18)" : h === V17 ? "(v17)" : "(other)"}`);
}
check("U", "the platform SoA row carries the v18 body", rows.some((r) => r.split(" | ")[1] === "PLATFORM" && sha(JSON.parse(r.split(" | ").slice(3).join(" | "))) === V18));
const ctsRows = sql(`select content::text from ${schema}.document_templates where pack_template_key='client-trust-statement' and source='PLATFORM' and source_template_id is null`);
eq("U", "the platform CTS row keeps its v17 body (not edited in v18)", sha(JSON.parse(ctsRows)), "1ecdaaf13f97174bf2f2df75d70cf445ba5bc88a6f6877626178f0d5cb20c8d7");
done();
