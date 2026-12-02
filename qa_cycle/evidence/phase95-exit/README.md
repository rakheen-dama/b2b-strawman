# Phase 95 exit — a balanced month with two trust accounts, observed end to end (684A)

One firm, two open banking accounts (A seeded primary, B created) and a s86(4) investment account
(I), driven through the browser by `frontend/e2e/tests/legal-lifecycle/trust-two-accounts.spec.ts`
(Playwright project `two-accounts`) on a freshly built e2e stack: deposits on A and B for one client,
a payment on B approved from Awaiting approval, a fee transfer and a s86(4) placement from B, an
unidentified deposit on B, A / B / I reconciled, the firm list stored, SoA and CTS across both
accounts, B made primary, A refused while the client holds money, closed at zero, read-only.

The verdict is in the closure report at the end of `tasks/phase95-multiple-trust-accounts.md`.

## Run of record

| | |
|---|---|
| Builder's run of record | **13 passed** (51.9 s), 2026-12-02 11:01:38Z → 11:02:40Z, fresh stack (`suites/runs/two-accounts-run-of-record-pre-fix.txt`); ids in `fixture.md`; screenshots, statement CSVs and read-only psql in `two-accounts-run/` (`psql-readonly.txt`; the SELECT-only queries are `psql-check.sh`) |
| QA re-run (stack O) | **13 passed** (53.1 s), 11:33Z → 11:34Z, fresh stack at `0637bc8d0`, then the OBS and the race demo on the same stack (`run-of-record/`) |
| Review-fix re-run (PR #1924 review) | **13 passed** (55.7 s), 12:07:08Z → 12:08:04Z, fresh stack; step 10 adds Carol's read-only Trust tab while A and B are both open; exit-month 16 and take-on 17 re-run too (`suites/README.md`, last section); read-only psql by the committed `two-accounts-run/psql-check.sh` → `two-accounts-run/psql-check-review-fix-rerun.txt` |
| Month / dates | **November 2026** (`exitMonth()`), today 2026-12-02 |
| Figures (by hand = every surface) | A 100 000,00 · B 26 500,00 · I 20 000,00 → trust creditors **146 500,00** = banking 126 500,00 + investment 20 000,00, difference **0,00**; client "Total held in trust" **145 000,00** (A 100 000 + B 25 000 + 20 000 invested) |

## Where things are

| Task | File |
|---|---|
| 684.1 fixture | [`fixture.md`](fixture.md) |
| 684.2 / 684.3 spec runs (two-accounts, exit-month D-1, take-on B-1) and FE-GATE | [`suites/README.md`](suites/README.md) (builder section; FE-GATE of record: the orchestrator's run on the head `083a58359`, 591 files / 6410 + 2 skipped, all exit 0 — `suites/fe-gate-review-fix.txt`; pre-fix run `suites/fe-gate.txt`) |
| 684.4 observed per epic (documents, MCP, figures by hand) — **22 PASS, 5 DEFERRED** (D-684-1 … D-684-4, D-684-6) | [`obs-per-epic.md`](obs-per-epic.md), [`obs/`](obs/) |
| 684.5 race and refusal demo | [`race-demo/README.md`](race-demo/README.md) |
| 684.6 suites on fresh stacks, HB-1 scan, BE-VERIFY on `main` | [`suites/README.md`](suites/README.md) (QA section) |
| 684.7 findings | [`gap-report.md`](gap-report.md), [`found.md`](found.md) |
