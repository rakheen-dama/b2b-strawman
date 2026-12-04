# FU-95-7d — Section 35 pack shows each trust account number in full

Founder ruling 2026-12-04 (G95-1; legal opinion `qa_cycle/evidence/phase95/legal/G95-1-auditor-export-account-numbers.md`:
LPC Schedule 8 identifies each trust bank account by its full account number): the Section 35 auditor pack shows each
trust account's number in full.

Code head: `39884858a` (branch `fix/s35-full-banking-number`, off `origin/main` 672e7ee5b).
Every heavy run held `/tmp/kazi-heavy.lock`.

## What changed
- `TrustAccountLabels.fullLabel(TrustAccount)`: `"{name} · {trimmed full number}"`, the name alone when the number is
  blank. Javadoc: only for the confidential Section 35 auditor export.
- `Section35DataPackQuery` names every `TrustAccount` it prints with `fullLabel` (orchestrator interpretation: banking
  accounts and the s86(3)/s86(4) investment `TrustAccount`s of the pack, same Schedule 8 reason):
  - firm's pack: per-account part names (R&P, reconciliation, sweeps), schedule rows, the creditors note,
    `summary.accounts[].accountLabel`;
  - account's pack: the schedule rows (part 5) now read `"{name} · {number} — …"` (they printed the bare name
    before, so this pack printed no account number at all);
  - both modes: the R&P rows' raw `accountLabel` key (masked by the standalone query) is relabelled in the pack only.
- No template, report definition or pack version change; figures, row counts and order unchanged (golden diff below);
  D-199 " (2)" de-duplication unchanged (`firmLevel_twoAccountsWithTheSameLabel_eachRowUnderOneHeading` green).

## Red first
`Section35FullAccountNumbersIntegrationTest` run on main's production code (only the test and a `TestTrustFirm`
account-number overload added): 4 tests, 2 failures — the pack's run/CSV/preview/PDF carried `Auditor Trust A · ••••5678`,
never `62012345678` (`red-excerpt.txt`). The 2 scope-guard tests pass on main.

## Green
- `Section35FullAccountNumbersIntegrationTest` 4/4 on the fix: firm-wide and per account (A and B), the on-screen run
  JSON, CSV export, HTML preview and PDF text (PDFBox) each contain the full number(s) and no `••••`.
- Scope guard (passes on main and on the fix): `GET /api/trust-accounts` shows last four only (no full number), and the
  standalone Trust Receipts & Payments (run + CSV, all accounts and one account) still prints `Auditor Trust A · ••••5678`
  and never the full number.
- Updated tests: `Section35FirmLevelTest` (part names / notes / schedule rows now `fullLabel`; HB-10 "no full number"
  assertion on the pack replaced by "full number, no ••••"), `Section35DataPackContentIntegrationTest` (schedule row
  keys), golden snapshots `s35-single.{txt,csv,html.txt}` re-taken: the only changed lines are the 25 schedule row
  labels (`Trust Account A — …` → `Trust Account A · 62000004821 — …`, `Investment I — …` → `Investment I · 77000001234 — …`),
  amounts identical. `TrustAccountLabelsTest` +2 (fullLabel).
- Targeted: report + reporting packages, `TakeOnReportsOverCutoverIntegrationTest`, `PackReconciliationRunnerTest`,
  `TrustAccountLabelsTest`, `TrustAccountServiceTest` (321 tests) — 3 failures in `Section35DataPackContentIntegrationTest`
  (expected: they keyed on the old bare-name schedule labels), fixed, then re-run green.
- Full backend verify at the code head (`bash scripts/verify.sh`): 8834 `<testcase>` / 0 failures / 0 errors /
  55 skipped, BUILD SUCCESS 29:15 min (main 8828 after #1940; +6 new) — `verify-backend-excerpt.txt`,
  marker `.claude/markers/verify-backend.json`.

## Output artefacts (from the test, fake numbers)
`firm-wide.csv`, `firm-wide.pdf.txt` (two banking accounts 62012345678 / 10098765432 and s86(3) account 55500003333),
`account-b.csv`, `account-b.pdf.txt` (account B's own pack). All carry the CONFIDENTIAL notice from FU-95-7b.

## Why no e2e (first round — wrong, see Fix round 1)
No report template, report definition, pack version or screen changed (only the label strings the query emits), so
the e2e suites were not required by the brief. Frontend untouched, so no frontend gate. The review showed this was
wrong: an e2e spec asserts the pack's schedule rows by their exact text.

## Fix round 1
**Finding (review, HIGH):** `frontend/e2e/tests/legal-lifecycle/trust-balanced-month.spec.ts` Step 18 (`exit-month`
project) looks the per-account pack's Interest and charges schedule (Rule 54.28) rows up by exact Item text
(`reportRow`, exact trimmed match): `${G} — …`, `${IA.name} — …`, `${IB.name} — …`. With this PR those rows read
`{name} · {number} — …`, so the lookups found nothing.

**Reproduced first** (`e2e-exit-month.txt`, RED section): PR code, fresh stack, the pre-fix spec from 340d8a9f0 —
Step 18 fails `exactly one report row {"Section":"Interest and charges schedule (Rule 54.28)","Item":"Mathebula &
Partners Trust Account — Fund ledger brought forward"}` (received 0); 12 passed / 1 failed / 3 did not run.

**Change** (code commit `ad6f4b1f7`, spec only): constants `G_FULL = "${G} · 0123456789"` (the seeded number,
`compose/seed/lib/trust.sh` `accountNumber`), `IA_FULL = "${IA.name} · ${IA.number}"`, `IB_FULL = "${IB.name} ·
${IB.number}"`, commented with FU-95-7d; the 16 schedule-row lookups in Step 18 (8 G, 5 I-A, 3 I-B) use them.
`G_LABEL` / `labelOf` (the masked on-screen labels) unchanged. The pack is still selected by account name.

**Other e2e assertions on the pack (grep of `frontend/e2e` and `portal/e2e`):** none affected.
- `day-90-review.spec.ts` "Generate Section 35 Data Pack report": runs a per-account pack and checks the column
  headers, the five Section cells (per-account section names carry no account label), creditor rows by client name,
  no "Interest Allocation", no raw code — nothing names a trust account in an Item.
- Every other `••••` expectation (`day-00-firm-setup`, `day-45-recon-prescription`, `day-60-investments` register
  rows, `take-on`, `helpers/seed.ts`) is on screens, not the pack; `portal/e2e` has no Section 35 reference.
- The pack's R&P Item text (`receiptPaymentLine`) never used `accountLabel`; the Section 86(4) Investments rows
  (`{client} · {bank} {number}`, asserted in Step 18) are unchanged by this PR.

**Gates (observed, `/tmp/kazi-heavy.lock` held):**
- Frontend (`verify-frontend-excerpt.txt`, marker `.claude/markers/verify-frontend.json` at `ad6f4b1f7`): `rm -rf .next
  && pnpm install && pnpm lint && pnpm typecheck && pnpm exec prettier --check . && pnpm test && pnpm build`, exit 0 —
  lint 0 errors / 74 warnings (baseline), vitest 596 files / 6472 passed + 2 skipped (baseline), build OK.
- `exit-month` (`e2e-exit-month.txt`): fresh stack from this worktree, portal dev on :3002 — **16 passed** (1.3 m).
- `legal-lifecycle` (`e2e-legal-lifecycle.txt`): its own fresh stack — **105 passed** (3.0 m).
- Backend unchanged since `39884858a` (verify 8834 / 0 / 55, marker `verify-backend.json`).
