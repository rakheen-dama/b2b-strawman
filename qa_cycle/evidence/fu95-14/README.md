# FU-95-14 evidence: a report deep link without the report's own capability shows the access-denied page

Code head `707e2bc72` (branch `fix/fu95-14-report-deeplink-denied`, base `8a7fc8970`). Every commit after
`707e2bc72` adds evidence or scripts only: `frontend/`, `packages/` and `pnpm-lock.yaml` are identical to the
code head. All runs were from this worktree, holding `/tmp/kazi-heavy.lock`. Node v20.11.1, `NODE_OPTIONS=""`,
`SHELL=/bin/bash`, pnpm `/opt/homebrew/bin/pnpm`.

## Reproduction (path confirmed)

`GET /api/report-definitions/{slug}` (`ReportingController.getReportDefinition`, `@RequiresCapability("FINANCIAL_VISIBILITY")`)
calls `ReportExportService.getBySlug`, which calls `ReportExecutionService.assertCanAccess(slug)` first. A caller
missing the report's extra capability gets `ForbiddenException` (403). The backend log lines for Carol's deep link
are in `raw/backend-403-before.txt` and `raw/backend-403-after.txt`: `path=/api/report-definitions/section-35-data-pack,
reason=This report requires the MANAGE_TRUST capability`. Carol holds VIEW_TRUST (system Member role), so only
MANAGE_TRUST is reported missing. On main, the page passed that 403 to `handleApiError`, which re-throws anything
that is not a 401, a subscription 403 or a 404, so the org layout's ErrorBoundary showed "Something went wrong"
(`shots/obs-before-1-carol-section-35.png`).

## Files

| File | What |
|---|---|
| `01-red.txt` | New tests on base `8a7fc8970`'s page.tsx (tests only): 12 run, 1 failed. The failure is the 403 case: the page throws the ApiError. The other 6 new cases (401/404/500, subscription 403, non-API error, allowed member) already pass on main and guard the fix. |
| `02-green-targeted.txt` | After the fix (head `707e2bc72`): 12 / 12 passed |
| `verify-frontend-excerpt.txt` | Full frontend gate as one `&&` chain: lint 0 errors / 74 warnings, typecheck clean, prettier clean, vitest 596 files / 6480 passed + 2 skipped (main 6473 + 7 new), build OK, `exit 0`. 02:54:31Z to 02:57:54Z. Full log: `raw/verify-frontend-full.txt` |
| `raw/e2e-legal-lifecycle.txt` | Fresh stack 1 (frontend image built from this worktree, 02:59:24Z): legal-lifecycle chromium project, 105 passed (3.0m), 02:59:58Z to 03:02:57Z |
| `raw/e2e-legal-depth-ii.txt` | Fresh stack 2: 40 passed, 4 skipped (1.9m), 03:09:28Z to 03:11:21Z. The skips are the known `test.fixme` and the 3 opt-in null-prefetch probes |
| `raw/e2e-navigation.txt` | Fresh stack 3: `e2e/tests/navigation/`, 17 passed (6.8s), 03:12:28Z to 03:12:35Z |
| `obs.mjs` | OBS script. It uses library Playwright from `frontend/node_modules`, resolves paths relative to the checkout and exits non-zero on any failed check |
| `obs-after.txt`, `shots/obs-after-*.png` | Stack 1 after the legal-lifecycle suite, with the fixed page: 9 / 9 PASS |
| `obs-before.txt`, `shots/obs-before-*.png` | Same stack with main's `page.tsx` swapped in (`e2e-rebuild.sh frontend`, image `b4b2445f`): 6 / 6 PASS. Asserts the bug: the crash panel, no access-denied page |
| `raw/backend-403-*.txt` | Backend `GlobalExceptionHandler` lines for Carol's Section 35 definition read during each OBS run |
| `raw/*.sh` | The runners used: targeted vitest, full frontend verify, fresh-stack suite runner |

Stacks 2 and 3: `e2e-up.sh` reused the stack-1 frontend layer from the build cache. The container image on both
was `sha256:e2c1b598…`, created 02:59:24Z, which is the stack-1 build of the fixed page, not the "before" image
`b4b2445f`. Each of the three stacks was freshly torn down (`e2e-down.sh`, volumes wiped) and brought up before
its suite. The stack was torn down after the last suite.

## OBS

UI only (mock-auth stack on :3001, no SQL, no API writes). Setup: Alice opens Team → Carol → Capabilities and
ticks Financial Visibility (a `+FINANCIAL_VISIBILITY` override on the system Member role), then saves. Carol now
has FINANCIAL_VISIBILITY + VIEW_TRUST, without MANAGE_TRUST. The `finally` block removes the override and reads it
back (RESTORE check: off).

- **After** (`obs-after.txt`): Carol's `/reports/section-35-data-pack` shows "You don't have access to Reports"
  with the "Go to dashboard" link to `/org/e2e-test-org/dashboard`. There is no crash panel and no Run Report button.
  Carol's `/reports/trust-receipts-payments` renders the runner. She runs it for the last 90 days and gets a
  5-row table. Alice's `/reports/section-35-data-pack` renders the Section 35 Data Pack runner.
- **Before** (`obs-before.txt`): the same Carol deep link shows "Something went wrong" (the bug). The other
  checks behave as above.

Honesty note: the first `obs.mjs after` run reported RP-RAN as PASS falsely. Its regex matched the
always-present "Export CSV" button, while the form actually showed "From Date is required". The script was fixed
to fill the dates and wait for a table column header or the explicit no-data line, then re-run. `obs-after.txt`
is that re-run, and `obs-before.txt` used the fixed script.
