# FU-95-2b evidence — a stale wizard tab cannot record or match on a statement no draft uses

Branch `fix/trust-recon-stale-tab-record`. Code head for every gate below: `54e723f20`. Lock `/tmp/kazi-heavy.lock` held for verify, e2e and OBS.

| Gate | Result | Artefact |
|---|---|---|
| Red on main's code (`StatementLineStaleTabIntegrationTest`, commit `da1afd483`) | 8 of 9 fail; money moved, 200 instead of 409 | `red-run.log` |
| Green with the fix | 9 / 9 | `green-run.log` |
| Inner loop `trustaccounting/**` + `architecture/**`, strict rule before fixtures | 1331 run, 63 failures + 80 errors (the 143 tests that recorded / matched without a draft) | `inner-loop-1-failures.log` |
| Inner loop after the fixture changes | 1342 / 0 / 0 / 29 skipped | `inner-loop-3.log` |
| Full backend verify (`bash scripts/verify.sh`) | 8748 testcases / 0 / 0 / 55 skipped, 992 reports, BUILD SUCCESS 33:11 | `raw/be-verify-summary.txt`, `raw/verify-tests-summary.log` (per-class lines; the 14 MB full log is not committed) |
| `test:e2e:exit-month`, fresh stack, portal on :3002 | 16 passed | `raw/e2e-exit-month.log` |
| `test:e2e:legal-lifecycle`, fresh stack | 105 passed | `raw/e2e-legal-lifecycle.log` |
| OBS, two tabs, Alice (`obs/01-stale-tab.mjs`) | 11 / 11 PASS | `obs/01-stale-tab.log`, `obs/*.png` |

OBS (Chromium via the Playwright library, node 20.11.1, set-up through the public API, psql read-only):

- X: tab A on step 4 of a new draft; tab B opens the wizard, is offered the draft, discards it; tab A clicks Record on the
  interest line → the dialog shows the 409 sentence; the line stays UNMATCHED, no trust row, cashbook 0.00 (`01-X-tabA-record-refused.png`).
- Y: same with Match (a deposit of R 250,00 against an unmatched line) → the wizard banner shows the 409 sentence; the line stays
  UNMATCHED and the deposit unlinked (`01-Y-tabA-match-refused.png`).
- Z: control, one tab with its draft in place: Record goes through (RECORDED / FUND_INTEREST, cashbook 4.00).
- Re-point (tab B continuing the draft with another statement) has no browser path from the resume card; it is covered by
  `record_afterTheDraftMovedToAnotherStatement_isRefused`, `manualMatch_afterTheDraftMovedToAnotherStatement_isRefused` and the race
  `aRecordWaitingOnARepoint_isRefusedOnceItCommits`.

`obs/00-first-attempt.*`: the first run on the exit-month stack stopped at an evidence query (wrong audit column) after X1–X5 had passed;
the script was fixed and re-run in full on the legal-lifecycle stack.
