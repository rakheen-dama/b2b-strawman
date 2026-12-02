# 682A found, not fixed

| # | What | Where | Severity |
|---|---|---|---|
| (ref) | P-10, known: the firm-level Section 35 creditors part reads today's firm-wide `client-trust-balances`, whose scope is every account (`findAll()`), so a closed account appears as "Not locked" until 683A (AU-2) fixes the scope and re-pins `Section35FirmLevelTest`. Not a new finding; 682A's tests have no closed account in that part | `ClientTrustBalancesQuery:162-168` | reference (683A) |
| F-682A-1 | A per-account trust report run with another firm's account id is not a 404: Receipts & Payments (and the other single-account reports that only filter by the id) return an empty report. HB-11 says another tenant's id is 404. Characterised as today (`foreignAccountId_listsNothing_asToday`), not changed in 682A. Schema-per-tenant isolation holds (no data of the other firm is read) | `TrustReceiptsPaymentsQuery` single-account path | LOW |
| F-682A-2 | The report picker trigger reads "Select a …" while a value is set but the options have not been fetched yet (the label comes only from the fetched options). Pre-existing; with an all option the trigger shows the all label only for an empty value (D-196), so it never claims "All …" for a chosen account | `components/reports/entity-picker.tsx` | LOW |
| F-682A-3 | `creditorsNote` of a per-account Section 35 pack still reads the first account of the list only; for one account that is that account (unchanged, correct). Firm mode uses every account (D-193) | `Section35DataPackQuery.creditorsNote` | none (note) |
