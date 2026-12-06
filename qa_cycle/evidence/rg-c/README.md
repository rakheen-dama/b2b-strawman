# RG-c — a single-account Statement of Account with s86(4) invested money prints general, invested and total lines

Branch `fix/rg-c-single-account-invested-lines`. Red `d2908f7e3`, code head `d8398c791`. Founder ruling 2026-12-05 (RG-c: Yes), wording from `qa_cycle/evidence/phase95/legal/RG-2-briefing.md` question 4.

## Gates (observed)

| Gate | Result | File |
|---|---|---|
| Red, on main's code + the red tests | 127 run, 39 failures (expected ones only) | `01-red.txt`, `raw/red-run.txt`, `raw/red-solo-soa.pdf` |
| Green, targeted (statement, template, packs, trust ledger, seeder, closure, portal handler, terminology scan) | 1116 / 0 / 0 | `02-green-targeted.txt`, `raw/green-solo-soa.pdf` |
| Full backend verify @ `d8398c791` | 8901 testcases / 0 failures / 0 errors / 55 skipped (main 8889 / 0 / 55; +12 new tests) | `verify-backend-excerpt.txt`, `.claude/markers/verify-backend.json` |
| e2e `test:e2e:legal-lifecycle`, fresh stack | 105 passed (3.1 min) | `raw/e2e-legal-lifecycle.txt` |
| e2e `test:e2e:two-accounts`, fresh stack | 13 passed (54 s) | `raw/e2e-two-accounts.txt` |
| e2e `test:e2e:exit-month`, fresh stack + portal :3002 (`NEXT_PUBLIC_PORTAL_API_URL=http://localhost:8081`, `PORTAL_BASE_URL`) | 16 passed (1.4 min) | `raw/e2e-exit-month.txt` |
| OBS (below) | 41 checks, 0 FAIL | `obs/*.txt` |

## OBS (`obs/`)

Setup: **M** = main `fd29bcd55` (legal-za v18) via `e2e-up.sh` from this worktree (code checked out at main). Fixtures through the public API (no SQL anywhere in these scripts). Then the branch checked out again and `e2e-rebuild.sh backend` = **S**, on the same database. Every script exits non-zero on a failed check (or when no check ran). Playwright is imported from this checkout's `frontend/node_modules`. The browser is closed in `finally`. Nothing else is changed, so there is nothing more to restore.

| File | What |
|---|---|
| `obs/lib.mjs` | Helpers: mock IDP token, public API, stored-PDF fetch, `pdftotext`, normalisation |
| `obs/01-fixtures.mjs` / `.txt` | On M. SoloInvest Client: R20 000 in on the firm's one general trust account, R5 000 placed under s86(4) (approved by Bob). Plain Client: R1 000 in. 2/2 PASS |
| `obs/state.json` | The ids the fixtures created |
| `obs/02-docs.mjs`, `02-docs-M.txt`, `02-docs-S.txt` | SoA for 1–30 Nov 2026 through `POST /api/matters/{id}/statements` on M and on S. Each saves its HTML, stored PDF and `pdftotext` under `obs/M/` and `obs/S/`. M SoloInvest prints `Trust balance held: R15 000,00` (the reproduction) |
| `obs/M/*`, `obs/S/*` | `SoloInvest-Client.{html,pdf,pdf.txt}`, `Plain-Client.{html,pdf,pdf.txt}` |
| `obs/03-upgrade.mjs` / `.txt` | On S. `/api/packs/installed` reads legal-za version 19. Backend log: "Reconciled template pack legal-za to v19 … 1 refreshed". 0 ERROR lines. 3/3 PASS |
| `obs/04-ui.mjs` / `.txt` | On S, in the browser (mock login, Alice): Matter → Statements → Generate Statement of Account, for both clients. The preview shows three lines for SoloInvest and `Trust balance held: R1 000,00` for Plain. The stored PDF of the document the dialog saved prints the same. The Client Trust Statement's "Held in trust" is R20 000,00, the same as the SoA total. 26/26 PASS |
| `obs/UI/*-dialog.png` | The dialog preview scrolled to the Summary, for each client |
| `obs/UI/*-from-dialog.pdf(.txt)` | The PDF the dialog stored, with its text |
| `obs/05-compare.mjs` / `.txt` | M vs S. Plain: HTML (reference and generation date masked) and PDF text are byte-identical. SoloInvest: S equals M with only the summary paragraph / line replaced by the three lines. 6/6 PASS |

Known e2e-stack limit, recorded rather than checked: the dialog's own "Download PDF" shows "Failed to download document". The backend redirects to the presigned LocalStack host, which the `e2e-frontend` container cannot reach (memory note "firm downloads broken on the e2e Docker stack"; also recorded in #1930 and 681B). So the stored PDF of the same document is fetched through the API redirect from the host.
