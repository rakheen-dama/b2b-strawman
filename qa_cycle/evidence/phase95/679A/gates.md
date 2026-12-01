# 679A gates

| Gate | Result |
|---|---|
| Characterisation (679.1) | `red-679.1.txt`: one red (investment-only firm), one green (SECTION_86 primary, S-2) on e9d1e30d5 |
| Backend Tier 2 (brief §12 list) | 333 `<testcase>`, 0 failures, 0 errors, 0 skipped (2026-12-01, on the code of this branch) |
| Wire pin (ADR-365) | `TrustAccountRef` newly pinned (seven fields); no other record changed |
| FE lint / typecheck / format:check / build | exit 0 each (lint: 0 errors, 74 warnings, none in the new files) |
| FE full vitest | 576 files; 5944 passed, 2 skipped (baseline 569 / 5848 + 2) |
| Full backend verify | NOT run here; the orchestrator owns it |
| OBS (679.8) | observed on 74755f26a, before the review fixes: `obs/README.md`. The fixes below are not yet observed in a browser |
| E2E-LEGAL | not run in 679A (M-6; 679B checkpoint) |

## After the review fixes (PR #1915, 2026-12-01; these replace the counts above)

| Gate | Result |
|---|---|
| Red first | 11 of the new or re-pinned frontend cases failed on 74755f26a, and the isolation case of `TrustBalanceTrendIntegrationTest` (1 of 25). Mutations: the Place dialog on the live account id fails the binding case; full rows in `fundingAccounts` fail the HB-10 case |
| Backend Tier 2 (brief §12 list + `TakeOnReportsOverCutoverIntegrationTest`, the one direct caller of the trend) | 349 `<testcase>`, 0 failures, 0 errors, 0 skipped |
| FE lint / typecheck / format:check / build | exit 0 each (lint: 0 errors, 74 warnings, as before) |
| FE full vitest | 576 files; 5959 passed, 2 skipped |
| F-1 at 390 px | `overflow-wrap: anywhere` injected into the running e2e page (organisation `obs-empty-679a`): options with a child past their right edge 1 of 2 before, 0 of 2 after; the ordinary long name keeps its height (92 px) |
| OBS check 4 and F-2, F-3 | changed by the fixes: Record Transaction is absent on B (D-65); the pager keeps the resolved account; past the end redirects. To be observed again |
| Full backend verify | NOT run here; the orchestrator owns it |
