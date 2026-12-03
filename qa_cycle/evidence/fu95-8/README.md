# FU-95-8 — MCP_ACCESS front door (F-682B-2, D-210)

Branch `fix/mcp-access-front-door`. Code head verified: `a90fbb6b5`.

| File | What |
|---|---|
| `red-McpAuthEnforcementTest.txt` | RED: the new transport tests on main's code (commit `932cdc47a`). A plain Member (VIEW_TRUST, no MCP_ACCESS) gets real data from `list_trust_accounts`, `get_trust_balance`, `list_trust_transactions`, `list_matters`, `list_clients`, `kazi_ping`, etc., and no `mcp.access.denied` (MCP_ACCESS) row is written for any tool or resource (46 soft failures across 2 tests). |
| `green-targeted.txt` | GREEN: `mcp.**` 176/0/0; `integration.ai.**`, `architecture.**`, `WireVocabularyContractTest`, `orgrole.**`, `security.**` 371/0/0. `McpToolContractTest` green (catalogue unchanged). |
| `gate-backend-verify.txt` | Full `bash scripts/verify.sh`: 8792 testcases / 0 F / 0 E / 55 skipped (baseline 8785; +7 new). |
| `gate-e2e-legal-lifecycle.txt` | `test:e2e:legal-lifecycle` on a fresh stack: 105 passed. |
| `obs/obs.sh`, `obs/console.txt`, `obs/out/` | OBS over the real `/mcp` transport on a fresh E2E stack (below). |

## OBS (2026-12-03T23:04:57Z, fresh `e2e-down.sh && e2e-up.sh` from this worktree)

Script `obs/obs.sh` (bash; curl + mock IDP tokens; API-only mutations; psql read-only). Carol's role and
overrides are captured first and restored in a trap; `91-carol-capabilities-after` equals `03-…-before`
(Member role, no overrides).

| # | Call (Carol) | Expected | Observed |
|---|---|---|---|
| 10 | `initialize` + `notifications/initialized` without MCP_ACCESS | handshake succeeds (§11.3) | 200, `Mcp-Session-Id` issued |
| 12 | `tools/list` | full catalogue still listed | 22 tools |
| 13 | `list_trust_accounts` (trust) | forbidden | `isError:true`, `{"error":"forbidden",…}` |
| 14 | `get_trust_balance` (trust) | forbidden | forbidden |
| 15 | `list_matters` (non-trust) | forbidden | forbidden |
| 16 | `list_clients` (non-trust) | forbidden | forbidden |
| 17 | `kazi_ping` | forbidden | forbidden |
| 18 | `resources/read kazi://client/{random}` | forbidden | contents text `{"error":"forbidden",…}` |
| 20 | Alice: `PUT /api/members/{carol}/role` Member + `["+MCP_ACCESS"]` | 200, MCP_ACCESS effective | 200, `MCP_ACCESS` in effectiveCapabilities |
| 23–27 | same calls after the grant (new session) | work | `list_trust_accounts` (masked `••••` number), `get_trust_balance`, `list_matters`, `list_clients` → `isError:false`; `kazi_ping` → `ok` |
| 92 | audit (`out/92-audit-events-mcp.txt`) | denial rows with deniedGate MCP_ACCESS; invoked rows after grant | 6 × `mcp.access.denied` deniedGate `MCP_ACCESS` (5 tools + `kazi://client`), 4 × `mcp.tool.invoked` after the grant (`kazi_ping` does not audit on success — unchanged), 2 × `mcp.session.opened` |

HB-10 / secrets: `grep -rlE "0123456789|eyJ" obs/out/` matches no file.

A first OBS run on an earlier fresh stack gave identical results; its output files printed each JSON-RPC
line twice (an `sed` quirk in the script), so the script was fixed and re-run on a newly rebuilt stack.
