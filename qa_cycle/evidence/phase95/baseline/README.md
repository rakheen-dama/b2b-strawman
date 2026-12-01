# Phase 95 baseline on `main` (task 678.1)

Measured on `main` @ `f8e66c00cc684a754a084e0381518dd8ccb6c4c7` on 2026-12-01, detached worktree `wt-678-baseline`, before any
Phase 95 code. Re-run, not copied. Node 20.11.1, macOS. 684A compares against these figures.

| Gate | Result | Previously recorded |
|---|---|---|
| BE-VERIFY (`./mvnw clean` + `scripts/verify.sh`) | exit 0, 30:11 min; **8407** `<testcase>` / 0 failed / **55** skipped | 8407 / 0 / 55 @`4199fe7e5` |
| FE-GATE lint, typecheck, format:check, build | all exit 0 | — |
| FE-GATE vitest | **565** files / **5805** passed + 2 skipped | 5805 |
| legal-lifecycle | **105** passed | 105 |
| legal-depth-ii | **40** passed + 4 skipped | 40 + 4 |
| exit-month (production portal on :3002) | **16** passed | 16 |
| take-on | **17** passed | 17 |
| portal e2e (`test:e2e:portal`, production portal on :3002) | **34** passed | 34 |
| Audit registry pin (`AuditEventTypeRegistryTest`) | **102** | 102 |
| Next free tenant migration | **V40** (latest `V39__d135_court_date_outcome_before_outcome.sql`) | V40 |

Each suite ran on its own fresh stack (`e2e-down.sh`, `e2e-up.sh`), mock auth, firm app on :3001.

**Two false starts, disclosed.** The first pass ran the five suites from one script that leaked environment variables into
later suites: `EXIT_MONTH_EVIDENCE_DIR` into take-on (its helper refuses a differing directory: 1 failed, 16 did not run), and
`PLAYWRIGHT_BASE_URL=http://localhost:3001` into the portal suite (it drove the firm app's mock login: 5 failed, 29 did not
run). The variables were scoped per suite and both suites re-run on fresh stacks of the same commit; the table shows the
re-runs. No product or test file was changed. Some inner-loop backend tests of the slice ran on the same machine during
the first three suites.

Logs on the build machine only: `/tmp/p95/base-{be,fe,e2e,e2e2}*`.
