# FU-95-7c: take-on report readable only with MANAGE_TRUST

Branch `fix/take-on-report-manage-trust`, code head `de3100e92`, base `origin/main` `a40a483d3`.

## The bug

`TakeOnReportController` served all five `/api/take-on/reports/**` endpoints on `VIEW_TRUST`. The
stored snapshot carries the full trust account number (`TakeOnReportService` `AccountHeader`,
`g.getAccountNumber()`) and each investment's full account number (`InvestmentLine`,
`i.accountNumber()`); the stored PDF and CSV print them (`TakeOnReportRenderer`). The system Member
role holds `VIEW_TRUST` but not `MANAGE_TRUST` (`V1__baseline.sql`, member: 5 capabilities), so any
member could read a number that XC-2 (#1933) shows only to `MANAGE_TRUST`
(`GET /api/trust-accounts/{id}/account-number`).

## Red first

- Backend: `red-backend.txt`. `TakeOnReportIntegrationTest#theReportsNeedManageTrust_aViewTrustOnlyMemberReadsNoAccountNumber`
  on the unfixed code: a `VIEW_TRUST`-only member's `GET /api/take-on/reports/{id}` returns 200
  with `"account":{…"accountNumber":"6200000001"…}` and the investments' `"0001"`, `"0002"`.
- Frontend: `red-frontend.txt`. The three new vitest cases against origin/main's four component
  files: 3 failed (the page lists take-on reports without `MANAGE_TRUST`; the Results step has no
  "needs MANAGE_TRUST" note and reads the report).

## Green and gates (all run by the builder, `/tmp/kazi-heavy.lock` held for the heavy ones)

| Gate | Command | Result |
|------|---------|--------|
| Red test, green | `./mvnw -o test -Dtest=TakeOnReportIntegrationTest` | 11 / 0 failures |
| Backend inner loop | `-Dtest` takeon/** + verticals/legal/trustaccounting/** + orgrole/** + architecture/** | 1832 run / 0 failures / 0 errors / 29 skipped |
| Backend full | `cd backend && ./mvnw spotless:apply && bash scripts/verify.sh` on `de3100e92` | 8816 testcases / 0 / 0 / 55 skipped, BUILD SUCCESS 30:25 min (`.claude/markers/verify-backend.json`) |
| Frontend full | `rm -rf .next && pnpm install && pnpm lint && pnpm typecheck && pnpm exec prettier --check . && pnpm test && pnpm build` | lint 0 errors / 74 warnings; vitest 6459 passed + 2 skipped; build OK (`.claude/markers/verify-frontend.json`) |
| e2e take-on (fresh stack from this worktree) | `pnpm exec playwright test --config e2e/playwright.legal-lifecycle.config.ts --project take-on` | 17 passed (baseline 17) |
| e2e two-accounts (fresh stack) | `… --project two-accounts` | 13 passed (baseline 13) |
| e2e legal-lifecycle (fresh stack) | `… --project chromium` | 105 passed (baseline 105) |
| e2e navigation (same stack) | `pnpm exec playwright test --config e2e/playwright.config.ts e2e/tests/navigation/` | 17 passed (baseline 17) |
| Observed on the stack | `node qa_cycle/evidence/fu95-7c/observe.mjs` | Carol (system Member: VIEW_TRUST, no MANAGE_TRUST) 403 ProblemDetail on `GET /api/take-on/reports`; Alice, Bob 200; Carol's Trust Reports page renders with no take-on card and makes no take-on request (one access-denied in the backend log, her direct API call). `observe.txt`, `carol-trust-reports.png` |

The e2e suites drive owner and admin only (both hold MANAGE_TRUST), so they show no regression; the
new refusal is shown by the integration tests, the vitest cases and `observe.txt`.

## Other take-on reads checked (none fixed here)

A `VIEW_TRUST`-only member reaches no other take-on read: every `TakeOnController` endpoint is
`MANAGE_TAKE_ON` or `SIGN_OFF_TRUST_TAKE_ON`. Those that roles without `MANAGE_TRUST` can reach:

- Sign-off queue (`TakeOnSignOffService` `TakeOnSignOffQueueItem`): account id and name, no number.
- Batch response (`TakeOnBatchViews`): `trustAccountName`, position totals, `reportId`; no number.
- Row values (`GET /api/take-on/batches/{id}/rows`, `…/sign-off-review`, the source preview and
  the raw file): these hold the uploaded INVESTMENTS cells `investmentAccount` ("number or name")
  and `accountNumber` (`TakeOnFieldCatalogue` INVESTMENTS), shown as typed by the uploader. Readable
  with `MANAGE_TAKE_ON` + `VIEW_TRUST`, or `SIGN_OFF_TRUST_TAKE_ON` + `VIEW_TRUST`, without
  `MANAGE_TRUST`. Recorded in the PR under "Noted, not changed".
