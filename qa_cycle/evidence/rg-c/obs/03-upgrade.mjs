// Run on stack S (the same database, backend rebuilt from the branch): the tenant created on main (v18)
// is reconciled to legal-za v19 at boot. Public API + the backend container log; no SQL.
import { execFileSync } from "node:child_process";
import path from "node:path";
import { ROOT, ok, note, openLog, check, done } from "./lib.mjs";
openLog("03-upgrade.txt");
const installed = await ok("alice", "GET", "/api/packs/installed");
const rows = Array.isArray(installed) ? installed : installed?.content ?? [];
const legal = rows.find((p) => p.packId === "legal-za");
note(`installed legal-za: ${JSON.stringify(legal)}`);
check("U", "GET /api/packs/installed: legal-za is at version 19", String(legal?.packVersion ?? legal?.version) === "19", legal?.packVersion ?? legal?.version);
const log = execFileSync("docker", ["compose", "-f", path.join(ROOT, "compose/docker-compose.e2e.yml"), "logs", "--no-color", "backend"], { maxBuffer: 64 * 1024 * 1024 }).toString();
const reconciled = log.split("\n").filter((l) => /legal-za/.test(l) && /v19|to 19|version 19/.test(l));
reconciled.slice(0, 5).forEach((l) => note(`log: ${l.slice(0, 400)}`));
check("U", "backend log: legal-za reconciled to v19", reconciled.length > 0, reconciled.length);
const errors = log.split("\n").filter((l) => /"level":"ERROR"|\bERROR\b/.test(l));
errors.slice(0, 5).forEach((l) => note(`error line: ${l.slice(0, 400)}`));
check("U", "backend log: no ERROR lines", errors.length === 0, errors.length);
done();
