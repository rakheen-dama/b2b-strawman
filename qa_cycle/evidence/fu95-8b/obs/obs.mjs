// FU-95-8b OBS — grant "MCP access" to Carol (plain Member) through the member override panel, as
// Alice (owner), on the fresh E2E mock-auth stack (http://localhost:3001). Then read it back through
// the UI (after a reload) and the API, prove the effect over the real MCP transport (kazi_ping as
// Carol: forbidden before, ok after), revoke it again through the UI, and restore whatever state
// differs in a finally. Set-up/read-back only through public APIs; no SQL.
// Usage (from the checkout root): node qa_cycle/evidence/fu95-8b/obs/obs.mjs   — exits 1 on failure.
import { randomUUID } from "node:crypto";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const DIR = path.dirname(fileURLToPath(import.meta.url));
const { chromium } = await import(
  path.join(DIR, "../../../../frontend/node_modules/@playwright/test/index.mjs")
);
const FE = "http://localhost:3001";
const BE = "http://localhost:8081";
const IDP = "http://localhost:8090";
const ORG = "e2e-test-org";
const LOG = path.join(DIR, "obs.log");
fs.writeFileSync(LOG, `start ${new Date().toISOString()}\n`);
const note = (s) => {
  console.log(s);
  fs.appendFileSync(LOG, s + "\n");
};
let failures = 0;
function check(id, what, ok, detail = "") {
  note(`${ok ? "PASS" : "FAIL"} ${id} ${what}${detail ? ` — ${detail}` : ""}`);
  if (!ok) failures++;
}

const tokens = {};
async function token(u, role) {
  if (tokens[u]) return tokens[u];
  const r = await fetch(`${IDP}/token`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ userId: `user_e2e_${u}`, orgId: ORG, orgSlug: ORG, orgRole: role }),
  });
  return (tokens[u] = (await r.json()).access_token);
}
const alice = () => token("alice", "owner");
const carol = () => token("carol", "member");

