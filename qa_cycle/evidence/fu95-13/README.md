# FU-95-13 evidence: the take-on report CSV title line

The bug: `TakeOnReportRenderer.renderCsv` wrote `# Trust take-on report — <account> at <date>` with
the account name escaped as a cell but placed mid-line. A spreadsheet treats those quotes as text,
so a comma in the name opened a second cell and a line break opened a new row. Either could start
with `=`. The fix writes the whole title line as one escaped cell, with line breaks in the name
folded to a space.

| File | What it is |
|------|------------|
| `01-red.txt` | The new integration test run against main's renderer. Both crafted names fail, the clean name passes. It also explains how the test's checks were settled. |
| `02-green-targeted.txt` | Every `takeon` package test plus `verticals.legal.trustaccounting.takeon`, on the fix: 410 tests, 0 failures. |
| `verify-backend-excerpt.txt` | Full `scripts/verify.sh` on code head f9427244b: 8851 testcases, 0 failures, 0 errors, 55 skipped, BUILD SUCCESS. |
| `obs.mjs` | The OBS script. Alice renames G, Bob commits, both download the CSV in the browser, then the checks run. G is renamed back in `finally`. |
| `obs-stack.txt` | Stack lifecycle: two fresh stacks (main's renderer, then the branch), the take-on spec steps 0–7 run on each, teardown. |
| `obs-before.txt` | Main's renderer. The raw first lines of the download, then `3 FAILED`: a cell starting `=HYPERLINK(`, a malformed title line, and a title that is not one line. |
| `obs-after.txt` | The branch. The title is one quoted cell on line 1, there are no formula cells or rows, and the result is `ALL PASS`. |
| `raw/before-results-step.csv`, `raw/before-reports-card.csv` | The browser's own downloads on main's renderer, unedited. The two are identical. |
| `raw/after-results-step.csv`, `raw/after-reports-card.csv` | The browser's own downloads on the branch, unedited. The two are identical. |
| `shots/obs-before-*.png`, `shots/obs-after-*.png` | The Results step after commit, and the Trust → Reports page, for each run. |
