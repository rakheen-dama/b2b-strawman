// 683A OBS fixture: two more clients (Beta, Gamma) with a matter each, through the public API.
import { call, ok, note, openLog, psql, S } from "./lib.mjs";
openLog("01-clients.log");
const q = { quiet: true };
async function client(name) {
  const c = await ok("alice", "POST", "/api/clients", { name, email: `${name.split(" ")[0].toLowerCase()}@obs.example.com`, phone: "+27110000000", addressLine1: "1 Long Street", city: "Cape Town", postalCode: "8001", country: "ZA", notes: "obs" }, q);
  await ok("alice", "POST", `/api/clients/${c.id}/transition`, { targetStatus: "ONBOARDING", notes: "obs" }, q);
  for (const cl of await ok("alice", "GET", `/api/clients/${c.id}/checklists`, undefined, q)) for (const i of cl.items ?? []) { if (["COMPLETED", "SKIPPED"].includes(i.status)) continue; const r = await call("alice", "PUT", `/api/checklist-items/${i.id}/complete`, { notes: "obs" }, q); if (r.status >= 300) await call("alice", "PUT", `/api/checklist-items/${i.id}/skip`, { reason: "obs" }, q); }
  if ((await ok("alice", "GET", `/api/clients/${c.id}`, undefined, q)).lifecycleStatus !== "ACTIVE") await ok("alice", "POST", `/api/clients/${c.id}/transition`, { targetStatus: "ACTIVE", notes: "obs" }, q);
  const m = await ok("alice", "POST", "/api/matters", { name: `${name.split(" ")[0]} Matter`, description: "obs", clientId: c.id }, q);
  note(`client ${name} ${c.id} matter ${m.id}`);
}
await client("Beta Holdings"); await client("Gamma Trading");
psql(`select c.name, c.lifecycle_status, p.name from ${S}.customers c join ${S}.projects p on p.customer_id=c.id order by 1`);
