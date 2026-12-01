// node 04-clone-docs.mjs <dir> : the clones' output for a one-account and for several-account clients
import path from "node:path"; import { DIR, state, note } from "./lib.mjs"; import * as D from "./docs.mjs";
const st = state.get(); const dir = process.argv[2]; const soaT = D.tplId("statement-of-account-custom"), ctsT = D.tplId("client-trust-statement-custom");
for (const [k, f, t] of [["solo", "2026-08-01", "2026-09-30"], ["dl", "2026-11-01", "2026-11-30"], ["two", "2026-09-01", "2026-09-30"]]) {
  const s = await D.soa("alice", st[k].m, f, t, { templateId: soaT }); D.save(path.join(DIR, dir), `clone-soa-${k}`, s); const c = await D.cts("alice", st[k].id, ctsT); D.save(path.join(DIR, dir), `clone-cts-${k}`, c); note(`${k} ${s.status} ${c.status}`);
}
