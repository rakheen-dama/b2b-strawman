# FU-95-11 evidence — firm Statements list names the general part of the total (several accounts)

Code head `cbadf0cce` (branch `fix/fu95-11-statements-list-total`, base `2dcf1db41`). Every run below
was on that code head, from this worktree, holding `/tmp/kazi-heavy.lock`. Node v20.11.1,
`NODE_OPTIONS=""`, `SHELL=/bin/bash`.

| File | What |
|---|---|
| `01-red.txt` | New tests on the base, before the fix: backend 8 run / 3 failed (the multi-account cases; the 5 null and withheld cases already pass and guard the fix), frontend 6 run / 1 failed |
| `02-green-targeted.txt` | After the fix: backend `verticals/legal/statement/**` 145 run / 0 failed; frontend file 6 / 6 |
| `verify-backend.txt` | Full `bash scripts/verify.sh` tail and the `<testcase>` count |
| `raw/e2e-two-accounts.txt` | two-accounts project, fresh stack 1: 13 passed |
| `raw/e2e-legal-lifecycle.txt` | legal-lifecycle chromium project, fresh stack 2: 105 passed |
| `raw/e2e-legal-depth-ii.txt` | legal-depth-ii, fresh stack 3: 40 passed, 4 skipped (the known `test.fixme` SoA download + 3 opt-in null-prefetch probes) |
| `obs.mjs` | OBS script (library Playwright from `frontend/node_modules`, paths relative to the checkout; exits non-zero on any failed check) |
| `obs-two.txt`, `shots/obs-two-*.png` | Stack 1 after the two-accounts suite: Alice generates the SoA for Mlambo (November) from the Statements tab |
| `obs-one.txt`, `shots/obs-one-*.png` | Stack 2 after the legal-lifecycle suite: Alice generates the SoA for the Moroka estate (one account) from the Statements tab |

## OBS

UI only (mock-auth stack on :3001, no SQL, no API writes).

- **Two accounts** (`obs-two.txt`): the document prints "Total held in trust, all accounts: R 145 000,00"
  and "Of the total held in trust, general trust money: R 125 000,00" (the fixture's figures,
  `qa_cycle/evidence/phase95-exit/fixture.md`). The new row reads **R 125 000,00** with a muted second
  line **"General part of R 145 000,00 total held in trust"**. The column header is still "Trust balance
  held". 5 / 5 PASS.
- **One account** (`obs-one.txt`): the document prints "Trust balance held: R 241 500,00" and no
  all-accounts total. The row cell is exactly "R 241 500,00": no second line, no child elements
  (markup unchanged). 6 / 6 PASS.

Honesty note: the first `obs.mjs two` run reported 4 FAILs that were bugs in the script, not the
product. The header was read with `innerText`, which CSS upper-cases. The document amount regex
needed a space after "R", but the preview prints "R145 000,00". That run's own output already showed
the correct row: "R 125 000,00 General part of R 145 000,00 total held in trust". The script was
fixed to use `textContent` and a tolerant regex, then re-run. `obs-two.txt` is that re-run, which
generated a second statement row. The tab screenshot shows both new rows and the statement the
two-accounts suite generated earlier.
