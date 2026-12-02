// 683A OBS check 6b: Carol with a custom role without VIEW_TRUST (API part). Mode: setup | restore
import { call, ok, note, openLog, eq } from "./lib.mjs";
const mode = process.argv[2];
openLog(`06b-no-view-trust-${mode}.log`);
const roles = await ok("alice", "GET", "/api/org-roles", undefined, { quiet: true });
note("roles: " + roles.map((r) => `${r.name}${r.isSystem ? "(system)" : ""}=${r.id}`).join(", "));
const carolId = (await ok("carol", "GET", "/api/me/capabilities", undefined, { quiet: true })).memberId;
if (mode === "setup") {
  let role = roles.find((r) => r.name === "Matter viewer (no trust)");
  if (!role) role = await ok("alice", "POST", "/api/org-roles", { name: "Matter viewer (no trust)", description: "683A OBS: no VIEW_TRUST", capabilities: ["VIEW_LEGAL"] });
  await call("alice", "PUT", `/api/members/${carolId}/role`, { orgRoleId: role.id });
  await call("carol", "GET", "/api/me/capabilities");
  const r = await call("carol", "GET", "/api/trust-creditors/all-accounts?periodEnd=2026-11-30");
  eq("6b-403", "no VIEW_TRUST -> 403", r.status, 403);
} else {
  const member = roles.find((r) => r.name === "Member");
  await call("alice", "PUT", `/api/members/${carolId}/role`, { orgRoleId: member.id });
  await call("carol", "GET", "/api/me/capabilities");
  const r = await call("carol", "GET", "/api/trust-creditors/all-accounts?periodEnd=2026-11-30", undefined, { quiet: true });
  eq("6b-restored", "Carol back on Member -> 200", r.status, 200);
}
