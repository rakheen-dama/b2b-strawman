# FU-95-8b — grant MCP access / MCP write in the role and member UI

Backlog row 8b (`tasks/phase95-review-backlog.md`), founder ruling 2026-12-04 (`tasks/handover-2026-12-04.md`).
Branch `fix/grant-mcp-access-in-role-ui`, code head `fc4997a3d` (on `origin/main` `7020deddd`, after #1938). The first full pass ran on `7e1cae388` (on `af3f0b0aa`); #1938 merged afterwards, so the branch was rebased and every gate and the OBS were re-run.

## Bug

Since #1934 every MCP tool call and resource read needs `MCP_ACCESS`, and MCP writes need `MCP_WRITE`
(`backend/.../orgrole/Capability.java:56,64`). Owner/admin hold both; the default Member role holds
neither (ADR-304). The role dialog, the member override panel, the invite-form pills and the capability
reference are all driven by `CAPABILITY_META` (`frontend/lib/capabilities.tsx`), which listed neither, and
`CAPABILITIES` lacked both. A firm could grant MCP access only through the API.

## Fix

`MCP_ACCESS` ("MCP access") and `MCP_WRITE` ("MCP write") added to `CAPABILITIES` and `CAPABILITY_META`.
No backend change. The backend already accepts both: role create/update validates with
`Capability.fromString` and member overrides with `Capability.ALL_NAMES` (`OrgRoleService.java:325,524`).
The default Member role is unchanged. The system Admin card lists `Object.values(CAPABILITIES)`. That is
correct because neither capability is in `Capability.OWNER_ONLY`, so `OrgRoleService.effectiveCapabilities`
gives the admin both. A new pin (`capabilities.test.tsx`) keeps owner-only capabilities out of `CAPABILITIES`.

## Files

| File | What |
|------|------|
| `red-vitest.txt` | RED: 9 new tests fail on main's code (no "MCP access"/"MCP write" rows, cells or pills) |
| `green-targeted.txt` | GREEN: targeted role/team/capability tests after the fix, 88/88 (on `7e1cae388`) |
| `gate-frontend.txt` | Full frontend gate on `fc4997a3d`: lint 0 errors / 74 warnings, prettier clean, vitest 6470 passed + 2 skipped, build OK (first pass on `7e1cae388` below it) |
| `gate-e2e.txt` | Legal browser suites, each on its own fresh stack built from this worktree |
| `obs/obs.mjs`, `obs/obs.txt` (the run log) | OBS on the fresh e2e stack (see below). Exits 1 on any FAIL |
| `obs/01-carol-mcp-access-ticked.png`, `obs/02-carol-mcp-access-persisted.png` | Carol's panel: ticked, then still ticked (`+`) after save and reload |

## Gates

- Frontend (`gate-frontend.txt`, on `fc4997a3d`): exit 0. Lint 0 errors / 74 warnings (main baseline).
  Vitest 6470 passed + 2 skipped: the main baseline after #1938 (6459 + 2), plus the 11 new tests.
- E2E (`gate-e2e.txt`). Each suite ran on its own fresh stack built from the code head (`fc4997a3d`, and before that `7e1cae388`), and every suite
  passed on its first run: legal-lifecycle 105, legal-depth-ii 40 + 4 skipped, navigation 17, take-on 17,
  two-accounts 13, portal 34, exit-month 16. All counts equal the baselines.
- Backend: no change, so no verify was run.

## OBS (fresh e2e stack built from `fc4997a3d`, mock auth, 13 PASS / 0 FAIL; also 13/0 on `7e1cae388`)

Run from the checkout root with `node qa_cycle/evidence/fu95-8b/obs/obs.mjs`.

- Set-up through the API: the MCP connector is enabled (it was off on the fresh stack). Carol is on the
  Member role with no overrides and does not hold `MCP_ACCESS`. A real MCP session as Carol gets
  `kazi_ping` → `{"error":"forbidden"}`.
- As Alice in the browser: Team → Carol. The panel shows unchecked "MCP access" and "MCP write" rows.
  Alice ticks "MCP access" and saves.
- Reload and reopen: the row is still checked and marked `+`. `GET /api/members/{id}/capabilities` returns
  overrides `["+MCP_ACCESS"]`, `MCP_ACCESS` effective and no `MCP_WRITE`. Carol's `kazi_ping` now returns `ok`.
- Revoke in the UI: untick and save. After a reload the row is unchecked, the override is gone and
  `kazi_ping` is forbidden again.
- `finally`: Carol's overrides are compared with the start state (already equal, so no write), and the
  connector is revoked because it was off at the start.
