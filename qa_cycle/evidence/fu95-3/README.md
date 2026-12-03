# FU-95-3 evidence: the printed Client Ledger Statement names the client and the trust account

Branch `fix/trust-client-ledger-statement-header`. Code head for every gate below: `89ba1bfc0`. `/tmp/kazi-heavy.lock` was held for the full verify, the e2e suites and the OBS (released 2026-12-03 14:04 UTC).

| Gate | Result | Artefact |
|---|---|---|
| Red on main's product code (test-only commit `7714ab1b2`) | 20 run, 16 red: the 3 header tests (no `summary.header`, no "Client:" in HTML/PDF, no CSV lines) and 13 pack-seeder tests (ledger 5 not 6, no v6 entry) | `red-fu95-3.txt` |
| Security review finding (CSV metadata line not escaped) | red 1 of 15 on `fe69b666f` + the test, green after `2a0c9d299` | `red-green-csv-meta-injection.txt` |
| Full backend verify (`spotless:check` + `bash scripts/verify.sh`) | 993 reports, 8761 testcases / 0 / 0 / 55 skipped, BUILD SUCCESS 28:57. Run 1 on `2a0c9d299` failed only three trust-reports version pins (fixed in `89ba1bfc0`) | `raw/be-verify-summary.txt`, `raw/be-verify-per-class.txt` |
| FE gate | not run: no `frontend/` or `portal/` file changed | — |
| `test:e2e:legal-lifecycle`, fresh stack | 105 passed (run 1 and run 2) | `raw/e2e-legal-lifecycle.txt`, `raw/run1-e2e-legal-lifecycle.txt` |
| `test:e2e:legal-depth-ii`, fresh stack | 40 passed, 4 skipped (the opt-in null-prefetch probes, as on main) | `raw/e2e-legal-depth-ii.txt` |
| `test:e2e:exit-month`, fresh stack, portal on :3002 (`PORTAL_BASE_URL`) | 16 passed | `raw/e2e-exit-month.txt` |
| OBS on the legal-lifecycle stack (`obs/01-client-ledger-statement.mjs`) | run 2: 27 / 27 PASS | `obs/01-client-ledger-statement.log`, `obs/*` |

`raw/run-e2e.sh` (exits non-zero on any failed stack, suite or OBS) ran the suites and the OBS; timeline in `raw/e2e-summary.txt`, 13:50–14:04 UTC.

## OBS

Chromium via the Playwright library, Alice (Owner). Set-up through the public API: a second banking account B ("Obs FU3 Conveyancing …", a full 11-digit number) next to the firm's primary account "Mathebula & Partners Trust Account", and a R 1 234,56 deposit on B for Acme Corp (who also has money on the primary account). psql read-only.

1. **Client ledger card on account B → Print Statement** (`obs/01-ledger-card-account-B.png`, `obs/01-card-print-statement.pdf`, its text and `-page1.png`): the PDF reads, top down, "Client Ledger Statement", the scope note, then the grey box "Client: Acme Corp / Trust account: Obs FU3 Conveyancing ML13M · ••••3186 / Period: 2026-11-01 to 2026-12-03", then the table. B's full number and the primary account's name are absent; the one row is B's deposit; R 1 234,56.
2. **Reports → Client Ledger Statement** with B, Acme Corp and the period (`obs/02-reports-run-account-B.png`): the screen shows the same cards as before (no new card: the header is a nested summary entry). Export PDF (`obs/02-reports-export.pdf`, text, page PNG) carries the same header.
3. **Export CSV** (`obs/03-reports-export.csv`): lines 4 and 5 are `# Client: Acme Corp` and `# Trust account: Obs FU3 Conveyancing ML13M · ••••3186`; the column row and the data row are unchanged (`2026-11-02,OBS-FU3-ML13M,Deposit,FU3 deposit,0.00,1234.56,1234.56`).
4. The client's ledger balance on B from the API is 1234.56, as printed. No console errors and no HTTP status ≥ 400 in the browser.

**Run 1** (`obs/run1/`, 25 / 27): checks 1f and 1g failed on two defects of the OBS script, not of the product. 1f read the PDF text in content-stream order ("  to Period: 2026-11-01 2026-12-03"); the page itself prints "Period: 2026-11-01 to 2026-12-03" (rendered and checked). 1g looked for "Running Balance", which is the CSV column; the PDF's column reads "Balance". `PdfText.java` now reads in position order and renders page 1; the order check looks for the table's first columns. Run 2 re-ran legal-lifecycle on a fresh stack and then the OBS.

State: the run adds one account and one deposit to the e2e stack and changes nothing that existed; each suite's `e2e-down.sh` removes the stack and its volumes.

`obs/lib.mjs` is copied unchanged from `fu95-2c/obs/lib.mjs` (first comment line only).
