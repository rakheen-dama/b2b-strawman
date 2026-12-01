# 679A found, not fixed

| # | What | Where | Severity |
|---|---|---|---|
| F-679A-1 | The §20.8.4 regex 2 matches two legitimate 678A lines (`.some((a) => a.isPrimary) ?? false`, `.find((a) => a.isPrimary) ?? null`); 679B must refine the regex or rewrite the lines | `frontend/components/trust/AddTrustAccountButton.tsx:22`, `frontend/components/trust/TrustAccountsList.tsx:39` | note for 679B |
| F-679A-2 | The trust screens not yet converted still default by `isPrimary ?? [0]` (ten files, the two above included) and ignore `?account=` until 679B / 681A, so a link from the dashboard on a second account opens them on the primary | see `files.md` | planned |
| F-679A-3 | `GET /api/trust-accounts/{id}/investments?sort=nonsense,desc` answers **500** (reproduced 2026-12-01 in a throwaway probe in `FirmInvestmentsIntegrationTest`, "Unhandled exception" in the log): the client sort is appended to the query's own order. The screen always sends `sort=depositDate,desc`, so no user path reaches it. Pre-existing; the new firm-wide endpoint ignores the client sort and is not affected | `TrustInvestmentRepository.findByFundingOrInvestmentAccount` | LOW |
| F-679A-4 | The home widget's "Open reconciliation" link and the dashboard's "Awaiting approval" figures stay per default account without the account in the link (680A / 679B own them) | `frontend/components/dashboard/trust-position-widget.tsx:53` | planned |
