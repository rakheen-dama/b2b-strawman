// node 13-module-off.mjs <dir>: trust_accounting off through the public API (PATCH vertical-profile null, owner), documents, then legal-za back.
import { call, ok, note, openLog, sql, S, state } from "./lib.mjs"; import { execFileSync } from "node:child_process"; const d = process.argv[2]; openLog(`13-module-off-${d}.txt`);
const mods = () => sql(`select vertical_profile, enabled_modules from ${S}.org_settings`); note("before " + mods());
try { note("off " + (await call("alice", "PATCH", "/api/settings/vertical-profile", { verticalProfile: null }, { quiet: true })).status + " " + mods()); note(execFileSync("node", ["02-capture.mjs", d, "dl", "old", "solo", "word"]).toString().split("\n").map((x) => x.slice(0, 210)).join("\n")); }
finally { note("on " + (await call("alice", "PATCH", "/api/settings/vertical-profile", { verticalProfile: "legal-za" }, { quiet: true })).status + " " + mods()); }
process.exit(0);
