# FU-95-5 — F-679B-22: Back stayed enabled while Complete ran

Code head: `6cbeb7f2b` (branch `fix/trust-recon-wizard-back-during-complete`). Frontend only, no backend change.

| File | What |
|---|---|
| `vitest-red.txt` | Red on unfixed code: the committed test fails at `Back.toBeDisabled()`. A temporary reproduction (not committed) pressed Back three times to step 1, changed the period end, then let the server answer success. It fails because the completion screen never appears. |
| `fe-lint.txt`, `fe-typecheck.txt`, `fe-format.txt`, `fe-test.txt`, `fe-build.txt` | FE gate on the code head. All exit 0. Vitest: 592 files, 6436 passed + 2 skipped. |
| `raw/run-e2e.sh` | Runner. The OBS and each suite run on their own fresh stack built from this worktree, with `/tmp/kazi-heavy.lock` held. |
| `raw/e2e-summary.txt` | Times and counts for each run. |
| `raw/e2e-<suite>.txt` | Playwright output for legal-lifecycle, exit-month and two-accounts. |
| `obs/01-back-during-complete.mjs` | Browser OBS. Holds the completion request (the first server-action POST after Complete) in the browser for 6 s with a Playwright route. Exits non-zero on any failed check. |
| `obs/01-back-during-complete.txt` | OBS log, 14/14 PASS. The run wrote it as `.log`, which is gitignored. It was renamed and the script now writes `.txt`. The content is unchanged. |
| `obs/01-A-completing-held.png`, `obs/01-B-complete-shown.png` | The review step while the request is held, then the completion screen. |
