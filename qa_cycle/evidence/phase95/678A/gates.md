# 678A gates — PR #1914, head 985fa8a4c (2026-12-01), squash 05a070919

| Gate | Baseline `main` f8e66c00c | 985fa8a4c |
|---|---|---|
| BE-VERIFY | 8407 / 0 / 55 skipped | 8504 / 0 / 55 skipped (29:49 min) |
| FE-GATE | 565 files / 5805 + 2 skipped | 569 files / 5848 + 2 skipped; lint, typecheck, format:check, build 0 |
| legal-lifecycle | 105 | 105 |
| legal-depth-ii | 40 + 4 skipped | 40 + 4 skipped |
| exit-month | 16 | 16 |
| take-on | 17 | 17 |
| portal e2e | 34 | 34 |

Each e2e suite on its own fresh stack built from the branch. Backend CI and Frontend CI pass on the same head.
Audit registry pin 103. Migration taken: V40. OBS: `obs/README.md` (5h and 22k DEFERRED).
OBS fixture note (architecture delta L-D): `06-demo.mjs` also calls `/internal/orgs/provision` with the committed e2e API key.
