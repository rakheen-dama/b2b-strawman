# FU-95-7 — mask full trust and investment account numbers (XC-2, D-43, F-683B-2)

Branch `fix/trust-mask-account-numbers`. Code head `034a67186`. That commit is `2d78faf35` plus one e2e spec fix. The backend is unchanged since `2d78faf35`, so the backend verify marker stays on that commit. The frontend gate was run again in full at `034a67186`.
The raw e2e and stack logs are not committed. They are under `/tmp/fu95-7-raw-logs/` on the builder machine.

| File | What it shows |
|------|---------------|
| `red-backend.txt` | The new integration tests failing on main's code (full numbers on the list, single-account, create/update, investment reads; no full-number endpoint; EQ-5 flag names the full number) |
| `red-frontend.txt` | The new vitest file failing on main's code (Settings row, Place Investment option, register cell, edit dialog read) |
| `green-backend-targeted.txt` | Targeted trust/investment/MCP/wire suites green after the fix (179 testcases) |
| `green-frontend-targeted.txt` | The masking, edit-dialog and wire-shape vitest files green |
| `backend-verify.txt` | Full `scripts/verify.sh`: 8785 / 0 / 55 |
| `fe-gate.txt` | lint, typecheck, format:check, test (593 files / 6442 + 2 skipped), build |
| `e2e-gates.txt` | legal-lifecycle, legal-depth-ii, two-accounts, take-on — each on a fresh stack |
| `obs/obs.mjs`, `obs/obs.txt` | OBS as Carol (member) and Alice (owner): API and browser, every full number on the stack checked against every response and page HTML |

Section 35 auditor export (`Section35DataPackQuery`) is deliberately unchanged: it keeps full numbers
per the legal opinion `qa_cycle/evidence/phase95/legal/G95-1-auditor-export-account-numbers.md`
(founder sign-off pending).
