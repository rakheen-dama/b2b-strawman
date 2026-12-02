# 683B found, not fixed

| # | What | Where | Severity |
|---|---|---|---|
| (ref) | Carried by reference from 683A, not touched: F-683A-1 (lenient `LocalDate` binding, `?periodEnd=2026-02-29` → 200 for 02-28) | Spring MVC (global) | LOW |
| (none) | No new defect found outside the slice while building 683B | — | — |
| F-683B-1 | Deferred follow-up (CodeRabbit PR #1923 nitpick): `FirmMonthlyListService.list()` / `storedSummary()` load full `TrustFirmMonthlyList` entities, including the `accounts`/`lines` jsonb, to build summaries; a summary projection would avoid that. Perf only — one row per month (~12/year/tenant) | `books/TrustFirmMonthlyListRepository.java:13`, `FirmMonthlyListService.list/storedSummary` | LOW |
| F-683B-2 | Seen during 683B OBS, not part of the slice: the Place Investment dialog's account picker shows the investment account's **full** account number (not `name · ••••last4`). Pre-existing; same family as XC-2 / F-681A-3 (`TrustAccountResponse` carries full numbers to the browser). Does not reach the all-accounts page or any 683B response (OBS step 5: 79 page responses + API replies grepped, no full number) | `frontend/components/trust/PlaceInvestmentDialog.tsx:237` (since 648A, #1799) | LOW, pre-existing |
