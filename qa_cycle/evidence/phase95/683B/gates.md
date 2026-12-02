# 683B gates (orchestrator, 2026-12-02)

Head under test: `806062475` (code); this file and `obs/` are pushed on top (evidence only).

| Gate | Result |
|---|---|
| Reproduce first (683.6) | `characterise-683B.txt`: on main's assembly, s86(3) between two locks → firm difference **-600.00**; s86(4) → balanced but client counted **1600** for R1 000 held |
| Backend Tier 2 (builder, 3adf059; fixer, 806062475) | 33-class brief list: **504 `<testcase>`**, 0 failures, 0 errors, 0 skipped (both heads). Builder also: trustaccounting/**, takeon/**, architecture/** + contract/registry tests, 165 classes, 1959 testcases, 0 failures, 29 skipped (known `TrustInterestChargesFundGroupTest`) |
| FE-GATE (`rm -rf .next`, node v20.11.1, 806062475) | lint 0 errors / 74 warnings (baseline 74), typecheck 0, format:check 0, full vitest **591 files / 6410 passed / 2 skipped**, build 0 |
| OBS (683.11) on a fresh e2e stack from 806062475 | `obs/README.md`: October stored with the last lock (one row, creditors 13 000 = banking 11 000 + investment 2 000, difference 0; per-account lists A 8 000, B 3 000, I 2 000; "Locked 02 Dec 2026"; audit `trust_firm_monthly_list.locked`); back-dated October deposit after storing shown under "Entered after a list was locked", stored row byte-identical; November late s86(3) placement between locks → all three completions succeed, no row, exact "Not stored: an entry dated in or before this month was recorded after one of the accounts was locked."; Carol 200 (as 683A); unknown id 404 ProblemDetail; no full account number in 79 page responses or API replies; backend log clean, not-stored line ids only. All PASS, nothing DEFERRED. The "do not add up" sentence is not reachable from the UI (unit-tested, `FirmMonthlyListDecisionTest`) |
| E2E-LEGAL checkpoint (covers 682A, 683A, 683B), each suite on its own fresh stack from the branch, one run each, no retry | legal-lifecycle **105**, legal-depth-ii **40 + 4 skipped**, exit-month **16** and portal **34** (production portal on :3002), `test:e2e:navigation` **17**. All exit 0, at baseline. Tree restored afterwards |
| Reviews | full: both APPROVE @3adf059 (0 Critical/High; architecture 4 Medium → fixed in 806062475). Delta: both APPROVE @806062475 (0 Critical/High/Medium) |
| CodeRabbit | one round @3adf059: 1 Major (in-transaction hook rollback exposure) → answered by D-231 (ADR-408 design kept; docs made honest), 1 nitpick → F-683B-1 |
| BE-VERIFY @f41c16cef (`./mvnw clean` + `scripts/verify.sh -q`) | exit 0: 990 reports, **8720 `<testcase>`**, 0 failures, 0 errors, 55 skipped (29:49 min; 683A 8695) |
| CI on the head | Backend pass (49 min), Frontend pass, qodana pass |
| Merge | squash 86e4a7171 (PR #1923), 2026-12-02 |
