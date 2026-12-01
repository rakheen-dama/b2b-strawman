# 679A gates

| Gate | Result |
|---|---|
| Characterisation (679.1) | `red-679.1.txt`: one red (investment-only firm), one green (SECTION_86 primary, S-2) on e9d1e30d5 |
| Backend Tier 2 (brief §12 list) | 333 `<testcase>`, 0 failures, 0 errors, 0 skipped (2026-12-01, on the code of this branch) |
| Wire pin (ADR-365) | `TrustAccountRef` newly pinned (seven fields); no other record changed |
| FE lint / typecheck / format:check / build | exit 0 each (lint: 0 errors, 74 warnings, none in the new files) |
| FE full vitest | 576 files; 5944 passed, 2 skipped (baseline 569 / 5848 + 2) |
| Full backend verify | NOT run here; the orchestrator owns it |
| OBS (679.8) | observed on 74755f26a, before the review fixes: `obs/README.md`. The fixes below were observed in round 2 on 412c1b370 (`obs/README.md`) |
| E2E-LEGAL | not run in 679A (M-6; 679B checkpoint) |

## After the review fixes (PR #1915, 2026-12-01; these replace the counts above)

| Gate | Result |
|---|---|
| Red first | 11 of the new or re-pinned frontend cases failed on 74755f26a, and the isolation case of `TrustBalanceTrendIntegrationTest` (1 of 25). Mutations: the Place dialog on the live account id fails the binding case; full rows in `fundingAccounts` fail the HB-10 case |
| Backend Tier 2 (brief §12 list + `TakeOnReportsOverCutoverIntegrationTest`, the one direct caller of the trend) | 349 `<testcase>`, 0 failures, 0 errors, 0 skipped |
| FE lint / typecheck / format:check / build | exit 0 each (lint: 0 errors, 74 warnings, as before) |
| FE full vitest | 576 files; 5959 passed, 2 skipped |
| F-1 at 390 px | `overflow-wrap: anywhere` injected into the running e2e page (organisation `obs-empty-679a`): options with a child past their right edge 1 of 2 before, 0 of 2 after; the ordinary long name keeps its height (92 px) |
| OBS check 4 and F-2, F-3 | changed by the fixes: Record Transaction is absent on B (D-65); the pager keeps the resolved account; past the end redirects. Observed again in round 2 |
| Full backend verify | NOT run here; the orchestrator owns it |

## Final gates — PR #1915, head bba53fe5c (2026-12-01), squash c6812acf7

| Gate | Baseline (678A) | bba53fe5c |
|---|---|---|
| BE-VERIFY (orchestrator, after the Tier 2 rows above) | 8504 / 0 / 55 skipped | 8521 / 0 / 55 skipped (29 min); +17 = the 17 added `@Test` |
| FE-GATE (re-run by the orchestrator) | 569 files / 5848 + 2 skipped | 576 files / 5959 + 2 skipped; lint, typecheck, format:check, build 0 |
| OBS | — | round 1 on 74755f26a 231/238, round 2 on 412c1b370 131/133; the two FAIL lines of round 2 are F-679A-14, -15. Product code is the same from 3dae17c6d to bba53fe5c. DEFERRED: F-679A-12 |
| E2E-LEGAL | — | not run (M-6; 679B checkpoint) |
| Backend CI / Frontend CI | — | pass on bba53fe5c |

No migration.
