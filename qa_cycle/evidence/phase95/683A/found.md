# 683A found, not fixed

| # | What | Where | Severity |
|---|---|---|---|
| (ref) | P-10 closed by 683A: the firm-level Section 35 creditors part now reads the firm-wide list in its 683A scope (an account closed before the year-end month is not in part (2)); re-pinned by `Section35FirmLevelTest.firmLevel_creditorsPart_leavesOutAnAccountClosedBeforeTheYearEndMonth`. Parts (1)/(3)/(5)/(6) keep 682A's `TrustReportAccounts` scope (closed on/after the period start), a different rule, unchanged | `Section35DataPackQuery.executeFirmLevel` | reference |
| (ref) | Carried by reference, not touched: F-682A-1 (single-account reports with a foreign id return empty, not 404), D-118, D-120, D-98, D-130 | — | reference |