async function api(tok, method, p, body) {
  const headers = { Authorization: `Bearer ${tok}` };
  if (method !== "GET") headers["Idempotency-Key"] = randomUUID();
  if (body !== undefined) headers["Content-Type"] = "application/json";
  const r = await fetch(BE + p, {
    method,
    headers,
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  const text = await r.text();
  let data = null;
  try {
    data = text ? JSON.parse(text) : null;
  } catch {
    data = text;
  }
  note(`  api ${method} ${p} -> ${r.status} ${JSON.stringify(data)?.slice(0, 400)}`);
  return { status: r.status, data };
}

/** One MCP session as `tok`, then tools/call kazi_ping; returns the parsed tool result. */
async function mcpPing(tok, label) {
  const base = {
    Authorization: `Bearer ${tok}`,
    "Content-Type": "application/json",
    Accept: "application/json, text/event-stream",
  };
  const rpc = async (session, body) => {
    const headers = session ? { ...base, "Mcp-Session-Id": session } : base;
    const r = await fetch(`${BE}/mcp`, { method: "POST", headers, body: JSON.stringify(body) });
    const text = await r.text();
    const line = text
      .split("\n")
      .map((l) => l.replace(/^data:/, "").trim())
      .find((l) => l.startsWith("{"));
    return { status: r.status, session: r.headers.get("mcp-session-id"), json: line ? JSON.parse(line) : null };
  };
  const init = await rpc(null, {
    jsonrpc: "2.0",
    id: 1,
    method: "initialize",
    params: {
      protocolVersion: "2025-06-18",
      capabilities: {},
      clientInfo: { name: "fu95-8b-obs", version: "1" },
    },
  });
  await rpc(init.session, { jsonrpc: "2.0", method: "notifications/initialized" });
  const call = await rpc(init.session, {
    jsonrpc: "2.0",
    id: 2,
    method: "tools/call",
    params: { name: "kazi_ping", arguments: {} },
  });
  const result = call.json?.result;
  const text = result?.content?.map((c) => c.text).join(" ") ?? JSON.stringify(call.json);
  note(`  mcp ${label} kazi_ping -> http ${call.status} isError=${result?.isError} ${text.slice(0, 300)}`);
  return { isError: result?.isError === true, text };
}

// The member panel (a right-hand sheet) once its slide-in has settled.
const shot = async (page, name) => {
  await page.waitForTimeout(800);
  await page.locator('[data-slot="sheet-content"]').screenshot({ path: path.join(DIR, name) });
};

let browser;
let carolId;
let memberRoleId;
let origOverrides;
let mcpWasEnabled;
try {
  // --- set-up and the before state (APIs) ---
  const status = await api(await alice(), "GET", "/api/integrations/mcp/status");
  mcpWasEnabled = status.data?.effectivelyEnabled === true;
  if (!mcpWasEnabled) {
    const en = await api(await alice(), "POST", "/api/integrations/mcp/enable", {
      consentVersion: "popia-egress-v1",
    });
    check("S1", "MCP connector enabled for the firm (set-up)", en.status < 300);
  }
  const members = await api(await alice(), "GET", "/api/members");
  carolId = members.data.find((m) => m.email.startsWith("carol")).id;
  const roles = await api(await alice(), "GET", "/api/org-roles");
  memberRoleId = roles.data.find((r) => r.isSystem && r.slug === "member").id;
  const before = await api(await alice(), "GET", `/api/members/${carolId}/capabilities`);
  origOverrides = before.data.overrides;
  if (before.data.roleName !== "Member") throw new Error(`Carol is on ${before.data.roleName}`);
  check("B1", "Carol (Member) does not hold MCP_ACCESS before", !before.data.effectiveCapabilities.includes("MCP_ACCESS"));
  const pingBefore = await mcpPing(await carol(), "carol-before");
  check("B2", "kazi_ping as Carol is forbidden before the grant", pingBefore.isError && /forbidden/.test(pingBefore.text));

  // --- grant through the UI, as Alice ---
  browser = await chromium.launch();
  const ctx = await browser.newContext({ viewport: { width: 1280, height: 900 }, locale: "en-ZA" });
  const page = await ctx.newPage();
  await page.goto(`${FE}/mock-login`);
  await page.getByLabel("Select User").selectOption({ label: "Alice (Owner)" });
  await page.getByRole("button", { name: "Sign In", exact: true }).click();
  await page.waitForURL(/\/org\/e2e-test-org\/dashboard/, { timeout: 60000 });

  const openCarol = async () => {
    await page.goto(`${FE}/org/${ORG}/team`);
    await page.locator(`[data-member-open="${carolId}"]`).click();
    const box = page.getByRole("checkbox", { name: "MCP access", exact: true });
    await box.waitFor({ timeout: 30000 });
    return box;
  };

  let access = await openCarol();
  check("U1", "the panel offers an unchecked \"MCP access\" row", (await access.getAttribute("data-state")) === "unchecked");
  check("U2", "the panel offers a \"MCP write\" row", (await page.getByRole("checkbox", { name: "MCP write", exact: true }).count()) === 1);
  await access.click();
  check("U3", "ticked", (await access.getAttribute("data-state")) === "checked");
  await shot(page, "01-carol-mcp-access-ticked.png");
  await page.getByRole("button", { name: "Save", exact: true }).click();
  await access.waitFor({ state: "detached", timeout: 30000 });

  // --- read back: UI after a reload, then the API ---
  await page.reload();
  access = await openCarol();
  check("R1", "after reload the \"MCP access\" row is checked (marked +)", (await access.getAttribute("data-state")) === "checked");
  await shot(page, "02-carol-mcp-access-persisted.png");
  const after = await api(await alice(), "GET", `/api/members/${carolId}/capabilities`);
  check("R2", "GET /api/members/{id}/capabilities: +MCP_ACCESS override, MCP_ACCESS effective, no MCP_WRITE",
    after.data.overrides.includes("+MCP_ACCESS") &&
      after.data.effectiveCapabilities.includes("MCP_ACCESS") &&
      !after.data.effectiveCapabilities.includes("MCP_WRITE") &&
      after.data.roleName === "Member");
  const pingAfter = await mcpPing(await carol(), "carol-granted");
  check("R3", "kazi_ping as Carol works after the grant", !pingAfter.isError);

  // --- revoke through the UI ---
  await access.click();
  check("V1", "unticked", (await access.getAttribute("data-state")) === "unchecked");
  await page.getByRole("button", { name: "Save", exact: true }).click();
  await access.waitFor({ state: "detached", timeout: 30000 });
  await page.reload();
  access = await openCarol();
  check("V2", "after reload the row is unchecked again", (await access.getAttribute("data-state")) === "unchecked");
  const revoked = await api(await alice(), "GET", `/api/members/${carolId}/capabilities`);
  check("V3", "GET: the +MCP_ACCESS override is gone", !revoked.data.overrides.includes("+MCP_ACCESS") && !revoked.data.effectiveCapabilities.includes("MCP_ACCESS"));
  const pingRevoked = await mcpPing(await carol(), "carol-revoked");
  check("V4", "kazi_ping as Carol is forbidden again", pingRevoked.isError && /forbidden/.test(pingRevoked.text));
} catch (e) {
  check("X", "unexpected error", false, String(e?.stack ?? e));
} finally {
  // Restore Carol's overrides and the connector state if anything differs from the start.
  try {
    if (carolId && memberRoleId && origOverrides) {
      const now = await api(await alice(), "GET", `/api/members/${carolId}/capabilities`);
      if (JSON.stringify([...now.data.overrides].sort()) !== JSON.stringify([...origOverrides].sort()) || now.data.roleName !== "Member") {
        await api(await alice(), "PUT", `/api/members/${carolId}/role`, {
          orgRoleId: memberRoleId,
          capabilityOverrides: origOverrides,
        });
        note("  restored Carol's overrides");
      }
    }
    if (mcpWasEnabled === false) {
      await api(await alice(), "POST", "/api/integrations/mcp/revoke");
      note("  connector revoked again (was off at start)");
    }
  } catch (e) {
    check("F", "restore", false, String(e));
  }
  await browser?.close();
  note(`end ${new Date().toISOString()} — ${failures === 0 ? "ALL PASS" : `${failures} FAILURE(S)`}`);
  process.exit(failures === 0 ? 0 : 1);
}
