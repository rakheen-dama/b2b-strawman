# 679A gates

| Gate | Result |
|---|---|
| Characterisation (679.1) | `red-679.1.txt`: one red (investment-only firm), one green (SECTION_86 primary, S-2) on e9d1e30d5 |
| Backend Tier 2 (brief §12 list) | 333 `<testcase>`, 0 failures, 0 errors, 0 skipped (2026-12-01, on the code of this branch) |
| Wire pin (ADR-365) | `TrustAccountRef` newly pinned (seven fields); no other record changed |
| FE lint / typecheck / format:check / build | exit 0 each (lint: 0 errors, 74 warnings, none in the new files) |
| FE full vitest | 576 files; 5944 passed, 2 skipped (baseline 569 / 5848 + 2) |
| Full backend verify | NOT run here; the orchestrator owns it |
| OBS (679.8) | pending (orchestrator) |
| E2E-LEGAL | not run in 679A (M-6; 679B checkpoint) |
