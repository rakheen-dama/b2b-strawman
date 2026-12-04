# FU-95-7b — Section 35 auditor export and investment register: MANAGE_TRUST gate, audit flag, confidential marking

Code head: `134ed669430785bdbbc9b7209aae76b6537b429c` (rebased on `origin/main` 04d405d6a, which includes #1939).
Every heavy run held `/tmp/kazi-heavy.lock`.

## Red first
`ConfidentialTrustReportsIntegrationTest` run on the unfixed `main` code (the fix commit's production files checked out
from its parent): 9 tests, 8 failures (`red-excerpt.txt`). The 9th, `otherReports_areNotMarked`, passes on both and
guards the scope. The same run's output carries the full investment account number (`INVACC-TB-5`, 12 occurrences),
so the full numbers were reaching a FINANCIAL_VISIBILITY + VIEW_TRUST role without MANAGE_TRUST.

## Green
- Backend `bash scripts/verify.sh` at the code head: 8828 `<testcase>` / 0 failures / 0 errors / 55 skipped, BUILD SUCCESS
  (`verify-backend-excerpt.txt`).
- Frontend (node 20.11.1): `rm -rf .next && pnpm install && pnpm lint && pnpm typecheck && pnpm exec prettier --check . && pnpm test && pnpm build`
  exit 0. Lint 0 errors / 74 warnings, vitest 596 files, 6472 passed + 2 skipped (`verify-frontend-excerpt.txt`).
- e2e, a fresh stack built from this worktree for each suite, `PLAYWRIGHT_BASE_URL=http://localhost:3001`:
  legal-lifecycle 105 passed; exit-month 16 passed (portal dev on :3002, `PORTAL_BASE_URL`); two-accounts 13 passed;
  navigation 17 passed (`e2e-*.txt`).
- PDF layout in the test tenant: `test-pdf-investment-register-p1.png`, `test-pdf-section-35-p2.png`.

## Observed end-to-end (`observe.mjs`, `observe-result.txt`: 10/10 PASS)
On the legal-lifecycle stack after that suite (its trust account, s86(3) and s86(4) investments):
- Alice (owner) runs the Section 35 pack on the report screen. The notice shows above the results
  (`alice-section-35-screen.png`). Export CSV: the first line is
  `# CONFIDENTIAL — contains full trust bank and investment account numbers. Share only with the firm's trust auditor.`
  and the file keeps the full numbers (`Standard Bank FD-0987654321`, `alice-section-35.csv`). Export PDF: 3 pages, each
  carries the notice as a page header, and page 1 also has the banner (`RenderPdf.java`, `render-section-35.txt`,
  `alice-section-35-pdf-p1..p3.png`).
- The investment register shows the same: screen notice, CSV first line, PDF page (`alice-investment-register-*`).
- Trust position (another trust report) shows no notice.
- Carol (default Member role) holds VIEW_TRUST but **not** FINANCIAL_VISIBILITY (`observe-result.txt`). So her 403 on both
  CSV exports comes from the existing FINANCIAL_VISIBILITY gate, not from the new one, and the Trust Reports page shows her
  no report cards (`carol-trust-reports.png`). The case the fix targets (FINANCIAL_VISIBILITY + VIEW_TRUST without
  MANAGE_TRUST) is proved by the backend test `viewTrustWithoutManageTrust_*`.

## Re-run
`node qa_cycle/evidence/fu95-7b/observe.mjs` (repo root, node 20) on a stack where the legal-lifecycle suite has run, then
`java -cp <pdfbox 3.0.3, pdfbox-io 3.0.3, fontbox 3.0.3, commons-logging> qa_cycle/evidence/fu95-7b/RenderPdf.java <pdf> <out-prefix>`.
Both exit non-zero on a failed check.
