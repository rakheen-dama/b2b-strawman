# 683B files, recounted against the estimate

Estimate (brief): ≈ 10 main · 8 test · 6 FE = ≈ 24.
Built (`git diff --name-only e5ccd4e49`, evidence and decisions not counted): **14 main · 7 test (6 classes + 1 resource) · 7 FE (5 main + 2 test) = 28**.

| Area | Files | Of which new |
|---|---|---|
| Backend main | `db/migration/tenant/V41__phase95_trust_firm_monthly_lists.sql`; `books/{TrustFirmMonthlyList, TrustFirmMonthlyListRepository, FirmMonthlyListAccount, FirmMonthlyListResponse, FirmMonthlyListService, TrustFirmMonthlyListController, TrustMonthlyListLockedEvent}`; modified `books/TrustMonthlyListService` (event + Javadoc), `books/FirmCreditorListService` (stored ref + reason, `row`/`accountCounts`/`pageOf` package-private static), `books/FirmCreditorListResponse` (+2 components), `report/ClientTrustBalancesQuery` (`TRUST_CASH_NOTE` public only, D-227), `transaction/TrustPostingService` (class Javadoc only, HB-3), `audit/AuditEventTypeRegistry` (+1 key) | 8 |
| Backend test | new `books/FirmMonthlyListLockIntegrationTest` (13 cases; the two 683.6 characterisations first), `books/FirmMonthlyListDecisionTest` (6), `books/TrustFirmMonthlyListsMigrationTest` (5); modified `audit/AuditEventTypeRegistryTest` (103 → 104, exact entry), `TrustWireContractTest` (+3 records), `books/FirmCreditorListPeriodUnitTest` (constructor arg only) | 3 |
| Test resources | `wire/trust-contract.json` (regenerated once: +3 records, `FirmCreditorListResponse` +2 components, no enum change) | 0 |
| Frontend main | `lib/types/trust.ts`, `reconciliation/actions.ts` (+`fetchFirmMonthlyList`), `reconciliation/all-accounts/page.tsx` (stored mode, not-stored line), `components/trust/FirmCreditorListStatusStrip.tsx` (`frozen` prop), `components/audit/entity-type-labels.ts` (+1 label, required by its scanner test, D-226) | 0 |
| Frontend test | `__tests__/trust/firm-creditor-list-page.test.tsx` (+8 cases), `__tests__/trust-wire-shapes.test.ts` (+3 literals, `FirmCreditorList` +2 keys) | 0 |

Over the estimate by 4: the event record, the separate top-level account record (jsonb + wire), the period unit test's constructor, and the FE audit entity label its scanner requires.

Unchanged and green unedited: `TrustMonthlyListIntegrationTest`, `TrustMonthlyListsMigrationTest`, `FirmCreditorListIntegrationTest`, `ClientTrustBalancesScopeIntegrationTest`, `Section35FirmLevelTest`, the reconciliation completion/draft tests, `TrustAccountCloseGuardIntegrationTest`.

Not touched (FROZEN / HB-3): posting effects and SQL, `TrustTransactionType`, both `V1__baseline.sql`, global migrations, existing `trust_monthly_lists` rows, `qa/testplan/**`, portal.
