# FU-95-2c evidence: the investments screen records interest from a statement line only while a draft uses its statement

Branch `fix/trust-invest-interest-needs-draft`. Code head for every gate below: `c726f5e53`. `/tmp/kazi-heavy.lock` was held for the targeted runs, the verify, the full vitest, the e2e suites and the OBS.

| Gate | Result | Artefact |
|---|---|---|
| Red on the base code (`StatementLineStaleTabIntegrationTest`, test-only commit `753013b23`) | 4 of 14 fail. In all three refusal cases the cashbook moved by 95.00 instead of 0, and the race record went through | `red-StatementLineStaleTab.txt` |
| Green, targeted (10 classes: the changed tests and the trust-investment/statement-line classes) | 161 / 0 / 0 / 0 | `green-targeted.txt` |
| Full backend verify (`spotless:check` + `bash scripts/verify.sh`) | 992 reports, 8753 testcases / 0 / 0 / 55 skipped, BUILD SUCCESS 32:39 | `raw/be-verify-summary.txt`, `raw/be-verify-per-class.txt` |
| FE gate (node 20.11.1): lint, typecheck, format:check, full vitest, build | lint 0 errors (74 warnings, the main baseline, none in changed files), vitest 592 files / 6434 passed + 2 skipped, build exit 0 | `raw/fe-gate.txt`, `raw/fe-vitest-full.txt` |
| `test:e2e:legal-lifecycle`, fresh stack | 105 passed | `raw/e2e-legal-lifecycle.txt` |
| `test:e2e:legal-depth-ii`, fresh stack | 40 passed, 4 skipped (the same skips as the main baseline) | `raw/e2e-legal-depth-ii.txt` |
| `test:e2e:exit-month`, fresh stack, portal on :3002 (`PORTAL_BASE_URL`) | 16 passed | `raw/e2e-exit-month.txt` |
| `test:e2e:two-accounts`, fresh stack | 13 passed | `raw/e2e-two-accounts.txt` |
| OBS on the legal-lifecycle stack (`obs/01-investments-interest.mjs`) | 14 / 14 PASS | `obs/01-investments-interest.log`, `obs/*.png` |

`raw/run-e2e.sh` ran the four suites and the OBS. Its timeline is in `raw/e2e-summary.txt`: 11:37–11:48 UTC, 2026-12-03. Each suite ran on a stack torn down (`e2e-down.sh`: containers and volumes removed) and brought up again from this worktree.

## OBS

Chromium via the Playwright library. Set-up used the public API: a fresh funding account and a section 86(4) investment account, a R 1 000 deposit, and the placement, approved by Bob. Everything observed went through the browser, apart from B3. psql was used read-only.

- **A** (no reconciliation of the investment account): the Record interest dialog offers only "Bank advice — no statement line", with the note *"Interest is recorded from a statement line once the investment account's reconciliation has been started with that statement. Until then, record it from the bank advice."* (`01-A-no-draft.png`).
- **B** (statement S0 imported in the wizard, which then stopped before Review Matches, so no draft exists): S0's R 95,00 credit is not offered and the same note shows (`01-B-imported-no-draft.png`). A direct `POST /api/trust-investments/{id}/interest` naming S0's line gets 409 with the server's sentence. Nothing moved: the line is still UNMATCHED, there is no entry, and the cashbook is unchanged.
- **C** (wizard to Review Matches on S1, which carries the same movement and ends later, so the draft uses S1 and S0 stays imported): the dialog offers exactly S1's line and not S0's copy, with the draft wording (`01-C-draft-line-offered.png`). Recording it NET with a gross of R 100,00 left S1's line RECORDED/INVESTMENT_INTEREST, one entry, cashbook 1 095.00, and S0's line UNMATCHED (`01-C-recorded.png`).
- **Restore** (in `finally`, via the API): the recorded line was unmatched, the draft discarded and both statements discarded. No console errors and no HTTP status ≥ 400 in the browser during the run.

`obs/lib.mjs` is copied unchanged from `fu95-2b/obs/lib.mjs`.
