# 682A files, recounted against the estimate

Estimate (task file): ≈ 5 main · 16 test · 7 FE = ≈ 28.
Built (`git diff --name-only origin/main`, evidence and decisions not counted): **5 main · 17 test (11 classes + 6 golden resources) · 11 FE = 33**.

| Area | Files | Of which new |
|---|---|---|
| Backend main | `report/TrustReportPackSeeder`, `report/TrustReceiptsPaymentsQuery`, `report/Section35DataPackQuery`, `report/TrustReportQueryRepository`, `report/TrustReportAccounts` | 1 (`TrustReportAccounts`) |
| Backend test | `report/{TrustReportsV4, ReportGolden, ReportFirms, ReceiptsPaymentsAllAccountsTest, Section35FirmLevelTest}` (new); `report/{TrustReportPackSeederIntegrationTest, TrustReportQueryIntegrationTest}`, `reporting/{ReportAuditRowsIntegrationTest, TrustReportCapabilityIntegrationTest}`, `packs/PackInstallBackfillTest`, `provisioning/PackReconciliationRunnerTest` | 5 |
| Test resources | `golden/reports/{rp-single.txt, rp-single.html.txt, rp-single.csv, s35-single.txt, s35-single.csv, s35-single.html.txt}` | 6 |
| Frontend main | `reports/[reportSlug]/actions.ts`, `components/reports/{entity-picker, report-parameter-form}.tsx`, `lib/api/reports.ts`, `lib/trust/account-label.ts` | 0 |
| Frontend test | `__tests__/{entity-picker, report-parameter-form, report-runner}.test.tsx`, `__tests__/reports/report-detail-page.test.tsx`, `__tests__/lib/api/reports-api.test.ts`, `__tests__/trust/account-label.test.ts` | 0 |
| e2e, migration | none | — |

Over the estimate by 5: the two shared test helpers (`ReportGolden`, `ReportFirms`) and the six golden files the estimate counted as "golden" in one line; `trust/account-label.test.ts` (optional in the brief) was edited.

Not edited, checked: posting side (`TrustPostingService`, `TrustTransactionType`, `TrustLedgerQueryRepository`, `TrustTransactionRepository`: empty diff); wire records (`trust-contract.json`, `trust-wire-shapes.test.ts`: no pinned type changed — report results are untyped maps, `ParameterDefinition` is not pinned); `ClientTrustBalancesQuery` (683A; only its existing firm-wide `executeAll` is called); `Section35DataPackContentIntegrationTest`, `TrustReceiptsPaymentsReversedPairsIntegrationTest`, `TrustScheduleAndAgeAnalysisIntegrationTest`, `TakeOnReportsOverCutoverIntegrationTest` (green unedited); `trust-investments-reports.test.tsx` (names/descriptions only, green unedited); e2e specs (683B checkpoint); `mcp/**` (682B).
